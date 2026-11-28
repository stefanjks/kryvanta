package net.kryvanta.survival.vote;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Db;
import net.kryvanta.survival.core.Eco;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.core.PlayerState;
import net.kryvanta.survival.quest.Category;
import net.kryvanta.survival.quest.QuestDef;
import net.kryvanta.survival.quest.QuestType;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Голосование за KRYVANTA на Top-Minecrafter.
 *
 * Голос засчитывается только если он реально пришёл:
 *  1) через Votifier (Top-Minecrafter отправляет подписанный голос на сервер), или
 *  2) администратор подтвердил заявку (/ksurv vote approve <ник>) — запасной путь, пока Votifier не настроен.
 * Нажатие кнопки «Проголосовать» или открытие сайта голос НЕ засчитывает.
 * Одна награда на игрока в сутки; каждый голос может быть «забран» только один раз.
 */
public final class VoteService {
    public enum CheckResult { REWARDED, ALREADY_TODAY, NOT_FOUND, ERROR }

    public record Request(long id, UUID uuid, String nick, String day, long created) {}

    private final KSPlugin plugin;
    private volatile boolean votifierHooked;

    public VoteService(KSPlugin plugin) { this.plugin = plugin; }

    public String url() { return plugin.getConfig().getString("vote.url", "https://top-minecrafter.com/server/kryvanta/"); }

    public boolean manualEnabled() { return plugin.getConfig().getBoolean("vote.manual-confirmation", true); }

    public boolean votifierHooked() { return votifierHooked; }

    public void setVotifierHooked(boolean v) { votifierHooked = v; }

    public QuestDef quest() {
        QuestDef d = plugin.quests().get(plugin.getConfig().getString("vote.quest-id", "vote_kryvanta"));
        return d != null && d.type() == QuestType.VOTE ? d : null;
    }

    private boolean serviceAllowed(String service) {
        if (service == null) return false;
        String s = service.toLowerCase(Locale.ROOT);
        for (String allowed : plugin.getConfig().getStringList("vote.services")) {
            if (s.contains(allowed.toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    /** Голос от Votifier. Может прийти из любого потока. */
    public void onVotifierVote(String service, String username, String address, long timestamp) {
        if (username == null || username.isBlank()) return;
        if (!serviceAllowed(service)) {
            plugin.getLogger().info("[Голосование] Голос с сервиса «" + service + "» не настроен в vote.services — пропущен (" + username + ")");
            return;
        }
        final String nick = username.trim();
        final long now = System.currentTimeMillis();
        final String day = plugin.periods().day(Instant.ofEpochMilli(now));
        plugin.db().submit(c -> Db.update(c, "INSERT INTO votes(nick_lc,nick,service,day,received,source,address) VALUES(?,?,?,?,?,?,?) ON CONFLICT DO NOTHING",
                nick.toLowerCase(Locale.ROOT), nick, service, day, now, "VOTIFIER", address)).thenAccept(n -> KS.main(() -> {
            plugin.getLogger().info("[Голосование] Голос от " + nick + " (" + service + ")" + (n == 0 ? " — повтор за сегодня, пропущен" : " принят"));
            if (n == 0) return;
            Player p = Bukkit.getPlayerExact(nick);
            if (p != null) {
                p.sendMessage(Fmt.msg(Fmt.GREEN + "❤ Твой голос на Top-Minecrafter получен! " + Fmt.GOLD
                        + "<click:run_command:'/vote check'><hover:show_text:'Получить 250 KRY'>[Нажми, чтобы получить награду]</hover></click>"));
                KS.success(p);
                if (plugin.getConfig().getBoolean("vote.auto-claim-online", false)) check(p, null);
            }
        }));
    }

    /** Кнопка «Проверить голосование». */
    public void check(Player p, java.util.function.Consumer<CheckResult> cb) {
        QuestDef q = quest();
        final String nickLc = p.getName().toLowerCase(Locale.ROOT);
        final String day = plugin.periods().day();
        final String yesterday = plugin.periods().yesterday();
        final long dayStart = plugin.periods().startOfToday();
        final String uuid = p.getUniqueId().toString();
        final long now = System.currentTimeMillis();
        final List<String> services = plugin.getConfig().getStringList("vote.services");
        plugin.db().tx(c -> {
            // Уже получал награду за голос сегодня?
            try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM votes WHERE claimed_by=? AND claimed_at>=? LIMIT 1")) {
                ps.setString(1, uuid);
                ps.setLong(2, dayStart);
                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) return -1L; }
            }
            long id = 0;
            // Голос, пришедший вчера поздно вечером, тоже можно забрать (но не больше одной награды в сутки).
            try (PreparedStatement ps = c.prepareStatement("SELECT id, service FROM votes WHERE nick_lc=? AND day IN (?,?) AND claimed_at IS NULL ORDER BY id")) {
                ps.setString(1, nickLc);
                ps.setString(2, day);
                ps.setString(3, yesterday);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String svc = rs.getString(2);
                        boolean ok = "admin".equalsIgnoreCase(svc);
                        for (String s : services) if (svc != null && svc.toLowerCase(Locale.ROOT).contains(s.toLowerCase(Locale.ROOT))) ok = true;
                        if (ok) { id = rs.getLong(1); break; }
                    }
                }
            }
            if (id == 0) return 0L;
            int n = Db.update(c, "UPDATE votes SET claimed_by=?, claimed_at=? WHERE id=? AND claimed_at IS NULL", uuid, now, id);
            return n == 1 ? id : 0L;
        }).whenComplete((voteId, err) -> KS.main(() -> {
            if (err != null) { finish(cb, CheckResult.ERROR); p.sendMessage(Fmt.msg(Fmt.RED + "Ошибка проверки, попробуй позже.")); return; }
            if (voteId < 0) {
                p.sendMessage(Fmt.msg(Fmt.GRAY + "Сегодня ты уже получил награду за голос. Возвращайся завтра ❤"));
                markQuestClaimed(p, q);
                finish(cb, CheckResult.ALREADY_TODAY);
                return;
            }
            if (voteId == 0) {
                if (votifierHooked) {
                    p.sendMessage(Fmt.msg(Fmt.GRAY + "Голос пока не найден. Если ты только что проголосовал, подожди минуту и нажми ещё раз."));
                } else {
                    p.sendMessage(Fmt.msg(Fmt.GRAY + "Автоматическая проверка голосов ещё не подключена."));
                }
                if (manualEnabled()) {
                    p.sendMessage(Fmt.mm(Fmt.GRAY + "   Проголосовал? " + Fmt.GOLD
                            + "<click:run_command:'/vote request'><hover:show_text:'Администратор проверит голос на сайте'>[Отправить заявку администратору]</hover></click>"));
                }
                finish(cb, CheckResult.NOT_FOUND);
                return;
            }
            long reward = q == null ? plugin.getConfig().getLong("vote.reward", 250) : q.reward();
            plugin.eco().reward(p, reward, "VOTE", "vote:" + voteId, "Top-Minecrafter", null, r -> {
                if (r == Eco.Result.OK) {
                    PlayerState s = plugin.players().get(p);
                    s.votes++;
                    s.dirty = true;
                    if (q != null) {
                        plugin.quests().progress(p, QuestType.VOTE, null, 1);
                        PlayerState.QP qp = s.qp(q.id(), plugin.quests().period(Category.DAILY));
                        qp.progress = q.amount();
                        if (!qp.claimed) {
                            qp.claimed = true;
                            qp.dirty = true;
                            plugin.quests().onCompleted(p, s, q);
                        }
                    }
                    Bukkit.broadcast(Fmt.mm(Fmt.PREFIX + Fmt.RED + "❤ " + Fmt.GOLD + "Спасибо за поддержку KRYVANTA! " + Fmt.LIGHT + "Игрок "
                            + Fmt.GOLD + Fmt.esc(p.getName()) + Fmt.LIGHT + " получил " + Fmt.GOLD + Fmt.kry(reward) + Fmt.LIGHT + " за голосование!")
                            .clickEvent(ClickEvent.runCommand("/vote")));
                    KS.success(p);
                    plugin.discord().announce("❤️ Голос за KRYVANTA", p.getName() + " поддержал сервер на Top-Minecrafter и получил " + reward + " KRY. Голосуй и ты: " + url(), 0xFF5C8A);
                    finish(cb, CheckResult.REWARDED);
                } else {
                    p.sendMessage(Fmt.msg(Fmt.RED + "Не удалось выдать награду (" + r + "). Напиши администрации."));
                    finish(cb, CheckResult.ERROR);
                }
            });
        }));
    }

    private void markQuestClaimed(Player p, QuestDef q) {
        if (q == null) return;
        PlayerState.QP qp = plugin.players().get(p).qp(q.id(), plugin.quests().period(Category.DAILY));
        if (!qp.claimed) { qp.progress = q.amount(); qp.claimed = true; qp.dirty = true; }
    }

    private static void finish(java.util.function.Consumer<CheckResult> cb, CheckResult r) { if (cb != null) cb.accept(r); }

    /** Заявка на ручную проверку администратором. */
    public void request(Player p) {
        if (!manualEnabled()) { p.sendMessage(Fmt.msg(Fmt.GRAY + "Ручная проверка голосов отключена.")); return; }
        final String day = plugin.periods().day();
        final long dayStart = plugin.periods().startOfToday();
        final String uuid = p.getUniqueId().toString();
        final String nick = p.getName();
        plugin.db().submit(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM votes WHERE claimed_by=? AND claimed_at>=?")) {
                ps.setString(1, uuid);
                ps.setLong(2, dayStart);
                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) return -1; }
            }
            return Db.update(c, "INSERT INTO vote_requests(uuid,nick,day,created,status) VALUES(?,?,?,?,'PENDING') ON CONFLICT(uuid,day) DO NOTHING",
                    uuid, nick, day, System.currentTimeMillis());
        }).thenAccept(n -> KS.main(() -> {
            if (n < 0) { p.sendMessage(Fmt.msg(Fmt.GRAY + "Сегодня ты уже получил награду за голос.")); return; }
            if (n == 0) { p.sendMessage(Fmt.msg(Fmt.GRAY + "Заявка за сегодня уже отправлена. Администратор проверит её.")); return; }
            p.sendMessage(Fmt.msg(Fmt.GREEN + "Заявка отправлена! Администратор проверит голос на Top-Minecrafter и подтвердит его."));
            for (Player st : Bukkit.getOnlinePlayers()) {
                if (!st.hasPermission("kryvanta.survival.vote.approve")) continue;
                st.sendMessage(Fmt.msg(Fmt.GOLD + "Заявка на голос: " + Fmt.LIGHT + Fmt.esc(nick) + " "
                        + Fmt.GREEN + "<click:run_command:'/ksurv vote approve " + nick + "'>[Подтвердить]</click> "
                        + Fmt.RED + "<click:run_command:'/ksurv vote deny " + nick + "'>[Отклонить]</click>"));
            }
            plugin.discord().staff("Заявка на голос", "Игрок **" + nick + "** просит подтвердить голос за сегодня (" + day + ").\n"
                    + "Проверь на " + url() + " и выполни в игре: `/ksurv vote approve " + nick + "` или `/ksurv vote deny " + nick + "`.");
        }));
    }

    /** Подтверждение администратором: создаёт «голос» за сегодня, который игрок может забрать один раз. */
    public void approve(String admin, String nick, java.util.function.Consumer<String> reply) {
        final String day = plugin.periods().day();
        final long now = System.currentTimeMillis();
        final String nickLc = nick.toLowerCase(Locale.ROOT);
        plugin.db().tx(c -> {
            int ins = Db.update(c, "INSERT INTO votes(nick_lc,nick,service,day,received,source) VALUES(?,?,?,?,?,?) ON CONFLICT DO NOTHING",
                    nickLc, nick, "admin", day, now, "ADMIN:" + admin);
            Db.update(c, "UPDATE vote_requests SET status='APPROVED', decided_by=?, decided_at=? WHERE lower(nick)=? AND day=? AND status='PENDING'", admin, now, nickLc, day);
            return ins;
        }).thenAccept(n -> KS.main(() -> {
            if (n == 0) { reply.accept("Голос " + nick + " за сегодня уже подтверждён."); return; }
            reply.accept("Голос " + nick + " подтверждён. Игрок может получить награду кнопкой «Проверить голосование».");
            Player p = Bukkit.getPlayerExact(nick);
            if (p != null) check(p, null);
        }));
    }

    public void deny(String admin, String nick, java.util.function.Consumer<String> reply) {
        final String day = plugin.periods().day();
        final long now = System.currentTimeMillis();
        plugin.db().submit(c -> Db.update(c, "UPDATE vote_requests SET status='DENIED', decided_by=?, decided_at=? WHERE lower(nick)=? AND day=? AND status='PENDING'",
                admin, now, nick.toLowerCase(Locale.ROOT), day)).thenAccept(n -> KS.main(() -> {
            reply.accept(n > 0 ? "Заявка " + nick + " отклонена." : "Нет ожидающей заявки от " + nick + " за сегодня.");
            Player p = Bukkit.getPlayerExact(nick);
            if (p != null && n > 0) p.sendMessage(Fmt.msg(Fmt.RED + "Голос не найден на Top-Minecrafter, заявка отклонена. Проверь, что указал свой ник."));
        }));
    }

    public java.util.concurrent.CompletableFuture<List<Request>> pending() {
        final String day = plugin.periods().day();
        return plugin.db().submit(c -> {
            List<Request> out = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT id,uuid,nick,day,created FROM vote_requests WHERE status='PENDING' AND day=? ORDER BY id")) {
                ps.setString(1, day);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) out.add(new Request(rs.getLong(1), UUID.fromString(rs.getString(2)), rs.getString(3), rs.getString(4), rs.getLong(5)));
                }
            }
            return out;
        });
    }

    /** Статус за сегодня: 0 — нет голоса, 1 — голос пришёл, награда не забрана, 2 — забрана. */
    public java.util.concurrent.CompletableFuture<Integer> todayStatus(Player p) {
        final String day = plugin.periods().day();
        final String yesterday = plugin.periods().yesterday();
        final long dayStart = plugin.periods().startOfToday();
        final String uuid = p.getUniqueId().toString();
        final String nickLc = p.getName().toLowerCase(Locale.ROOT);
        return plugin.db().submit(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM votes WHERE claimed_by=? AND claimed_at>=?")) {
                ps.setString(1, uuid);
                ps.setLong(2, dayStart);
                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) return 2; }
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM votes WHERE nick_lc=? AND day IN (?,?) AND claimed_at IS NULL")) {
                ps.setString(1, nickLc);
                ps.setString(2, day);
                ps.setString(3, yesterday);
                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) return 1; }
            }
            return 0;
        });
    }
}

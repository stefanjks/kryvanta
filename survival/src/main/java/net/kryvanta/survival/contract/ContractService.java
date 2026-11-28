package net.kryvanta.survival.contract;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Db;
import net.kryvanta.survival.core.Eco;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.core.PlayerState;
import net.kryvanta.survival.prof.Profession;
import net.kryvanta.survival.quest.QuestType;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Доска контрактов между игроками.
 *
 * Деньги заказчика сразу списываются и хранятся «на эскроу» (в самом контракте),
 * исполнитель получает их только после подтверждения: для предметов — автоматически при сдаче
 * (плагин сам проверяет и забирает предметы), для построек — после подтверждения заказчиком
 * (или администратором при споре). Каждая выплата/возврат — атомарная смена статуса в БД +
 * уникальная запись журнала, поэтому двойная оплата невозможна.
 */
public final class ContractService {
    private final KSPlugin plugin;
    private final Map<Long, Contract> cache = new LinkedHashMap<>();
    private final java.util.Set<Long> busy = new java.util.HashSet<>();

    public ContractService(KSPlugin plugin) { this.plugin = plugin; }

    private long cfg(String k, long d) { return plugin.getConfig().getLong("contracts." + k, d); }

    public void load() {
        plugin.db().sync(c -> {
            cache.clear();
            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(
                    "SELECT * FROM contracts WHERE status IN ('OPEN','ACCEPTED','SUBMITTED','DISPUTED') OR (status='COMPLETED' AND collected=0 AND type<>'BUILD') ORDER BY id")) {
                while (rs.next()) {
                    Contract ct = read(rs);
                    if (ct != null) cache.put(ct.id, ct);
                }
            }
            return null;
        }, 30);
        plugin.getLogger().info("[Контракты] Активных: " + cache.size());
    }

    private static Contract read(ResultSet rs) throws java.sql.SQLException {
        try {
            String ex = rs.getString("executor");
            Material m = rs.getString("material") == null ? null : Material.matchMaterial(rs.getString("material"));
            return new Contract(rs.getLong("id"), UUID.fromString(rs.getString("creator")), rs.getString("creator_name"),
                    Contract.Type.valueOf(rs.getString("type")), rs.getString("title"), m, rs.getInt("amount"), rs.getLong("reward"),
                    Contract.Status.valueOf(rs.getString("status")), ex == null ? null : UUID.fromString(ex), rs.getString("executor_name"),
                    rs.getLong("created"), rs.getLong("accepted"), rs.getLong("submitted"), rs.getLong("finished"), rs.getLong("expires"), rs.getInt("collected") == 1);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public Contract get(long id) { return cache.get(id); }

    public List<Contract> board() {
        List<Contract> l = new ArrayList<>();
        for (Contract c : cache.values()) if (c.status == Contract.Status.OPEN) l.add(c);
        l.sort(Comparator.comparingLong((Contract c) -> c.created).reversed());
        return l;
    }

    public List<Contract> mine(UUID id) {
        List<Contract> l = new ArrayList<>();
        for (Contract c : cache.values()) if (id.equals(c.creator) || id.equals(c.executor)) l.add(c);
        l.sort(Comparator.comparingLong((Contract c) -> c.created).reversed());
        return l;
    }

    public List<Contract> disputes() {
        List<Contract> l = new ArrayList<>();
        for (Contract c : cache.values()) if (c.status == Contract.Status.DISPUTED) l.add(c);
        return l;
    }

    private void msg(Player p, String s) { p.sendMessage(Fmt.msg(s)); }

    private static void notify(UUID id, String s) {
        Player p = id == null ? null : Bukkit.getPlayer(id);
        if (p != null) { p.sendMessage(Fmt.msg(s)); KS.click(p); }
    }

    // ------------------------------------------------------------------ создание

    public void createItems(Player p, Contract.Type type, Material mat, int amount, long reward, String rawTitle) {
        if (!type.items) return;
        if (mat == null || mat.isAir() || !mat.isItem()) { msg(p, Fmt.RED + "Возьми в руку предмет, который нужно добыть/доставить."); return; }
        long maxAmount = cfg("max-amount", 2304);
        if (amount < 1 || amount > maxAmount) { msg(p, Fmt.RED + "Количество: от 1 до " + maxAmount + "."); return; }
        String title = rawTitle == null || rawTitle.isBlank() ? type.label + ": " + Fmt.material(mat.name()) + " ×" + amount : rawTitle.trim();
        create(p, type, mat, amount, reward, title);
    }

    public void createBuild(Player p, long reward, String rawTitle) {
        if (rawTitle == null || rawTitle.trim().length() < 5) { msg(p, Fmt.RED + "Опиши постройку: /contract build <награда> <что построить>"); return; }
        create(p, Contract.Type.BUILD, null, 1, reward, rawTitle.trim());
    }

    private void create(Player p, Contract.Type type, Material mat, int amount, long reward, String title) {
        long min = cfg("min-reward", 10), max = cfg("max-reward", 1_000_000);
        if (reward < min || reward > max) { msg(p, Fmt.RED + "Награда: от " + Fmt.kry(min) + " до " + Fmt.kry(max) + "."); return; }
        int open = 0;
        for (Contract c : cache.values()) if (p.getUniqueId().equals(c.creator) && c.active()) open++;
        if (open >= cfg("max-open-per-player", 5)) { msg(p, Fmt.RED + "У тебя уже " + open + " активных контрактов."); return; }
        final String t = title.length() > 60 ? title.substring(0, 60) : title;
        final long fee = Math.round(reward * cfg("fee-percent", 0) / 100.0);
        final long now = System.currentTimeMillis();
        final long expires = now + cfg("expire-days", 7) * 86_400_000L;
        final UUID creator = p.getUniqueId();
        final String cname = p.getName();
        final AtomicLong newId = new AtomicLong();
        plugin.eco().charge(p, reward + fee, "CONTRACT_ESCROW", t, c -> {
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO contracts(creator,creator_name,type,title,material,amount,reward,status,created,expires) VALUES(?,?,?,?,?,?,?,?,?,?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                Db.bind(ps, creator.toString(), cname, type.name(), t, mat == null ? null : mat.name(), amount, reward, "OPEN", now, expires);
                ps.executeUpdate();
                try (ResultSet rs = ps.getGeneratedKeys()) { if (rs.next()) newId.set(rs.getLong(1)); }
            }
            return newId.get() > 0;
        }, r -> {
            if (r == Eco.Result.NO_MONEY) { msg(p, Fmt.RED + "Недостаточно KRY: нужно " + Fmt.kry(reward + fee) + "."); return; }
            if (r != Eco.Result.OK) { msg(p, Fmt.RED + "Не удалось создать контракт, деньги возвращены."); return; }
            Contract ct = new Contract(newId.get(), creator, cname, type, t, mat, amount, reward, Contract.Status.OPEN, null, null, now, 0, 0, 0, expires, false);
            cache.put(ct.id, ct);
            msg(p, Fmt.GREEN + "Контракт #" + ct.id + " размещён на доске. " + Fmt.GRAY + Fmt.kry(reward) + " удержано до выполнения"
                    + (fee > 0 ? " (комиссия " + Fmt.kry(fee) + ")" : "") + ".");
            KS.success(p);
            Bukkit.broadcast(Fmt.msg(Fmt.GRAY + "Новый контракт на доске: " + Fmt.LIGHT + Fmt.esc(t) + Fmt.GRAY + " — награда " + Fmt.GOLD + Fmt.kry(reward)
                    + " " + Fmt.GOLD + "<click:run_command:'/contracts'>[Открыть доску]</click>"));
        });
    }

    // ------------------------------------------------------------------ действия

    public void accept(Player p, Contract c) {
        if (c.status != Contract.Status.OPEN) { msg(p, Fmt.RED + "Контракт уже недоступен."); return; }
        if (p.getUniqueId().equals(c.creator)) { msg(p, Fmt.RED + "Нельзя взять свой контракт."); return; }
        int taken = 0;
        for (Contract x : cache.values()) if (p.getUniqueId().equals(x.executor) && (x.status == Contract.Status.ACCEPTED || x.status == Contract.Status.SUBMITTED)) taken++;
        long maxTaken = cfg("max-accepted-per-player", 3);
        if (taken >= maxTaken) { msg(p, Fmt.RED + "Можно держать не больше " + maxTaken + " контрактов одновременно."); return; }
        if (!busy.add(c.id)) return;
        final long now = System.currentTimeMillis();
        final String uuid = p.getUniqueId().toString(), name = p.getName();
        plugin.db().submit(cn -> Db.update(cn, "UPDATE contracts SET status='ACCEPTED', executor=?, executor_name=?, accepted=? WHERE id=? AND status='OPEN'", uuid, name, now, c.id))
                .whenComplete((n, err) -> KS.main(() -> {
                    busy.remove(c.id);
                    if (err != null || n != 1) { msg(p, Fmt.RED + "Контракт уже взял кто-то другой."); return; }
                    c.status = Contract.Status.ACCEPTED;
                    c.executor = p.getUniqueId();
                    c.executorName = name;
                    c.accepted = now;
                    msg(p, Fmt.GREEN + "Ты взял контракт #" + c.id + ": " + Fmt.LIGHT + Fmt.esc(c.title)
                            + Fmt.GRAY + (c.type.items ? ". Принеси предметы и сдай их в меню контракта." : ". Когда построишь — нажми «Сообщить о выполнении»."));
                    notify(c.creator, Fmt.LIGHT + Fmt.esc(name) + Fmt.GRAY + " взял твой контракт #" + c.id + " «" + Fmt.esc(c.title) + "».");
                }));
    }

    public static boolean plain(ItemStack it, Material m) {
        return it != null && it.getType() == m && it.isSimilar(new ItemStack(m));
    }

    public static int countPlain(PlayerInventory inv, Material m) {
        int n = 0;
        for (ItemStack it : inv.getStorageContents()) if (plain(it, m)) n += it.getAmount();
        return n;
    }

    private static void removePlain(PlayerInventory inv, Material m, int amount) {
        ItemStack[] cont = inv.getStorageContents();
        for (int i = 0; i < cont.length && amount > 0; i++) {
            ItemStack it = cont[i];
            if (!plain(it, m)) continue;
            int take = Math.min(amount, it.getAmount());
            amount -= take;
            if (take == it.getAmount()) cont[i] = null;
            else it.setAmount(it.getAmount() - take);
        }
        inv.setStorageContents(cont);
    }

    private static void give(Player p, Material m, int amount) {
        while (amount > 0) {
            int n = Math.min(amount, m.getMaxStackSize());
            amount -= n;
            for (ItemStack left : p.getInventory().addItem(new ItemStack(m, n)).values()) p.getWorld().dropItemNaturally(p.getLocation(), left);
        }
    }

    /** Сдача предметов: плагин сам проверяет количество, забирает их и сразу оплачивает. */
    public void deliver(Player p, Contract c) {
        if (!c.type.items || c.status != Contract.Status.ACCEPTED || !p.getUniqueId().equals(c.executor)) return;
        int have = countPlain(p.getInventory(), c.material);
        if (have < c.amount) {
            msg(p, Fmt.RED + "Нужно " + c.amount + " шт. (" + Fmt.material(c.material.name()) + "), у тебя " + have + ". Подходят только обычные предметы без зачарований и названий.");
            return;
        }
        if (!busy.add(c.id)) return;
        removePlain(p.getInventory(), c.material, c.amount);
        final String uuid = p.getUniqueId().toString();
        final long now = System.currentTimeMillis();
        plugin.eco().reward(p, c.reward, "CONTRACT_PAY", "contract:" + c.id + ":pay", c.title,
                cn -> Db.update(cn, "UPDATE contracts SET status='COMPLETED', finished=? WHERE id=? AND status='ACCEPTED' AND executor=?", now, c.id, uuid) == 1,
                r -> {
                    busy.remove(c.id);
                    if (r == Eco.Result.GUARD_FAILED || r == Eco.Result.DUPLICATE) {
                        give(p, c.material, c.amount); // контракт уже закрыт/изменён — предметы возвращаем
                        msg(p, Fmt.RED + "Контракт уже закрыт, предметы возвращены.");
                        return;
                    }
                    c.status = Contract.Status.COMPLETED;
                    c.finished = now;
                    completedBy(p, c, r == Eco.Result.OK);
                    notify(c.creator, Fmt.GREEN + "Контракт #" + c.id + " выполнен! " + Fmt.GOLD + "<click:run_command:'/contracts mine'>[Забрать предметы]</click>");
                });
    }

    private void completedBy(Player p, Contract c, boolean paid) {
        if (paid) msg(p, Fmt.GREEN + "Контракт #" + c.id + " выполнен! " + Fmt.GOLD + "+" + Fmt.kry(c.reward));
        else msg(p, Fmt.RED + "Контракт закрыт, но KRY не зачислились — запись в журнале, напиши администрации.");
        KS.coin(p);
        PlayerState s = plugin.players().get(p);
        s.contractsDone++;
        s.dirty = true;
        plugin.professions().addXp(p, Profession.TRADER, plugin.getConfig().getLong("professions.xp.trader.contract", 20));
        plugin.quests().progress(p, QuestType.CONTRACT, c.type.name(), 1);
        plugin.achievements().check(p);
    }

    public void submit(Player p, Contract c) {
        if (c.type.items || c.status != Contract.Status.ACCEPTED || !p.getUniqueId().equals(c.executor)) return;
        final long now = System.currentTimeMillis();
        transition(c, "ACCEPTED", "SUBMITTED", "submitted=" + now, ok -> {
            if (!ok) return;
            c.status = Contract.Status.SUBMITTED;
            c.submitted = now;
            msg(p, Fmt.GREEN + "Заказчик получит уведомление и проверит постройку. Если он не ответит за "
                    + cfg("auto-confirm-hours", 72) + " ч, оплата придёт автоматически.");
            notify(c.creator, Fmt.LIGHT + Fmt.esc(c.executorName) + Fmt.GRAY + " сообщил о выполнении контракта #" + c.id + ". "
                    + Fmt.GOLD + "<click:run_command:'/contracts mine'>[Проверить]</click>");
        });
    }

    public void confirm(Player p, Contract c) {
        if (c.type.items || c.status != Contract.Status.SUBMITTED || !p.getUniqueId().equals(c.creator)) return;
        payExecutor(c, Contract.Status.SUBMITTED, ok -> {
            if (ok) msg(p, Fmt.GREEN + "Оплата отправлена исполнителю. Спасибо!");
        });
    }

    public void reject(Player p, Contract c) {
        if (c.type.items || c.status != Contract.Status.SUBMITTED || !p.getUniqueId().equals(c.creator)) return;
        transition(c, "SUBMITTED", "ACCEPTED", "submitted=0", ok -> {
            if (!ok) return;
            c.status = Contract.Status.ACCEPTED;
            c.submitted = 0;
            msg(p, Fmt.GRAY + "Контракт возвращён в работу.");
            notify(c.executor, Fmt.RED + "Заказчик не принял работу по контракту #" + c.id + ". Доделай или открой спор в меню контракта.");
        });
    }

    public void dispute(Player p, Contract c) {
        boolean party = p.getUniqueId().equals(c.executor) || p.getUniqueId().equals(c.creator);
        if (!party || c.type.items || !(c.status == Contract.Status.ACCEPTED || c.status == Contract.Status.SUBMITTED)) return;
        String from = c.status.name();
        transition(c, from, "DISPUTED", null, ok -> {
            if (!ok) return;
            c.status = Contract.Status.DISPUTED;
            msg(p, Fmt.GOLD + "Спор открыт. Администрация проверит постройку и решит, кому достанется " + Fmt.kry(c.reward) + ".");
            for (Player st : Bukkit.getOnlinePlayers()) if (st.hasPermission("kryvanta.survival.admin"))
                st.sendMessage(Fmt.msg(Fmt.GOLD + "Спор по контракту #" + c.id + ": " + Fmt.esc(c.title) + " " + Fmt.GREEN
                        + "<click:suggest_command:'/ksurv contract resolve " + c.id + " pay'>[Оплатить]</click> " + Fmt.RED
                        + "<click:suggest_command:'/ksurv contract resolve " + c.id + " refund'>[Вернуть заказчику]</click>"));
            plugin.discord().staff("Спор по контракту #" + c.id, "Заказчик: " + c.creatorName + ", исполнитель: " + c.executorName + "\n«" + c.title
                    + "», награда " + c.reward + " KRY.\nРешение: `/ksurv contract resolve " + c.id + " pay|refund`");
        });
    }

    public void cancel(Player p, Contract c) {
        if (c.status != Contract.Status.OPEN || !p.getUniqueId().equals(c.creator)) { msg(p, Fmt.RED + "Отменить можно только контракт, который ещё никто не взял."); return; }
        refundCreator(c, Contract.Status.OPEN, Contract.Status.CANCELLED, ok -> { if (ok) msg(p, Fmt.GRAY + "Контракт отменён, " + Fmt.kry(c.reward) + " возвращены."); });
    }

    public void abandon(Player p, Contract c) {
        if (c.status != Contract.Status.ACCEPTED || !p.getUniqueId().equals(c.executor)) return;
        transition(c, "ACCEPTED", "OPEN", "executor=NULL, executor_name=NULL, accepted=0", ok -> {
            if (!ok) return;
            c.status = Contract.Status.OPEN;
            c.executor = null;
            c.executorName = null;
            msg(p, Fmt.GRAY + "Ты отказался от контракта #" + c.id + ".");
            notify(c.creator, Fmt.GRAY + "Исполнитель отказался от контракта #" + c.id + ", он снова на доске.");
        });
    }

    public void collect(Player p, Contract c) {
        if (!c.type.items || c.status != Contract.Status.COMPLETED || c.collected || !p.getUniqueId().equals(c.creator)) return;
        if (!busy.add(c.id)) return;
        plugin.db().submit(cn -> Db.update(cn, "UPDATE contracts SET collected=1 WHERE id=? AND collected=0 AND status='COMPLETED'", c.id)).whenComplete((n, err) -> KS.main(() -> {
            busy.remove(c.id);
            if (err != null || n != 1) { msg(p, Fmt.RED + "Предметы уже забраны."); return; }
            c.collected = true;
            cache.remove(c.id);
            if (!p.isOnline()) {
                // игрок вышел — вернём отметку, чтобы предметы не пропали
                plugin.db().run(cn -> Db.update(cn, "UPDATE contracts SET collected=0 WHERE id=?", c.id));
                c.collected = false;
                cache.put(c.id, c);
                return;
            }
            give(p, c.material, c.amount);
            msg(p, Fmt.GREEN + "Получено: " + Fmt.material(c.material.name()) + " ×" + c.amount);
            KS.coin(p);
        }));
    }

    // ------------------------------------------------------------------ админ и таймеры

    public void adminResolve(long id, boolean pay, Consumer<String> reply) {
        Contract c = cache.get(id);
        if (c == null || c.status != Contract.Status.DISPUTED) { reply.accept("Контракт #" + id + " не в споре."); return; }
        if (pay) payExecutor(c, Contract.Status.DISPUTED, ok -> reply.accept(ok ? "Оплачено исполнителю." : "Не удалось."));
        else refundCreator(c, Contract.Status.DISPUTED, Contract.Status.REFUNDED, ok -> {
            reply.accept(ok ? "Деньги возвращены заказчику." : "Не удалось.");
            if (ok) notify(c.executor, Fmt.RED + "Спор по контракту #" + c.id + " решён в пользу заказчика.");
        });
    }

    private void payExecutor(Contract c, Contract.Status from, Consumer<Boolean> cb) {
        if (c.executor == null || !busy.add(c.id)) { cb.accept(false); return; }
        final long now = System.currentTimeMillis();
        final String exec = c.executor.toString();
        OfflinePlayer op = Bukkit.getOfflinePlayer(c.executor);
        plugin.eco().reward(op, c.reward, "CONTRACT_PAY", "contract:" + c.id + ":pay", c.title, cn -> {
            if (Db.update(cn, "UPDATE contracts SET status='COMPLETED', finished=? WHERE id=? AND status=?", now, c.id, from.name()) != 1) return false;
            if (Bukkit.getPlayer(c.executor) == null) Db.update(cn, "UPDATE players SET contracts_done=contracts_done+1 WHERE uuid=?", exec);
            return true;
        }, r -> {
            busy.remove(c.id);
            boolean ok = r == Eco.Result.OK || r == Eco.Result.FAILED;
            if (ok) {
                c.status = Contract.Status.COMPLETED;
                c.finished = now;
                cache.remove(c.id);
                Player ex = Bukkit.getPlayer(c.executor);
                if (ex != null) completedBy(ex, c, r == Eco.Result.OK);
                notify(c.creator, Fmt.GRAY + "Контракт #" + c.id + " закрыт, исполнитель получил оплату.");
            }
            cb.accept(ok);
        });
    }

    private void refundCreator(Contract c, Contract.Status from, Contract.Status to, Consumer<Boolean> cb) {
        if (!busy.add(c.id)) { cb.accept(false); return; }
        final long now = System.currentTimeMillis();
        plugin.eco().reward(Bukkit.getOfflinePlayer(c.creator), c.reward, "CONTRACT_REFUND", "contract:" + c.id + ":refund", c.title,
                cn -> Db.update(cn, "UPDATE contracts SET status=?, finished=? WHERE id=? AND status=?", to.name(), now, c.id, from.name()) == 1,
                r -> {
                    busy.remove(c.id);
                    boolean ok = r == Eco.Result.OK || r == Eco.Result.FAILED;
                    if (ok) {
                        c.status = to;
                        cache.remove(c.id);
                        notify(c.creator, Fmt.GRAY + "Возврат по контракту #" + c.id + ": " + Fmt.GOLD + "+" + Fmt.kry(c.reward));
                    }
                    cb.accept(ok);
                });
    }

    private void transition(Contract c, String from, String to, String extraSet, Consumer<Boolean> cb) {
        if (!busy.add(c.id)) { cb.accept(false); return; }
        String sql = "UPDATE contracts SET status=?" + (extraSet == null ? "" : ", " + extraSet) + " WHERE id=? AND status=?";
        plugin.db().submit(cn -> Db.update(cn, sql, to, c.id, from)).whenComplete((n, err) -> KS.main(() -> {
            busy.remove(c.id);
            cb.accept(err == null && n == 1);
        }));
    }

    public void tick() {
        long now = System.currentTimeMillis();
        long acceptTimeout = cfg("accept-timeout-hours", 48) * 3_600_000L;
        long autoConfirm = cfg("auto-confirm-hours", 72) * 3_600_000L;
        for (Contract c : new ArrayList<>(cache.values())) {
            if (busy.contains(c.id)) continue;
            if (c.status == Contract.Status.OPEN && c.expires > 0 && c.expires < now) {
                refundCreator(c, Contract.Status.OPEN, Contract.Status.CANCELLED, ok -> {});
            } else if (c.status == Contract.Status.ACCEPTED && c.accepted > 0 && now - c.accepted > acceptTimeout) {
                UUID ex = c.executor;
                long newExpires = Math.max(c.expires, now + 86_400_000L);
                transition(c, "ACCEPTED", "OPEN", "executor=NULL, executor_name=NULL, accepted=0, expires=" + newExpires, ok -> {
                    if (!ok) return;
                    c.status = Contract.Status.OPEN;
                    c.executor = null;
                    c.executorName = null;
                    c.expires = newExpires;
                    notify(ex, Fmt.GRAY + "Время на контракт #" + c.id + " вышло, он вернулся на доску.");
                });
            } else if (c.status == Contract.Status.SUBMITTED && c.submitted > 0 && now - c.submitted > autoConfirm) {
                payExecutor(c, Contract.Status.SUBMITTED, ok -> {});
            }
        }
    }

    /** Напоминание при входе: что ждёт действий игрока. */
    public void remind(Player p) {
        int toCheck = 0, toCollect = 0;
        for (Contract c : cache.values()) {
            if (!p.getUniqueId().equals(c.creator)) continue;
            if (c.status == Contract.Status.SUBMITTED) toCheck++;
            if (c.status == Contract.Status.COMPLETED && !c.collected && c.type.items) toCollect++;
        }
        if (toCheck + toCollect == 0) return;
        msg(p, Fmt.GOLD + "Контракты: " + Fmt.GRAY + (toCheck > 0 ? "ждут проверки — " + toCheck + ". " : "")
                + (toCollect > 0 ? "готовы к получению — " + toCollect + ". " : "") + Fmt.GOLD + "<click:run_command:'/contracts mine'>[Открыть]</click>");
    }
}

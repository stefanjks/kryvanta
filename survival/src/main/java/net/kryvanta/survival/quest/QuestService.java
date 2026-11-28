package net.kryvanta.survival.quest;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Db;
import net.kryvanta.survival.core.Eco;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.core.PlayerState;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Задания: загрузка из quests.yml, выбор активных на день/неделю (одинаково для всех игроков,
 * детерминированно по дате), учёт прогресса и выдача наград через журнал без повторов.
 */
public final class QuestService {
    public enum Status { IN_PROGRESS, READY, CLAIMED }

    private final KSPlugin plugin;
    private final Map<String, QuestDef> all = new LinkedHashMap<>();
    private final Map<Category, List<QuestDef>> active = new EnumMap<>(Category.class);
    private final Map<Category, Integer> counts = new EnumMap<>(Category.class);
    private int professionCount = 1;
    private String salt = "kryvanta";
    private String activeDay = "", activeWeek = "";
    private final Map<String, Long> community = new HashMap<>();
    private final Set<String> communityDirty = new HashSet<>();

    public QuestService(KSPlugin plugin) { this.plugin = plugin; }

    public void load(YamlConfiguration cfg) {
        all.clear();
        ConfigurationSection st = cfg.getConfigurationSection("settings");
        counts.put(Category.DAILY, st == null ? 4 : st.getInt("daily-count", 4));
        counts.put(Category.WEEKLY, st == null ? 3 : st.getInt("weekly-count", 3));
        counts.put(Category.EVENT, st == null ? 2 : st.getInt("event-count", 2));
        counts.put(Category.COMMUNITY, st == null ? 1 : st.getInt("community-count", 1));
        counts.put(Category.SETTLEMENT, st == null ? 2 : st.getInt("settlement-count", 2));
        professionCount = st == null ? 1 : st.getInt("profession-count", 1);
        salt = st == null ? "kryvanta" : st.getString("seed", "kryvanta");
        ConfigurationSection qs = cfg.getConfigurationSection("quests");
        if (qs != null) {
            for (String id : qs.getKeys(false)) {
                ConfigurationSection q = qs.getConfigurationSection(id);
                if (q == null) continue;
                try {
                    Category cat = Category.valueOf(q.getString("category", "daily").toUpperCase(Locale.ROOT));
                    QuestType type = QuestType.valueOf(q.getString("type", "PLAYTIME").toUpperCase(Locale.ROOT));
                    Set<String> filters = new HashSet<>();
                    for (String f : q.getStringList("filter")) filters.add(f.toUpperCase(Locale.ROOT));
                    Material icon = Material.matchMaterial(q.getString("icon", "PAPER"));
                    List<String> desc = q.getStringList("description");
                    if (desc.isEmpty() && q.isString("description")) desc = List.of(q.getString("description"));
                    QuestDef d = new QuestDef(id, cat, type, filters, Math.max(1, q.getLong("amount", 1)), Math.max(0, q.getLong("reward", 0)),
                            Math.max(0, q.getLong("xp", 10)), q.getString("name", id), desc, icon == null ? Material.PAPER : icon,
                            q.getString("profession", null) == null ? null : q.getString("profession").toUpperCase(Locale.ROOT),
                            q.getBoolean("always", false), Math.max(1, q.getInt("weight", 10)), Math.max(1, q.getLong("min-contribution", 1)));
                    all.put(id, d);
                } catch (IllegalArgumentException ex) {
                    plugin.getLogger().warning("[Задания] Пропущено задание " + id + ": " + ex.getMessage());
                }
            }
        }
        activeDay = "";
        activeWeek = "";
        refresh(false);
        plugin.getLogger().info("[Задания] Загружено заданий: " + all.size());
    }

    public QuestDef get(String id) { return all.get(id); }

    public java.util.Collection<QuestDef> all() { return all.values(); }

    public String period(Category c) {
        return switch (c.period) {
            case DAY -> plugin.periods().day();
            case WEEK -> plugin.periods().week();
            case ONCE -> "once";
        };
    }

    /** Проверка смены дня/недели, вызывается раз в минуту. */
    public void refresh(boolean announce) {
        String day = plugin.periods().day(), week = plugin.periods().week();
        if (day.equals(activeDay) && week.equals(activeWeek)) return;
        boolean dayChanged = !day.equals(activeDay) && !activeDay.isEmpty();
        boolean weekChanged = !week.equals(activeWeek) && !activeWeek.isEmpty();
        activeDay = day;
        activeWeek = week;
        active.clear();
        for (Category c : Category.values()) {
            List<QuestDef> pool = new ArrayList<>();
            for (QuestDef d : all.values()) if (d.category() == c) pool.add(d);
            List<QuestDef> chosen;
            if (c == Category.SPECIAL) chosen = pool;
            else if (c == Category.PROFESSION) {
                chosen = new ArrayList<>();
                Map<String, List<QuestDef>> byProf = new HashMap<>();
                for (QuestDef d : pool) byProf.computeIfAbsent(String.valueOf(d.profession()), k -> new ArrayList<>()).add(d);
                for (Map.Entry<String, List<QuestDef>> e : byProf.entrySet())
                    chosen.addAll(pick(e.getValue(), professionCount, period(c) + ":" + c + ":" + e.getKey()));
            } else chosen = pick(pool, counts.getOrDefault(c, 3), period(c) + ":" + c);
            active.put(c, chosen);
        }
        loadCommunity();
        if (announce && (dayChanged || weekChanged)) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.sendMessage(Fmt.msg((weekChanged ? "Новая неделя! Обновлены еженедельные задания и задания сообщества. " : "Новый день! Ежедневные задания обновлены. ")
                        + Fmt.GOLD + "<click:run_command:'/quests'><hover:show_text:'Открыть задания'>[Открыть /quests]</hover></click>"));
            }
        }
    }

    /** Взвешенный выбор без повторов, одинаковый для всех (зерно = период + категория). */
    List<QuestDef> pick(List<QuestDef> pool, int count, String seedKey) {
        List<QuestDef> out = new ArrayList<>();
        List<QuestDef> rest = new ArrayList<>();
        for (QuestDef d : pool) (d.always() ? out : rest).add(d);
        Random rnd = new Random((seedKey + ":" + salt).hashCode());
        int need = Math.max(0, count - out.size());
        while (need-- > 0 && !rest.isEmpty()) {
            int total = 0;
            for (QuestDef d : rest) total += d.weight();
            int r = rnd.nextInt(total);
            for (int i = 0; i < rest.size(); i++) {
                r -= rest.get(i).weight();
                if (r < 0) { out.add(rest.remove(i)); break; }
            }
        }
        return out;
    }

    public List<QuestDef> active(Category c) { return active.getOrDefault(c, List.of()); }

    /** Задания категории, которые видит игрок (с учётом профессии). */
    public List<QuestDef> visible(Player p, Category c) {
        List<QuestDef> list = active(c);
        if (c != Category.PROFESSION) return list;
        String prof = plugin.players().get(p).profession;
        List<QuestDef> out = new ArrayList<>();
        for (QuestDef d : list) if (prof != null && prof.equalsIgnoreCase(d.profession())) out.add(d);
        return out;
    }

    public void progress(Player p, QuestType type, String key, long amount) {
        if (amount <= 0) return;
        PlayerState s = plugin.players().get(p);
        for (Category c : Category.values()) {
            for (QuestDef d : active(c)) {
                if (d.type() != type || !d.matches(key)) continue;
                String per = period(c);
                switch (c) {
                    case PROFESSION -> {
                        if (s.profession == null || !s.profession.equalsIgnoreCase(d.profession())) continue;
                        personal(p, s, d, per, amount);
                    }
                    case COMMUNITY -> communityProgress(p, s, d, per, amount);
                    case SETTLEMENT -> plugin.settlements().questProgress(p, d, per, amount);
                    default -> personal(p, s, d, per, amount);
                }
            }
        }
    }

    private void personal(Player p, PlayerState s, QuestDef d, String per, long amount) {
        PlayerState.QP q = s.qp(d.id(), per);
        if (q.claimed || q.progress >= d.amount()) return;
        q.progress = Math.min(d.amount(), q.progress + amount);
        q.dirty = true;
        if (q.progress >= d.amount() && !q.notified) {
            q.notified = true;
            if (d.type() == QuestType.VOTE) return; // награду за голос выдаёт VoteService сразу
            p.sendMessage(Fmt.msg(Fmt.GREEN + "✔ Задание выполнено: " + Fmt.LIGHT + d.name() + Fmt.GRAY + ". Награда: " + Fmt.GOLD + Fmt.kry(d.reward()))
                    .clickEvent(ClickEvent.runCommand("/quests"))
                    .hoverEvent(HoverEvent.showText(Fmt.mm(Fmt.GOLD + "Нажми, чтобы открыть задания и забрать награду"))));
            KS.sound(p, "minecraft:ui.toast.challenge_complete", 0.6f, 1.2f);
        }
    }

    private void communityProgress(Player p, PlayerState s, QuestDef d, String per, long amount) {
        String key = d.id() + "|" + per;
        long total = community.getOrDefault(key, 0L);
        PlayerState.QP q = s.qp(d.id(), per);
        if (q.progress < d.amount()) {
            q.progress = Math.min(d.amount(), q.progress + amount);
            q.dirty = true;
        }
        if (total >= d.amount()) return;
        long nt = Math.min(d.amount(), total + amount);
        community.put(key, nt);
        communityDirty.add(key);
        if (nt >= d.amount()) {
            Bukkit.broadcast(Fmt.msg(Fmt.GOLD + "✦ Задание сообщества выполнено: " + Fmt.LIGHT + d.name() + Fmt.GRAY
                    + "! Все, кто внёс вклад (от " + d.minContribution() + " " + d.type().unit + "), могут забрать награду в /quests."));
            plugin.discord().announce("✦ Задание сообщества выполнено!", "Игроки KRYVANTA вместе выполнили: " + strip(d.name()), 0x7CFC8A);
        }
    }

    public long communityTotal(QuestDef d) {
        return community.getOrDefault(d.id() + "|" + period(d.category()), 0L);
    }

    private void loadCommunity() {
        String week = plugin.periods().week();
        plugin.db().submit(c -> {
            Map<String, Long> m = new HashMap<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT quest,total FROM community WHERE period=?")) {
                ps.setString(1, week);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) m.put(rs.getString(1) + "|" + week, rs.getLong(2));
                }
            }
            return m;
        }).thenAccept(m -> KS.main(() -> {
            for (Map.Entry<String, Long> e : m.entrySet()) community.merge(e.getKey(), e.getValue(), Math::max);
        }));
    }

    public void flushCommunity() {
        if (communityDirty.isEmpty()) return;
        List<Object[]> rows = new ArrayList<>();
        for (String k : communityDirty) {
            String[] parts = k.split("\\|", 2);
            rows.add(new Object[]{parts[0], parts[1], community.getOrDefault(k, 0L)});
        }
        communityDirty.clear();
        plugin.db().run(c -> {
            for (Object[] r : rows)
                Db.update(c, "INSERT INTO community(quest,period,total) VALUES(?,?,?) ON CONFLICT(quest,period) DO UPDATE SET total=MAX(total,excluded.total)", r);
        });
    }

    public Status status(Player p, QuestDef d) {
        PlayerState s = plugin.players().get(p);
        PlayerState.QP q = s.peek(d.id(), period(d.category()));
        if (q != null && q.claimed) return Status.CLAIMED;
        if (d.category() == Category.COMMUNITY) {
            boolean done = communityTotal(d) >= d.amount();
            return done && q != null && q.progress >= d.minContribution() ? Status.READY : Status.IN_PROGRESS;
        }
        if (d.category() == Category.SETTLEMENT) return Status.IN_PROGRESS;
        return q != null && q.progress >= d.amount() ? Status.READY : Status.IN_PROGRESS;
    }

    public long progressOf(Player p, QuestDef d) {
        PlayerState.QP q = plugin.players().get(p).peek(d.id(), period(d.category()));
        return q == null ? 0 : q.progress;
    }

    /** Забрать награду. Повторный клик/повторный вызов не выдаст награду второй раз. */
    public void claim(Player p, QuestDef d, Runnable after) {
        if (d.type() == QuestType.VOTE || d.category() == Category.SETTLEMENT) return;
        if (status(p, d) != Status.READY) return;
        PlayerState s = plugin.players().get(p);
        String per = period(d.category());
        PlayerState.QP q = s.qp(d.id(), per);
        q.claimed = true; // сразу в памяти — второй клик ничего не даст
        final long progress = q.progress;
        final String uuid = p.getUniqueId().toString();
        final boolean comm = d.category() == Category.COMMUNITY;
        final long commTotal = comm ? communityTotal(d) : 0;
        final long need = comm ? d.minContribution() : d.amount();
        String ref = "quest:" + uuid + ":" + d.id() + ":" + per;
        plugin.eco().reward(p, d.reward(), "QUEST", ref, d.id(), c -> {
            Db.update(c, "INSERT INTO quest_progress(uuid,quest,period,progress,claimed) VALUES(?,?,?,?,0) " +
                    "ON CONFLICT(uuid,quest,period) DO UPDATE SET progress=MAX(progress,excluded.progress)", uuid, d.id(), per, progress);
            if (comm) {
                Db.update(c, "INSERT INTO community(quest,period,total) VALUES(?,?,?) ON CONFLICT(quest,period) DO UPDATE SET total=MAX(total,excluded.total)", d.id(), per, commTotal);
                try (PreparedStatement ps = c.prepareStatement("SELECT total FROM community WHERE quest=? AND period=?")) {
                    ps.setString(1, d.id());
                    ps.setString(2, per);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next() || rs.getLong(1) < d.amount()) return false;
                    }
                }
            }
            return Db.update(c, "UPDATE quest_progress SET claimed=1 WHERE uuid=? AND quest=? AND period=? AND claimed=0 AND progress>=?", uuid, d.id(), per, need) == 1;
        }, r -> {
            if (r == Eco.Result.OK) {
                onCompleted(p, s, d);
                p.sendMessage(Fmt.msg(Fmt.GREEN + "Награда получена: " + Fmt.GOLD + "+" + Fmt.kry(d.reward()) + Fmt.GRAY + " и " + Fmt.AQUA + "+" + d.xp() + " опыта заданий"));
                KS.coin(p);
            } else if (r == Eco.Result.FAILED) {
                p.sendMessage(Fmt.msg(Fmt.RED + "Не удалось зачислить KRY. Запись сохранена в журнале — напиши администрации."));
            } else {
                p.sendMessage(Fmt.msg(Fmt.GRAY + "Награда за это задание уже получена."));
            }
            if (after != null) after.run();
        });
    }

    /** Общая часть после получения награды (используется и голосованием). */
    public void onCompleted(Player p, PlayerState s, QuestDef d) {
        long before = level(s.questXp);
        s.questXp += d.xp();
        s.questsDone++;
        if (d.category() == Category.DAILY) s.dailyDone++;
        s.dirty = true;
        long after = level(s.questXp);
        if (after > before) {
            p.sendMessage(Fmt.msg(Fmt.GOLD + "✦ Новый уровень заданий: " + Fmt.LIGHT + after + Fmt.GOLD + " ✦"));
            KS.success(p);
        }
        plugin.achievements().check(p);
    }

    public static long level(long xp) { return 1 + (long) Math.floor(Math.sqrt(xp / 40.0)); }

    public static long xpForLevel(long level) { return 40L * (level - 1) * (level - 1); }

    private static String strip(String mm) { return Fmt.MM.stripTags(mm); }
}

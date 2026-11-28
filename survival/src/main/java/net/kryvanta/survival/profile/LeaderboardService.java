package net.kryvanta.survival.profile;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.settle.Settlement;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Таблицы лидеров. Пересчёт раз в 10 минут, чтобы не нагружать сервер. */
public final class LeaderboardService {
    public enum Board {
        KRY("Богачи KRY", Material.GOLD_BLOCK, "KRY"),
        QUESTS("Задания", Material.WRITABLE_BOOK, "опыта заданий"),
        ACTIVE("Активная игра", Material.CLOCK, "мин."),
        REP("Уважение", Material.EMERALD, "уважения"),
        VOTES("Голоса за сервер", Material.POPPY, "голосов"),
        DUNGEONS("Подземелья", Material.IRON_BARS, "подземелий"),
        PROFESSION("Профессии", Material.IRON_PICKAXE, "опыта профессии"),
        SETTLEMENTS("Поселения", Material.BELL, "опыта поселения");

        public final String label;
        public final Material icon;
        public final String unit;

        Board(String label, Material icon, String unit) {
            this.label = label;
            this.icon = icon;
            this.unit = unit;
        }
    }

    public record Entry(UUID uuid, String name, long value) {}

    private final KSPlugin plugin;
    private final Map<Board, List<Entry>> boards = new EnumMap<>(Board.class);
    private long updatedAt;

    public LeaderboardService(KSPlugin plugin) { this.plugin = plugin; }

    public List<Entry> get(Board b) { return boards.getOrDefault(b, List.of()); }

    public long updatedAt() { return updatedAt; }

    public void start() { KS.timer(100, 20L * 600, this::recompute); }

    public void recompute() {
        plugin.players().saveAll();
        plugin.db().submit(c -> {
            Map<Board, List<Entry>> m = new EnumMap<>(Board.class);
            m.put(Board.QUESTS, top(c, "quest_xp"));
            m.put(Board.ACTIVE, top(c, "active_minutes"));
            m.put(Board.REP, top(c, "rep"));
            m.put(Board.VOTES, top(c, "votes"));
            m.put(Board.DUNGEONS, top(c, "dungeons_done"));
            List<Entry> prof = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT p.uuid, p.name, MAX(x.xp) m FROM prof_xp x JOIN players p ON p.uuid=x.uuid GROUP BY p.uuid ORDER BY m DESC LIMIT 10");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) prof.add(new Entry(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getLong(3)));
            }
            m.put(Board.PROFESSION, prof);
            List<Entry> all = new ArrayList<>();
            long since = System.currentTimeMillis() - 90L * 24 * 3600 * 1000;
            try (PreparedStatement ps = c.prepareStatement("SELECT uuid,name FROM players WHERE last_seen>=? ORDER BY last_seen DESC LIMIT 500")) {
                ps.setLong(1, since);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) all.add(new Entry(UUID.fromString(rs.getString(1)), rs.getString(2), 0));
                }
            }
            m.put(Board.KRY, all);
            return m;
        }).thenAccept(m -> KS.main(() -> {
            // Балансы читаем в основном потоке через Vault.
            List<Entry> kry = new ArrayList<>();
            for (Entry e : m.get(Board.KRY)) {
                OfflinePlayer op = Bukkit.getOfflinePlayer(e.uuid());
                kry.add(new Entry(e.uuid(), e.name(), plugin.eco().balance(op)));
            }
            kry.sort(Comparator.comparingLong(Entry::value).reversed());
            m.put(Board.KRY, new ArrayList<>(kry.subList(0, Math.min(10, kry.size()))));
            List<Entry> st = new ArrayList<>();
            for (Settlement s : plugin.settlements().top(10)) st.add(new Entry(null, s.name, s.xp));
            m.put(Board.SETTLEMENTS, st);
            boards.clear();
            boards.putAll(m);
            updatedAt = System.currentTimeMillis();
        }));
    }

    private static List<Entry> top(java.sql.Connection c, String col) throws java.sql.SQLException {
        List<Entry> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT uuid,name," + col + " FROM players WHERE " + col + ">0 ORDER BY " + col + " DESC LIMIT 10");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) out.add(new Entry(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getLong(3)));
        }
        return out;
    }

    /** Текст таблицы активности за сегодня — для Discord. */
    public void postDailyActivity() {
        final String day = plugin.periods().day();
        plugin.players().saveAll();
        plugin.db().submit(c -> {
            StringBuilder b = new StringBuilder();
            try (PreparedStatement ps = c.prepareStatement("SELECT p.name, a.minutes FROM daily_activity a JOIN players p ON p.uuid=a.uuid WHERE a.day=? ORDER BY a.minutes DESC LIMIT 10")) {
                ps.setString(1, day);
                try (ResultSet rs = ps.executeQuery()) {
                    int i = 1;
                    while (rs.next()) b.append(i++).append(". **").append(rs.getString(1)).append("** — ").append(Fmt.minutes(rs.getLong(2))).append('\n');
                }
            }
            return b.toString();
        }).thenAccept(text -> {
            if (!text.isEmpty()) plugin.discord().announce("📊 Активность игроков за " + day, text, 0x7FD8FF);
        });
    }
}

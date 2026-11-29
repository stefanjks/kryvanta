package net.kryvanta.kcore.stats;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.db.Database;
import net.kryvanta.kcore.role.Role;
import net.kryvanta.kcore.role.RoleService;
import net.kryvanta.kcore.util.Text;

/**
 * Статистика рабочего времени (Owner Staff Analytics). Время смены режется по границам периода,
 * время офлайн не считается (смена закрывается при выходе, после сбоя — по последнему «пульсу»).
 */
public final class StaffStats {
    public enum Period {
        TODAY("Сегодня"), YESTERDAY("Вчера"), WEEK("Последние 7 дней"), MONTH("Последние 30 дней"), ALL("За всё время");
        public final String ru;

        Period(String ru) {
            this.ru = ru;
        }
    }

    public static final class Row {
        public final String uuid;
        public String name;
        public Role role;
        public long timeMs;
        public int sessions, incomplete, punishments, actions, reports, denied;
        public long first, last;
        public boolean online;

        Row(String uuid, String name, Role role) {
            this.uuid = uuid;
            this.name = name;
            this.role = role;
        }
    }

    public record Range(long from, long to, String title) {}
    public record SessionRow(long id, String uuid, String name, String role, long start, long end, long duration, String reason,
                             int punishments, int actions, int reports, boolean open) {}

    private final KryvantaCore plugin;
    private final Database db;

    public StaffStats(KryvantaCore plugin, Database db) {
        this.plugin = plugin;
        this.db = db;
    }

    public Range range(Period p) {
        ZoneId z = plugin.settings().zone;
        LocalDate today = LocalDate.now(z);
        long now = System.currentTimeMillis();
        return switch (p) {
            case TODAY -> new Range(start(today, z), now, "СЕГОДНЯ — " + Text.date(now, z));
            case YESTERDAY -> new Range(start(today.minusDays(1), z), start(today, z), "ВЧЕРА — " + Text.date(start(today.minusDays(1), z), z));
            case WEEK -> new Range(start(today.minusDays(6), z), now, "ПОСЛЕДНИЕ 7 ДНЕЙ");
            case MONTH -> new Range(start(today.minusDays(29), z), now, "ПОСЛЕДНИЕ 30 ДНЕЙ");
            case ALL -> new Range(0, now, "ЗА ВСЁ ВРЕМЯ");
        };
    }

    public static long start(LocalDate d, ZoneId z) {
        return d.atStartOfDay(z).toInstant().toEpochMilli();
    }

    /** Статистика за диапазон: по каждому сотруднику, включая тех, кто не работал (время 0). */
    public CompletableFuture<List<Row>> compute(Range r) {
        long now = System.currentTimeMillis();
        Map<String, Long> live = new HashMap<>();
        for (var s : plugin.staff().sessions()) live.put(s.uuid.toString(), s.start);
        java.util.Collection<RoleService.Staff> roster = plugin.roles().roster();
        return db.async(c -> {
            Map<String, Row> rows = new LinkedHashMap<>();
            for (Database.Row s : Database.query(c, "SELECT * FROM staff_sessions WHERE start_ms < ? AND COALESCE(end_ms, last_seen) > ? ",
                    r.to(), r.from())) {
                String u = s.str("uuid");
                long end = s.lng("closed") == 1 ? s.lng("end_ms") : (live.containsKey(u) ? now : s.lng("last_seen"));
                long clipped = Math.max(0, Math.min(end, r.to()) - Math.max(s.lng("start_ms"), r.from()));
                Row row = rows.computeIfAbsent(u, k -> new Row(u, s.str("name"), Role.parse(s.str("role"))));
                row.name = s.str("name");
                row.timeMs += clipped;
                if (s.lng("start_ms") >= r.from()) {
                    row.sessions++;
                    String reason = s.str("end_reason");
                    if (s.lng("closed") == 1 && reason != null && !"MANUAL".equals(reason)) row.incomplete++;
                }
                row.first = row.first == 0 ? s.lng("start_ms") : Math.min(row.first, s.lng("start_ms"));
                row.last = Math.max(row.last, end);
            }
            for (Database.Row a : Database.query(c, "SELECT uuid, name, kind, allowed, COUNT(*) n FROM staff_actions WHERE time >= ? AND time < ? AND uuid IS NOT NULL "
                    + "GROUP BY uuid, kind, allowed", r.from(), r.to())) {
                String u = a.str("uuid");
                Row row = rows.computeIfAbsent(u, k -> new Row(u, a.str("name"), null));
                int n = a.integer("n");
                String kind = a.str("kind");
                if (a.lng("allowed") == 0) {
                    row.denied += n;
                    continue;
                }
                if ("WORK_ON".equals(kind) || "WORK_OFF".equals(kind)) continue;
                row.actions += n;
                if ("PUNISH".equals(kind)) row.punishments += n;
                if ("REPORT".equals(kind)) row.reports += n;
            }
            return rows;
        }).thenApply(rows -> {
            for (RoleService.Staff st : roster) {
                Row row = rows.computeIfAbsent(st.uuid().toString(), k -> new Row(k, st.name(), st.role()));
                row.role = st.role();
                if (row.name == null) row.name = st.name();
            }
            for (Row row : rows.values()) {
                row.online = live.containsKey(row.uuid);
                if (row.role == null) {
                    try {
                        row.role = plugin.roles().role(UUID.fromString(row.uuid));
                    } catch (Exception ignored) {
                    }
                }
            }
            List<Row> list = new ArrayList<>(rows.values());
            list.sort(Comparator.comparingInt((Row x) -> x.role == null ? 999 : -x.role.weight).thenComparingLong(x -> -x.timeMs));
            return list;
        });
    }

    /** Текст отчёта как в ТЗ: «Moderator: / Finch39 — 2 часа 35 минут.» */
    public static List<String> format(Range r, List<Row> rows, boolean includeZero) {
        List<String> out = new ArrayList<>();
        out.add("&6&l" + r.title());
        Role current = null;
        boolean any = false;
        for (Row row : rows) {
            if (!includeZero && row.timeMs <= 0) continue;
            if (row.role != current) {
                current = row.role;
                out.add("");
                out.add((current == null ? "&7Бывший персонал" : current.color + current.title) + "&7:");
            }
            any = true;
            out.add("&f" + row.name + " &7— " + (row.timeMs > 0 ? "&e" + Text.duration(row.timeMs) : "&8не заходил в рабочий режим")
                    + (row.punishments > 0 ? " &8| &cнаказаний " + row.punishments : "")
                    + (row.reports > 0 ? " &8| &aжалоб " + row.reports : "")
                    + (row.incomplete > 0 ? " &8| &6незаверш. " + row.incomplete : "")
                    + (row.online ? " &a● работает" : ""));
        }
        if (!any) out.add("&7Никто не работал.");
        return out;
    }

    public CompletableFuture<List<SessionRow>> sessions(String uuid, long from, int limit, boolean onlyStarts) {
        return db.async(c -> {
            List<SessionRow> out = new ArrayList<>();
            String sql = "SELECT * FROM staff_sessions " + (uuid != null ? "WHERE uuid=? AND start_ms>=? " : "WHERE start_ms>=? ")
                    + (onlyStarts ? "ORDER BY start_ms DESC" : "ORDER BY COALESCE(end_ms, last_seen) DESC") + " LIMIT ?";
            List<Database.Row> rs = uuid != null ? Database.query(c, sql, uuid, from, limit) : Database.query(c, sql, from, limit);
            for (Database.Row s : rs) {
                out.add(new SessionRow(s.lng("id"), s.str("uuid"), s.str("name"), s.str("role"), s.lng("start_ms"),
                        s.lng("closed") == 1 ? s.lng("end_ms") : 0, s.lng("duration_ms"), s.str("end_reason"),
                        s.integer("punishments"), s.integer("actions"), s.integer("reports"), s.lng("closed") == 0));
            }
            return out;
        });
    }

    /** Минуты работы по дням для графика: последние days дней, по сотруднику или всем. */
    public CompletableFuture<long[]> daily(String uuid, int days) {
        ZoneId z = plugin.settings().zone;
        LocalDate today = LocalDate.now(z);
        long[] bounds = new long[days + 1];
        for (int i = 0; i <= days; i++) bounds[i] = start(today.minusDays(days - 1 - i), z);
        long now = System.currentTimeMillis();
        Map<String, Long> live = new HashMap<>();
        for (var s : plugin.staff().sessions()) live.put(s.uuid.toString(), s.start);
        return db.async(c -> {
            long[] out = new long[days];
            String sql = "SELECT * FROM staff_sessions WHERE COALESCE(end_ms, last_seen) > ?" + (uuid != null ? " AND uuid=?" : "");
            List<Database.Row> rs = uuid != null ? Database.query(c, sql, bounds[0], uuid) : Database.query(c, sql, bounds[0]);
            for (Database.Row s : rs) {
                long st = s.lng("start_ms");
                long end = s.lng("closed") == 1 ? s.lng("end_ms") : (live.containsKey(s.str("uuid")) ? now : s.lng("last_seen"));
                for (int i = 0; i < days; i++) out[i] += Math.max(0, Math.min(end, bounds[i + 1]) - Math.max(st, bounds[i]));
            }
            return out;
        });
    }

    public record AlertRow(long time, String name, String type, String details) {}

    public CompletableFuture<List<AlertRow>> alerts(int limit) {
        return db.async(c -> {
            List<AlertRow> out = new ArrayList<>();
            for (Database.Row r : Database.query(c, "SELECT * FROM staff_alerts ORDER BY time DESC LIMIT ?", limit)) {
                out.add(new AlertRow(r.lng("time"), r.str("name"), r.str("type"), r.str("details")));
            }
            return out;
        });
    }

    public record ActionRow(long time, String name, String role, String kind, String command, String target, boolean allowed, String details) {}

    public CompletableFuture<List<ActionRow>> actions(String uuid, boolean deniedOnly, int limit) {
        return db.async(c -> {
            List<ActionRow> out = new ArrayList<>();
            StringBuilder sql = new StringBuilder("SELECT * FROM staff_actions WHERE 1=1");
            List<Object> p = new ArrayList<>();
            if (uuid != null) {
                sql.append(" AND uuid=?");
                p.add(uuid);
            }
            if (deniedOnly) sql.append(" AND allowed=0");
            sql.append(" ORDER BY time DESC LIMIT ?");
            p.add(limit);
            for (Database.Row r : Database.query(c, sql.toString(), p.toArray())) {
                out.add(new ActionRow(r.lng("time"), r.str("name"), r.str("role"), r.str("kind"), r.str("command"), r.str("target"),
                        r.lng("allowed") == 1, r.str("details")));
            }
            return out;
        });
    }
}

package net.kryvanta.kcore.stats;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.db.Database;
import net.kryvanta.kcore.role.Role;
import net.kryvanta.kcore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Автоматический дневной отчёт. Раз в минуту проверяется, закончились ли сутки (по часовому поясу из config);
 * за каждый прошедший день без отчёта (сервер мог быть выключен в полночь) отчёт создаётся и сохраняется в daily_reports.
 */
public final class DailyReports {
    public record Report(String day, long created, String text) {}

    private final KryvantaCore plugin;
    private final Database db;
    private volatile boolean busy;

    public DailyReports(KryvantaCore plugin, Database db) {
        this.plugin = plugin;
        this.db = db;
    }

    public void tick() {
        if (busy || !plugin.settings().bool("daily-report.enabled", true)) return;
        ZoneId z = plugin.settings().zone;
        LocalDate yesterday = LocalDate.now(z).minusDays(1);
        busy = true;
        db.async(c -> {
            List<LocalDate> missing = new ArrayList<>();
            Database.Row first = Database.one(c, "SELECT MIN(start_ms) m FROM staff_sessions");
            if (first == null || first.isNull("m")) return missing;
            LocalDate from = java.time.Instant.ofEpochMilli(first.lng("m")).atZone(z).toLocalDate();
            if (from.isBefore(yesterday.minusDays(30))) from = yesterday.minusDays(30);
            for (LocalDate d = from; !d.isAfter(yesterday); d = d.plusDays(1)) {
                if (Database.one(c, "SELECT day FROM daily_reports WHERE day=?", d.toString()) == null) missing.add(d);
            }
            return missing;
        }).thenAccept(missing -> {
            CompletableFuture<?> chain = CompletableFuture.completedFuture(null);
            for (LocalDate d : missing) chain = chain.thenCompose(v -> make(d));
            chain.whenComplete((v, e) -> busy = false);
        }).exceptionally(e -> {
            busy = false;
            return null;
        });
    }

    private CompletableFuture<Void> make(LocalDate day) {
        ZoneId z = plugin.settings().zone;
        StaffStats.Range r = new StaffStats.Range(StaffStats.start(day, z), StaffStats.start(day.plusDays(1), z),
                "ДНЕВНОЙ ОТЧЁТ — " + Text.date(StaffStats.start(day, z), z));
        return plugin.stats().compute(r).thenCompose(rows -> {
            List<String> lines = StaffStats.format(r, rows, true);
            long total = 0;
            int punish = 0, reports = 0;
            for (StaffStats.Row x : rows) {
                total += x.timeMs;
                punish += x.punishments;
                reports += x.reports;
            }
            lines.add("");
            lines.add("&7Всего: &e" + Text.duration(total) + " &8| &7наказаний: &f" + punish + " &8| &7жалоб обработано: &f" + reports);
            String text = String.join("\n", lines);
            long now = System.currentTimeMillis();
            return db.async(c -> Database.update(c, "INSERT OR IGNORE INTO daily_reports(day, created, text) VALUES(?,?,?)", day.toString(), now, text))
                    .thenAccept(n -> {
                        if (n != null && n > 0) {
                            plugin.getLogger().info("Дневной отчёт за " + day + " сохранён.");
                            if (plugin.settings().bool("daily-report.notify-owners", true)) {
                                Bukkit.getScheduler().runTask(plugin, () -> {
                                    for (Player p : Bukkit.getOnlinePlayers()) {
                                        if (plugin.roles().role(p) == Role.OWNER) {
                                            p.sendMessage(Text.color("&8[&6KRYVANTA&8] &7Готов дневной отчёт персонала за &f" + Text.date(r.from(), z) + "&7: &e/stafftime"));
                                        }
                                    }
                                });
                            }
                        }
                    });
        });
    }

    public CompletableFuture<List<Report>> list(int limit) {
        return db.async(c -> {
            List<Report> out = new ArrayList<>();
            for (Database.Row r : Database.query(c, "SELECT * FROM daily_reports ORDER BY day DESC LIMIT ?", limit)) {
                out.add(new Report(r.str("day"), r.lng("created"), r.str("text")));
            }
            return out;
        });
    }
}

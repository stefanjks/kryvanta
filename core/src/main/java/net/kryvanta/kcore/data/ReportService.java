package net.kryvanta.kcore.data;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.db.Database;
import net.kryvanta.kcore.role.Role;
import net.kryvanta.kcore.staff.Journal;
import net.kryvanta.kcore.staff.StaffSession;
import net.kryvanta.kcore.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Жалобы игроков (/report) — таблица reports KryvantaCore 1.2.0 с лимитами из config.
 * Статусы: OPEN, IN_PROGRESS, RESOLVED, REJECTED (старые записи с другими статусами показываются как есть).
 */
public final class ReportService {
    public record Report(long id, long created, String reporterUuid, String reporter, String targetUuid, String target, String category,
                         String description, String status, String handler, long handledAt, String resolution) {
        public boolean open() {
            String s = status == null ? "" : status.toLowerCase();
            return s.equals("open") || s.equals("new") || s.equals("pending") || s.equals("in_progress");
        }

        public String statusRu() {
            return switch (status == null ? "" : status.toUpperCase()) {
                case "OPEN", "NEW", "PENDING" -> "&eНовая";
                case "IN_PROGRESS" -> "&6В работе";
                case "RESOLVED", "ACCEPTED", "DONE", "CLOSED" -> "&aРешена";
                case "REJECTED", "DENIED" -> "&cОтклонена";
                default -> "&7" + status;
            };
        }
    }

    private static final String OPEN_SQL = "LOWER(status) IN ('open','new','pending','in_progress')";

    private final KryvantaCore plugin;
    private final Database db;
    private final Map<UUID, Long> lastReport = new ConcurrentHashMap<>();

    public ReportService(KryvantaCore plugin, Database db) {
        this.plugin = plugin;
        this.db = db;
    }

    private static Report map(Database.Row r) {
        return new Report(r.lng("id"), r.lng("created"), r.str("reporter_uuid"), r.str("reporter_name"), r.str("target_uuid"), r.str("target_name"),
                r.str("category", "—"), r.str("description"), r.str("status", "OPEN"), r.str("handler_name"), r.lng("handled_at"), r.str("resolution"));
    }

    /** Создать жалобу с проверкой лимитов. Сообщения игроку отправляются здесь. */
    public void create(Player reporter, String targetName, UUID targetUuid, String category, String description) {
        long now = System.currentTimeMillis();
        int cooldown = plugin.settings().i("reports.cooldown-seconds", 60);
        Long last = lastReport.get(reporter.getUniqueId());
        if (last != null && now - last < cooldown * 1000L) {
            reporter.sendMessage(Text.color("&cСледующую жалобу можно отправить через " + ((cooldown * 1000L - (now - last)) / 1000 + 1) + " с."));
            return;
        }
        if (targetUuid != null && targetUuid.equals(reporter.getUniqueId())) {
            reporter.sendMessage(Text.color("&cНельзя пожаловаться на себя."));
            return;
        }
        int maxDesc = plugin.settings().i("reports.max-description", 200);
        String desc = description == null ? null : Text.cut(description.trim(), maxDesc);
        String ru = reporter.getUniqueId().toString();
        lastReport.put(reporter.getUniqueId(), now);
        db.async(c -> {
            long hour = Database.one(c, "SELECT COUNT(*) n FROM reports WHERE reporter_uuid=? AND created>?", ru, now - 3_600_000L).lng("n");
            long day = Database.one(c, "SELECT COUNT(*) n FROM reports WHERE reporter_uuid=? AND created>?", ru, now - 86_400_000L).lng("n");
            long dup = Database.one(c, "SELECT COUNT(*) n FROM reports WHERE reporter_uuid=? AND LOWER(target_name)=LOWER(?) AND category=? AND created>?",
                    ru, targetName, category, now - plugin.settings().i("reports.duplicate-window-minutes", 30) * 60_000L).lng("n");
            int maxRej = plugin.settings().i("reports.max-rejected", 5);
            long rej = maxRej <= 0 ? 0 : Database.one(c, "SELECT COUNT(*) n FROM reports WHERE reporter_uuid=? AND UPPER(status)='REJECTED' AND created>?",
                    ru, now - plugin.settings().i("reports.rejected-window-days", 7) * 86_400_000L).lng("n");
            if (hour >= plugin.settings().i("reports.max-per-hour", 5)) return "&cЛимит жалоб в час исчерпан.";
            if (day >= plugin.settings().i("reports.max-per-day", 15)) return "&cЛимит жалоб за сутки исчерпан.";
            if (dup > 0) return "&cВы уже отправили такую жалобу на этого игрока. Её рассмотрят.";
            if (maxRej > 0 && rej >= maxRej) return "&cСлишком много ваших жалоб отклонено. Попробуйте позже.";
            long id = Database.insert(c, "INSERT INTO reports(created, reporter_uuid, reporter_name, target_uuid, target_name, category, description, status) VALUES(?,?,?,?,?,?,?,?)",
                    now, ru, reporter.getName(), targetUuid == null ? "" : targetUuid.toString(), targetName, category, desc, "OPEN");
            return "#" + id;
        }).thenAccept(res -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (!res.startsWith("#")) {
                lastReport.remove(reporter.getUniqueId());
                reporter.sendMessage(Text.color(res));
                return;
            }
            reporter.sendMessage(Text.color("&8[&6KRYVANTA&8] &aЖалоба " + res + " на &f" + targetName + " &aотправлена. Спасибо! Администрация рассмотрит её."));
            announce(Long.parseLong(res.substring(1)), reporter.getName(), targetName, category, desc);
        }));
    }

    private void announce(long id, String reporter, String target, String category, String desc) {
        Component msg = Text.c("&8[&5Staff&8] &e✉ Жалоба #" + id + ": &f" + reporter + " &7→ &c" + target + " &8| &7" + category
                + (desc == null || desc.isBlank() ? "" : " &8| &f" + Text.cut(desc, 60)) + " &a[Открыть]")
                .clickEvent(ClickEvent.runCommand("/reports " + id))
                .hoverEvent(HoverEvent.showText(Text.c("&7Открыть жалобу в меню")));
        for (Player p : Bukkit.getOnlinePlayers()) {
            Role r = plugin.roles().role(p);
            if (r != null && r.covers(Role.MODERATOR) && p.hasPermission("kryvanta.reports")) p.sendMessage(msg);
        }
    }

    public CompletableFuture<List<Report>> list(boolean onlyOpen, int limit) {
        return db.async(c -> {
            List<Report> out = new ArrayList<>();
            String sql = "SELECT * FROM reports " + (onlyOpen ? "WHERE " + OPEN_SQL + " " : "") + "ORDER BY id DESC LIMIT ?";
            for (Database.Row r : Database.query(c, sql, limit)) out.add(map(r));
            return out;
        });
    }

    public CompletableFuture<Report> get(long id) {
        return db.async(c -> {
            Database.Row r = Database.one(c, "SELECT * FROM reports WHERE id=?", id);
            return r == null ? null : map(r);
        });
    }

    public CompletableFuture<Integer> countOpenAgainst(String targetUuid) {
        return db.async(c -> Database.one(c, "SELECT COUNT(*) n FROM reports WHERE target_uuid=? AND " + OPEN_SQL, targetUuid).integer("n"));
    }

    /** Взять в работу / решить / отклонить. */
    public void setStatus(Player staff, long id, String status, String resolution) {
        long now = System.currentTimeMillis();
        db.async(c -> {
            Database.Row r = Database.one(c, "SELECT * FROM reports WHERE id=?", id);
            if (r == null) return null;
            Database.update(c, "UPDATE reports SET status=?, handler_uuid=?, handler_name=?, handled_at=?, resolution=? WHERE id=?",
                    status, staff.getUniqueId().toString(), staff.getName(), now, resolution, id);
            return map(r);
        }).thenAccept(rep -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (rep == null) {
                staff.sendMessage(Text.color("&cЖалоба не найдена."));
                return;
            }
            StaffSession s = plugin.staff().session(staff.getUniqueId());
            if (!"IN_PROGRESS".equals(status) && s != null) s.reports.incrementAndGet();
            if (s != null) s.actions.incrementAndGet();
            plugin.journal().log(staff.getUniqueId(), staff.getName(), plugin.roles().role(staff), s, Journal.Kind.REPORT,
                    "жалоба #" + id + " → " + status, rep.target(), true, resolution);
            String ru = switch (status) {
                case "IN_PROGRESS" -> "взята в работу";
                case "RESOLVED" -> "решена";
                default -> "отклонена";
            };
            staff.sendMessage(Text.color("&8[&6KRYVANTA&8] &7Жалоба #" + id + " " + ru + "."));
            Player reporter = rep.reporterUuid() == null ? null : Bukkit.getPlayer(UUID.fromString(rep.reporterUuid()));
            if (reporter != null && !"IN_PROGRESS".equals(status)) {
                reporter.sendMessage(Text.color("&8[&6KRYVANTA&8] &7Ваша жалоба #" + id + " на &f" + rep.target() + " &7" + ru + "."));
            }
        }));
    }
}

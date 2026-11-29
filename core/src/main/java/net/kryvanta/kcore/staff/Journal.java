package net.kryvanta.kcore.staff;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.db.Database;
import net.kryvanta.kcore.role.Role;
import net.kryvanta.kcore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Единый журнал действий персонала (staff_actions) и подозрительных действий (staff_alerts).
 * Пишутся: служебные команды, наказания, отказы, жалобы, смены, действия консоли и командных блоков.
 */
public final class Journal {
    public enum Kind { COMMAND, PUNISH, REPORT, DENIED, WORK_ON, WORK_OFF, ROLE, BLOCK, CONSOLE, CMDBLOCK, NOTE, FREEZE, REVOKE, SETTING }

    private final KryvantaCore plugin;
    private final Database db;
    private final Map<UUID, Deque<Long>> denied = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<Long>> punish = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastAlert = new ConcurrentHashMap<>();

    public Journal(KryvantaCore plugin, Database db) {
        this.plugin = plugin;
        this.db = db;
    }

    /** Запись действия. session — текущая смена (может быть null). */
    public void log(UUID uuid, String name, Role role, StaffSession session, Kind kind, String command, String target, boolean allowed, String details) {
        long now = System.currentTimeMillis();
        String cmd = command == null ? null : Text.cut(command, 250);
        db.run(c -> Database.insert(c, "INSERT INTO staff_actions(time, uuid, name, role, session_id, kind, command, target, allowed, details) VALUES(?,?,?,?,?,?,?,?,?,?)",
                now, uuid == null ? null : uuid.toString(), name, role == null ? null : role.name(),
                session == null ? null : session.id(), kind.name(), cmd, target, allowed ? 1 : 0, details));
        if (!allowed && uuid != null) onDenied(uuid, name);
        if (kind == Kind.PUNISH && uuid != null) onPunish(uuid, name);
    }

    public void alert(UUID uuid, String name, String type, String details) {
        long now = System.currentTimeMillis();
        if (uuid != null) {
            // одна и та же тревога по одному сотруднику — не чаще раза в минуту
            UUID key = UUID.nameUUIDFromBytes((uuid + type).getBytes());
            Long last = lastAlert.get(key);
            if (last != null && now - last < 60_000) return;
            lastAlert.put(key, now);
        }
        db.run(c -> Database.insert(c, "INSERT INTO staff_alerts(time, uuid, name, type, details) VALUES(?,?,?,?,?)",
                now, uuid == null ? null : uuid.toString(), name, type, details));
        String msg = "&8[&5KRYVANTA&8] &c⚠ &7Подозрительно: &f" + name + " &8— &e" + alertTitle(type) + (details == null ? "" : " &8(" + details + ")");
        Bukkit.getScheduler().runTask(plugin, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                Role r = plugin.roles().role(p);
                if (r != null && (r == Role.OWNER || r.covers(Role.SRADMIN)) && p.hasPermission("kryvanta.staff.alerts")) {
                    p.sendMessage(Text.color(msg));
                }
            }
            plugin.getLogger().warning(Text.strip(Text.color(msg)));
        });
    }

    public static String alertTitle(String type) {
        return switch (type) {
            case "DENIED_COMMANDS" -> "много попыток запрещённых команд";
            case "MASS_PUNISH" -> "много наказаний за короткое время";
            case "STAFF_TOGGLE" -> "слишком часто включает и выключает рабочий режим";
            case "PUNISH_STAFF" -> "наказание сотрудника";
            case "MACRO" -> "макрос / спам служебными командами";
            case "CMDBLOCK" -> "служебная команда из командного блока";
            case "IP_MISMATCH" -> "вход в рабочий режим с чужого IP";
            case "BLOCKED_TRY" -> "заблокированный сотрудник пытается работать";
            default -> type;
        };
    }

    private boolean window(Map<UUID, Deque<Long>> map, UUID uuid, int count, long windowMs) {
        Deque<Long> q = map.computeIfAbsent(uuid, k -> new ArrayDeque<>());
        long now = System.currentTimeMillis();
        synchronized (q) {
            q.addLast(now);
            while (!q.isEmpty() && now - q.peekFirst() > windowMs) q.pollFirst();
            if (q.size() >= count) {
                q.clear();
                return true;
            }
        }
        return false;
    }

    private void onDenied(UUID uuid, String name) {
        int count = plugin.settings().i("security.denied-alert.count", 3);
        long win = plugin.settings().i("security.denied-alert.window-minutes", 10) * 60_000L;
        if (window(denied, uuid, count, win)) alert(uuid, name, "DENIED_COMMANDS", count + " за " + win / 60_000 + " мин");
    }

    private void onPunish(UUID uuid, String name) {
        int count = plugin.settings().i("security.mass-punish-alert.count", 10);
        long win = plugin.settings().i("security.mass-punish-alert.window-minutes", 10) * 60_000L;
        if (window(punish, uuid, count, win)) alert(uuid, name, "MASS_PUNISH", count + " за " + win / 60_000 + " мин");
    }

    /** Наказание в таблице punishments (общей с KryvantaCore 1.2.0). */
    public void punishment(String type, UUID targetUuid, String targetName, String reason, long durationMs, String actor, UUID actorUuid, String source) {
        long now = System.currentTimeMillis();
        db.run(c -> Database.insert(c, "INSERT INTO punishments(time, uuid, name, type, reason, duration_ms, actor, ip, active, actor_uuid, source) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                now, targetUuid == null ? "" : targetUuid.toString(), targetName, type.toUpperCase(), reason,
                durationMs > 0 ? durationMs : null, actor, null, 1, actorUuid == null ? null : actorUuid.toString(), source));
    }
}

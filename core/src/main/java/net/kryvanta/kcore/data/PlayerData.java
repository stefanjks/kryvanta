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
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Предупреждения, история наказаний, заметки, история входов, флаги Grim — всё для профиля игрока. */
public final class PlayerData implements Listener {
    public record Punishment(long id, long time, String uuid, String name, String type, String reason, long durationMs, String actor,
                             boolean active, String revokedBy) {
        public boolean expired() {
            return durationMs > 0 && System.currentTimeMillis() > time + durationMs;
        }
    }

    public record Note(long id, long time, String author, String text) {}
    public record Login(long joined, long quit, String ip) {}
    public record Flag(long time, String check, double vl, String verbose) {}

    private final KryvantaCore plugin;
    private final Database db;
    private final Map<UUID, Long> openLogin = new ConcurrentHashMap<>();

    public PlayerData(KryvantaCore plugin, Database db) {
        this.plugin = plugin;
        this.db = db;
    }

    private static Punishment pun(Database.Row r) {
        return new Punishment(r.lng("id"), r.lng("time"), r.str("uuid"), r.str("name"), r.str("type", "?"), r.str("reason"), r.lng("duration_ms"),
                r.str("actor", "?"), r.lng("active") == 1 && r.isNull("revoked_at"), r.str("revoked_by"));
    }

    // ---------------------------------------------------------------- предупреждения

    public void warn(Player staff, UUID target, String targetName, String reason) {
        long expire = plugin.settings().i("warns.expire-days", 30) * 86_400_000L;
        plugin.journal().punishment("WARN", target, targetName, reason, expire, staff.getName(), staff.getUniqueId(), "kcore:warn");
        StaffSession s = plugin.staff().session(staff.getUniqueId());
        if (s != null) {
            s.punishments.incrementAndGet();
            s.actions.incrementAndGet();
        }
        plugin.journal().log(staff.getUniqueId(), staff.getName(), plugin.roles().role(staff), s, Journal.Kind.PUNISH, "/warn " + targetName + " " + reason, targetName, true, null);
        Player tp = Bukkit.getPlayer(target);
        if (tp != null) {
            tp.sendMessage(Text.color("&8[&6KRYVANTA&8] &c⚠ Вам выдано предупреждение: &f" + reason));
            tp.sendMessage(Text.color("&7Предупреждения сгорают через " + plugin.settings().i("warns.expire-days", 30) + " дней."));
        }
        activeWarns(target.toString()).thenAccept(n -> Bukkit.getScheduler().runTask(plugin, () -> {
            staff.sendMessage(Text.color("&8[&6KRYVANTA&8] &7Предупреждение выдано &f" + targetName + "&7. Активных: &e" + n));
            int at = plugin.settings().i("warns.notify-at", 3);
            if (at > 0 && n >= at) plugin.notifyStaff("&8[&5Staff&8] &c⚠ У &f" + targetName + " &c" + n + " активных предупреждений — нужен разбор.", null);
        }));
    }

    public CompletableFuture<Integer> activeWarns(String uuid) {
        long now = System.currentTimeMillis();
        return db.async(c -> Database.one(c, "SELECT COUNT(*) n FROM punishments WHERE uuid=? AND UPPER(type)='WARN' AND active=1 AND revoked_at IS NULL "
                + "AND (duration_ms IS NULL OR time + duration_ms > ?)", uuid, now).integer("n"));
    }

    public CompletableFuture<List<Punishment>> history(String uuid, int limit) {
        return db.async(c -> {
            List<Punishment> out = new ArrayList<>();
            for (Database.Row r : Database.query(c, "SELECT * FROM punishments WHERE uuid=? ORDER BY time DESC LIMIT ?", uuid, limit)) out.add(pun(r));
            return out;
        });
    }

    public CompletableFuture<List<Punishment>> recent(int limit) {
        return db.async(c -> {
            List<Punishment> out = new ArrayList<>();
            for (Database.Row r : Database.query(c, "SELECT * FROM punishments ORDER BY time DESC LIMIT ?", limit)) out.add(pun(r));
            return out;
        });
    }

    /**
     * Отменить ошибочное наказание: запись помечается отменённой, а бан/мут/тюрьма снимаются
     * командой Essentials от имени сотрудника (её тоже проверит Command Permission Manager).
     */
    public void revoke(Player staff, Punishment p) {
        long now = System.currentTimeMillis();
        db.run(c -> Database.update(c, "UPDATE punishments SET active=0, revoked_by=?, revoked_at=? WHERE id=?", staff.getName(), now, p.id()));
        String type = p.type().toUpperCase();
        String cmd = switch (type) {
            case "BAN", "TEMPBAN" -> "unban " + p.name();
            case "IPBAN" -> "unbanip " + p.name();
            case "MUTE", "TEMPMUTE" -> plugin.essentials().isMuted(uuidOf(p)) ? "unmute " + p.name() : null;
            case "JAIL" -> plugin.essentials().isJailed(uuidOf(p)) ? "unjail " + p.name() : null;
            case "FREEZE" -> {
                plugin.freeze().unfreeze(uuidOf(p), staff.getName());
                yield null;
            }
            default -> null;
        };
        StaffSession s = plugin.staff().session(staff.getUniqueId());
        plugin.journal().log(staff.getUniqueId(), staff.getName(), plugin.roles().role(staff), s, Journal.Kind.REVOKE,
                "отмена #" + p.id() + " " + type, p.name(), true, p.reason());
        if (s != null) s.actions.incrementAndGet();
        if (cmd != null) staff.performCommand(cmd);
        staff.sendMessage(Text.color("&8[&6KRYVANTA&8] &aНаказание #" + p.id() + " (" + type + ") для &f" + p.name() + " &aотменено."));
    }

    private static UUID uuidOf(Punishment p) {
        try {
            return UUID.fromString(p.uuid());
        } catch (Exception e) {
            return new UUID(0, 0);
        }
    }

    // ---------------------------------------------------------------- заметки

    public void addNote(Player author, UUID target, String targetName, String text) {
        long now = System.currentTimeMillis();
        db.run(c -> Database.insert(c, "INSERT INTO staff_notes(time, target_uuid, target_name, author, text) VALUES(?,?,?,?,?)",
                now, target.toString(), targetName, author.getName(), Text.cut(text, 500)));
        StaffSession s = plugin.staff().session(author.getUniqueId());
        plugin.journal().log(author.getUniqueId(), author.getName(), plugin.roles().role(author), s, Journal.Kind.NOTE, "заметка", targetName, true, Text.cut(text, 120));
        author.sendMessage(Text.color("&8[&6KRYVANTA&8] &7Заметка о &f" + targetName + " &7сохранена."));
    }

    public CompletableFuture<List<Note>> notes(String uuid, int limit) {
        return db.async(c -> {
            List<Note> out = new ArrayList<>();
            for (Database.Row r : Database.query(c, "SELECT * FROM staff_notes WHERE target_uuid=? ORDER BY time DESC LIMIT ?", uuid, limit)) {
                out.add(new Note(r.lng("id"), r.lng("time"), r.str("author"), r.str("text")));
            }
            return out;
        });
    }

    // ---------------------------------------------------------------- входы

    public CompletableFuture<List<Login>> logins(String uuid, int limit) {
        return db.async(c -> {
            List<Login> out = new ArrayList<>();
            for (Database.Row r : Database.query(c, "SELECT * FROM login_history WHERE uuid=? ORDER BY joined DESC LIMIT ?", uuid, limit)) {
                out.add(new Login(r.lng("joined"), r.lng("quit"), r.str("ip")));
            }
            return out;
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        String ip = p.getAddress() == null ? null : p.getAddress().getAddress().getHostAddress();
        long now = System.currentTimeMillis();
        db.run(c -> openLogin.put(p.getUniqueId(), Database.insert(c, "INSERT INTO login_history(uuid, name, ip, joined) VALUES(?,?,?,?)",
                p.getUniqueId().toString(), p.getName(), ip, now)));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        UUID u = e.getPlayer().getUniqueId();
        long now = System.currentTimeMillis();
        db.run(c -> {
            Long id = openLogin.remove(u);
            if (id != null) Database.update(c, "UPDATE login_history SET quit=? WHERE id=?", now, id);
        });
    }

    /** При остановке — закрыть открытые входы. */
    public void shutdown() {
        long now = System.currentTimeMillis();
        db.sync(c -> {
            for (Long id : openLogin.values()) Database.update(c, "UPDATE login_history SET quit=? WHERE id=?", now, id);
            Database.update(c, "UPDATE login_history SET quit=joined WHERE quit IS NULL AND joined < ?", now - 86_400_000L * 2);
            return null;
        });
    }

    // ---------------------------------------------------------------- Grim

    private final Map<UUID, java.util.Deque<Long>> flagWindow = new ConcurrentHashMap<>();

    /** Флаг Grim из punishments.yml («kryvanta acflag игрок проверка vl подробности»). */
    public void grimFlag(String name, String check, double vl, String verbose) {
        Player p = Bukkit.getPlayerExact(name);
        UUID u = p != null ? p.getUniqueId() : net.kryvanta.kcore.guard.CommandGuard.resolve(name);
        long now = System.currentTimeMillis();
        db.run(c -> Database.insert(c, "INSERT INTO grim_flags(time, uuid, name, check_name, vl, verbose) VALUES(?,?,?,?,?,?)",
                now, u == null ? null : u.toString(), name, check, vl, Text.cut(verbose, 300)));
        if (u == null) return;
        int threshold = plugin.settings().i("grim.notify-threshold", 5);
        long win = plugin.settings().i("grim.window-minutes", 10) * 60_000L;
        java.util.Deque<Long> q = flagWindow.computeIfAbsent(u, k -> new java.util.ArrayDeque<>());
        boolean notify;
        synchronized (q) {
            q.addLast(now);
            while (!q.isEmpty() && now - q.peekFirst() > win) q.pollFirst();
            notify = q.size() == threshold;
        }
        if (notify) {
            String msg = "&8[&5Staff&8] &4⚑ Grim: &f" + name + " &7— " + threshold + " флагов за " + win / 60_000 + " мин (последний: &e" + check + " &7VL " + (int) vl + ")";
            Bukkit.getScheduler().runTask(plugin, () -> {
                for (Player s : Bukkit.getOnlinePlayers()) {
                    Role r = plugin.roles().role(s);
                    if (r != null && plugin.staff().isWorking(s) && (s.hasPermission("kryvanta.anticheat.alerts") || r == Role.OWNER)) s.sendMessage(Text.color(msg));
                }
            });
        }
    }

    public CompletableFuture<List<Flag>> flags(String uuid, int limit) {
        return db.async(c -> {
            List<Flag> out = new ArrayList<>();
            for (Database.Row r : Database.query(c, "SELECT * FROM grim_flags WHERE uuid=? ORDER BY time DESC LIMIT ?", uuid, limit)) {
                out.add(new Flag(r.lng("time"), r.str("check_name"), r.dbl("vl"), r.str("verbose")));
            }
            return out;
        });
    }

    public CompletableFuture<Integer> flagsSince(String uuid, long since) {
        return db.async(c -> Database.one(c, "SELECT COUNT(*) n FROM grim_flags WHERE uuid=? AND time>?", uuid, since).integer("n"));
    }

    /** Перенос истории StaffSystem (data.yml → punishments), один раз. */
    public int importStaffSystem(java.io.File dataYml) {
        if (!dataYml.exists()) return 0;
        Integer done = db.sync(c -> {
            Database.Row m = Database.one(c, "SELECT value FROM kcore_meta WHERE key='import.staffsystem'");
            if (m != null) return -1;
            org.bukkit.configuration.file.YamlConfiguration y = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(dataYml);
            int n = 0;
            for (Map<?, ?> e : y.getMapList("punishment-history")) {
                Object ts = e.get("timestamp");
                long time = ts instanceof Number num ? num.longValue() : 0;
                String target = String.valueOf(e.get("target"));
                Object tu = e.get("target-uuid");
                String action = String.valueOf(e.get("action"));
                long dur = Text.parseDuration(String.valueOf(e.get("duration")));
                Database.insert(c, "INSERT INTO punishments(time, uuid, name, type, reason, duration_ms, actor, ip, active, actor_uuid, source) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                        time, tu == null ? "" : tu.toString(), target, action.toUpperCase(), e.get("reason") == null ? null : e.get("reason").toString(),
                        dur > 0 ? dur : null, String.valueOf(e.get("staff")), null, 0,
                        e.get("staff-uuid") == null ? null : e.get("staff-uuid").toString(), "staffsystem");
                n++;
            }
            Database.update(c, "INSERT OR REPLACE INTO kcore_meta(key, value) VALUES('import.staffsystem', ?)", String.valueOf(n));
            return n;
        });
        return done == null ? 0 : done;
    }
}

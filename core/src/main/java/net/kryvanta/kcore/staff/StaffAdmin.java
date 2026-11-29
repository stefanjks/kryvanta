package net.kryvanta.kcore.staff;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kryvanta.kcore.db.Database;

/** Блокировки сотрудников, привязка IP и доступ к /stafftime. Держится в памяти, пишется в базу. */
public final class StaffAdmin {
    public record Block(UUID uuid, String name, String by, String reason, long since) {}

    private final Database db;
    private final Map<UUID, Block> blocks = new ConcurrentHashMap<>();
    private final Map<UUID, Set<String>> ips = new ConcurrentHashMap<>();
    private final Map<UUID, String> timeAccess = new ConcurrentHashMap<>();

    public StaffAdmin(Database db) {
        this.db = db;
    }

    public void load() {
        db.sync(c -> {
            for (Database.Row r : Database.query(c, "SELECT * FROM staff_blocks")) {
                UUID u = UUID.fromString(r.str("uuid"));
                blocks.put(u, new Block(u, r.str("name"), r.str("blocked_by"), r.str("reason"), r.lng("since")));
            }
            for (Database.Row r : Database.query(c, "SELECT uuid, ip FROM staff_ip")) {
                ips.computeIfAbsent(UUID.fromString(r.str("uuid")), k -> ConcurrentHashMap.newKeySet()).add(r.str("ip"));
            }
            for (Database.Row r : Database.query(c, "SELECT uuid, name FROM stafftime_access")) {
                timeAccess.put(UUID.fromString(r.str("uuid")), r.str("name"));
            }
            return null;
        });
    }

    public Block block(UUID uuid) {
        return blocks.get(uuid);
    }

    public boolean isBlocked(UUID uuid) {
        return blocks.containsKey(uuid);
    }

    public void setBlocked(UUID uuid, String name, String by, String reason) {
        long now = System.currentTimeMillis();
        blocks.put(uuid, new Block(uuid, name, by, reason, now));
        db.run(c -> Database.update(c, "INSERT OR REPLACE INTO staff_blocks(uuid, name, blocked_by, reason, since) VALUES(?,?,?,?,?)",
                uuid.toString(), name, by, reason, now));
    }

    public void unblock(UUID uuid) {
        blocks.remove(uuid);
        db.run(c -> Database.update(c, "DELETE FROM staff_blocks WHERE uuid=?", uuid.toString()));
    }

    public Map<UUID, Block> blocks() {
        return blocks;
    }

    // ---------------------------------------------------------------- IP

    public Set<String> ips(UUID uuid) {
        Set<String> s = ips.get(uuid);
        return s == null ? Set.of() : new HashSet<>(s);
    }

    /** Нет привязки — можно с любого IP. */
    public boolean ipAllowed(UUID uuid, String ip) {
        Set<String> s = ips.get(uuid);
        return s == null || s.isEmpty() || (ip != null && s.contains(ip));
    }

    public void bindIp(UUID uuid, String name, String ip, String by) {
        ips.computeIfAbsent(uuid, k -> ConcurrentHashMap.newKeySet()).add(ip);
        db.run(c -> Database.update(c, "INSERT OR REPLACE INTO staff_ip(uuid, name, ip, added_by, since) VALUES(?,?,?,?,?)",
                uuid.toString(), name, ip, by, System.currentTimeMillis()));
    }

    public void unbindIps(UUID uuid) {
        ips.remove(uuid);
        db.run(c -> Database.update(c, "DELETE FROM staff_ip WHERE uuid=?", uuid.toString()));
    }

    // ---------------------------------------------------------------- /stafftime

    public boolean hasTimeAccess(UUID uuid) {
        return timeAccess.containsKey(uuid);
    }

    public Map<UUID, String> timeAccess() {
        return timeAccess;
    }

    public void grantTime(UUID uuid, String name, String by) {
        timeAccess.put(uuid, name);
        db.run(c -> Database.update(c, "INSERT OR REPLACE INTO stafftime_access(uuid, name, granted_by, since) VALUES(?,?,?,?)",
                uuid.toString(), name, by, System.currentTimeMillis()));
    }

    public void revokeTime(UUID uuid) {
        timeAccess.remove(uuid);
        db.run(c -> Database.update(c, "DELETE FROM stafftime_access WHERE uuid=?", uuid.toString()));
    }
}

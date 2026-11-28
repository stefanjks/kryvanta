package net.kryvanta.survival.core;

import net.kryvanta.survival.KSPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Куда вернуть игрока после события/подземелья. Хранится в БД — переживает перезапуск
 * и выход игрока посреди события.
 */
public final class ReturnStore {
    private final KSPlugin plugin;
    private final Map<UUID, Location> map = new HashMap<>();
    private final Set<UUID> pluginTp = new HashSet<>();

    public ReturnStore(KSPlugin plugin) { this.plugin = plugin; }

    public void load() {
        plugin.db().sync(c -> {
            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT uuid,world,x,y,z,yaw,pitch FROM return_locs")) {
                while (rs.next()) {
                    World w = Bukkit.getWorld(rs.getString(2));
                    if (w == null) w = Bukkit.getWorlds().get(0);
                    map.put(UUID.fromString(rs.getString(1)), new Location(w, rs.getDouble(3), rs.getDouble(4), rs.getDouble(5), rs.getFloat(6), rs.getFloat(7)));
                }
            }
            return null;
        }, 15);
    }

    public boolean has(UUID id) { return map.containsKey(id); }

    public void remember(Player p, String reason) {
        if (map.containsKey(p.getUniqueId())) return;
        Location l = p.getLocation().clone();
        map.put(p.getUniqueId(), l);
        final String id = p.getUniqueId().toString(), world = l.getWorld().getName();
        plugin.db().run(c -> Db.update(c, "INSERT INTO return_locs(uuid,world,x,y,z,yaw,pitch,reason) VALUES(?,?,?,?,?,?,?,?) " +
                        "ON CONFLICT(uuid) DO UPDATE SET world=excluded.world,x=excluded.x,y=excluded.y,z=excluded.z,yaw=excluded.yaw,pitch=excluded.pitch,reason=excluded.reason",
                id, world, l.getX(), l.getY(), l.getZ(), (double) l.getYaw(), (double) l.getPitch(), reason));
    }

    public Location peek(UUID id) { return map.get(id); }

    public void forget(UUID id) {
        if (map.remove(id) == null) return;
        final String uid = id.toString();
        plugin.db().run(c -> Db.update(c, "DELETE FROM return_locs WHERE uuid=?", uid));
    }

    /** Вернуть игрока туда, откуда он пришёл (или на спавн основного мира). */
    public void sendBack(Player p) {
        Location l = map.remove(p.getUniqueId());
        final String id = p.getUniqueId().toString();
        plugin.db().run(c -> Db.update(c, "DELETE FROM return_locs WHERE uuid=?", id));
        if (l == null || l.getWorld() == null) l = fallback();
        teleport(p, l);
    }

    /** Синхронный возврат (при выключении сервера). */
    public void sendBackNow(Player p) {
        Location l = map.remove(p.getUniqueId());
        final String id = p.getUniqueId().toString();
        plugin.db().run(c -> Db.update(c, "DELETE FROM return_locs WHERE uuid=?", id));
        if (l == null || l.getWorld() == null) l = fallback();
        pluginTp.add(p.getUniqueId());
        try { p.teleport(l); } finally { pluginTp.remove(p.getUniqueId()); }
    }

    public Location fallback() {
        World w = Bukkit.getWorld(plugin.getConfig().getString("worlds.main", "world"));
        if (w == null) w = Bukkit.getWorlds().get(0);
        return w.getSpawnLocation().add(0.5, 0, 0.5);
    }

    /** Телепорт плагином: разрешается даже в закрытые миры событий/подземелий. */
    public void teleport(Player p, Location l) {
        pluginTp.add(p.getUniqueId());
        p.teleportAsync(l).whenComplete((ok, err) -> KS.main(() -> pluginTp.remove(p.getUniqueId())));
    }

    public boolean isPluginTeleport(UUID id) { return pluginTp.contains(id); }
}

package net.kryvanta.kcore.role;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.hook.LpBridge;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

/**
 * Настоящая должность игрока. С LuckPerms — по группам, где игрок состоит напрямую
 * (право «kryvanta.role.*» должность не даёт, его можно выдать случайно).
 * Без LuckPerms — запасной режим: OP = Owner (если включено в config) или явное право kryvanta.role.<должность>.
 */
public final class RoleService {
    public record Staff(UUID uuid, String name, Role role) {}

    private final KryvantaCore plugin;
    private final LpBridge lp;
    private final Map<UUID, Optional<Role>> online = new ConcurrentHashMap<>();
    private final Map<UUID, Staff> roster = new ConcurrentHashMap<>();

    public RoleService(KryvantaCore plugin, LpBridge lp) {
        this.plugin = plugin;
        this.lp = lp;
    }

    public boolean luckPerms() {
        return lp != null;
    }

    public Role role(Player p) {
        Optional<Role> r = online.get(p.getUniqueId());
        if (r == null) {
            r = Optional.ofNullable(compute(p));
            online.put(p.getUniqueId(), r);
        }
        return r.orElse(null);
    }

    /** Должность по UUID: онлайн — точно, офлайн — из списка персонала. */
    public Role role(UUID uuid) {
        Player p = Bukkit.getPlayer(uuid);
        if (p != null) return role(p);
        Staff s = roster.get(uuid);
        return s == null ? null : s.role();
    }

    public Role fromGroups(Set<String> groups) {
        for (Role r : Role.PRIORITY) {
            for (String g : plugin.settings().roleGroups.get(r)) if (groups.contains(g)) return r;
        }
        return null;
    }

    private Role compute(Player p) {
        if (lp != null) return fromGroups(lp.directGroups(p.getUniqueId()));
        if (plugin.settings().bool("security.fallback-op-is-owner", true) && p.isOp()) return Role.OWNER;
        for (Role r : Role.PRIORITY) {
            String node = "kryvanta.role." + r.key;
            if (p.isPermissionSet(node) && p.hasPermission(node)) return r;
        }
        return null;
    }

    public void refresh(Player p) {
        Role before = online.containsKey(p.getUniqueId()) ? online.get(p.getUniqueId()).orElse(null) : null;
        Role now = compute(p);
        online.put(p.getUniqueId(), Optional.ofNullable(now));
        if (now != null) roster.put(p.getUniqueId(), new Staff(p.getUniqueId(), p.getName(), now));
        else roster.remove(p.getUniqueId());
        if (before != now) plugin.staff().onRoleChanged(p, before, now);
    }

    public void forget(UUID uuid) {
        online.remove(uuid);
    }

    /** Перечитать весь персонал из LuckPerms (фон). */
    public CompletableFuture<Void> reloadRoster() {
        if (lp == null) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                Role r = role(p);
                if (r != null) roster.put(p.getUniqueId(), new Staff(p.getUniqueId(), p.getName(), r));
            }
            return CompletableFuture.completedFuture(null);
        }
        Set<String> groups = new HashSet<>();
        for (List<String> l : plugin.settings().roleGroups.values()) groups.addAll(l);
        return lp.members(groups).thenAccept(map -> {
            Map<UUID, Staff> fresh = new ConcurrentHashMap<>();
            for (Map.Entry<UUID, Set<String>> e : map.entrySet()) {
                Role r = fromGroups(e.getValue());
                if (r == null) continue;
                OfflinePlayer op = Bukkit.getOfflinePlayer(e.getKey());
                String name = op.getName();
                if (name == null) {
                    Staff old = roster.get(e.getKey());
                    name = old != null ? old.name() : e.getKey().toString().substring(0, 8);
                }
                fresh.put(e.getKey(), new Staff(e.getKey(), name, r));
            }
            roster.clear();
            roster.putAll(fresh);
        });
    }

    public Collection<Staff> roster() {
        return new ArrayList<>(roster.values());
    }

    public Staff staff(UUID uuid) {
        return roster.get(uuid);
    }

    /** Все группы должностей из config (для снятия при смене должности). */
    public Set<String> allRoleGroups() {
        Set<String> s = new HashSet<>();
        for (List<String> l : plugin.settings().roleGroups.values()) s.addAll(l);
        return s;
    }

    public String primaryGroup(Role r) {
        List<String> g = plugin.settings().roleGroups.get(r);
        return g.isEmpty() ? r.key : g.get(0);
    }

    /** Сменить должность через LuckPerms (null — снять). */
    public CompletableFuture<Void> setRole(UUID target, Role role) {
        if (lp == null) return CompletableFuture.failedFuture(new IllegalStateException("LuckPerms не установлен"));
        String add = role == null ? null : primaryGroup(role);
        if (add != null && !lp.groupExists(add)) {
            return CompletableFuture.failedFuture(new IllegalStateException("в LuckPerms нет группы " + add));
        }
        return lp.setGroups(target, allRoleGroups(), add).thenRun(() -> Bukkit.getScheduler().runTask(plugin, () -> {
            Player p = Bukkit.getPlayer(target);
            if (p != null) refresh(p);
            reloadRoster();
        }));
    }

    public LpBridge lp() {
        return lp;
    }
}

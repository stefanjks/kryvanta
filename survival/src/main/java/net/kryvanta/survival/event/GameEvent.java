package net.kryvanta.survival.event;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Базовый класс глобального события. */
public abstract class GameEvent {
    protected final KSPlugin plugin;
    protected final EventManager mgr;
    public final EventType type;
    protected long startedAt;
    protected long endsAt;
    protected boolean running;
    protected long logId;
    /** Вклад участников (очки/урон/убийства). */
    protected final Map<UUID, Long> scores = new LinkedHashMap<>();
    protected final Map<UUID, String> names = new HashMap<>();
    /** Участники арены (кто зашёл через меню). */
    protected final Set<UUID> joined = new HashSet<>();
    protected final List<Entity> spawned = new ArrayList<>();
    protected BossBar bar;

    protected GameEvent(KSPlugin plugin, EventManager mgr, EventType type) {
        this.plugin = plugin;
        this.mgr = mgr;
        this.type = type;
    }

    protected org.bukkit.configuration.ConfigurationSection cfg() {
        org.bukkit.configuration.ConfigurationSection s = plugin.getConfig().getConfigurationSection("events.types." + type.key());
        return s == null ? plugin.getConfig().createSection("events.types." + type.key()) : s;
    }

    /** Можно ли запустить сейчас (для авто-запуска). Сообщение об отказе — в reason. */
    public abstract boolean canStart(StringBuilder reason);

    /** Запуск. Вернуть false, если запуск не удался. */
    public abstract boolean start();

    /** Каждую секунду. */
    public void tick() {}

    /** Завершение: success — цель достигнута. */
    public abstract void finish(boolean success);

    public boolean joinable() { return false; }

    public boolean isParticipant(UUID id) { return joined.contains(id); }

    public void join(Player p) {}

    public void leave(Player p) {}

    public void onMobDeath(EntityDeathEvent e, Player killer) {}

    public void onDamage(EntityDamageByEntityEvent e, Player damager) {}

    public boolean allowBreak(BlockBreakEvent e) { return false; }

    public void onPlayerQuit(Player p) {}

    /** Прерывание без наград (выключение сервера). */
    public void abort() {
        cleanupEntities();
        hideBarAll();
    }

    public long timeLeft() { return Math.max(0, endsAt - System.currentTimeMillis()); }

    public String status() { return "идёт, осталось " + Fmt.duration(timeLeft()); }

    protected void score(Player p, long v) {
        scores.merge(p.getUniqueId(), v, Long::sum);
        names.put(p.getUniqueId(), p.getName());
    }

    protected <T extends Entity> T tag(T e) {
        e.getPersistentDataContainer().set(KS.key("event"), PersistentDataType.STRING, type.name());
        e.setPersistent(false);
        if (e instanceof LivingEntity le) le.setRemoveWhenFarAway(false);
        spawned.add(e);
        return e;
    }

    public static boolean isEventEntity(Entity e) {
        return e.getPersistentDataContainer().has(KS.key("event"), PersistentDataType.STRING);
    }

    protected void cleanupEntities() {
        for (Entity e : spawned) if (e.isValid()) e.remove();
        spawned.clear();
    }

    protected void showBar(Player p) { if (bar != null) p.showBossBar(bar); }

    protected void hideBarAll() {
        if (bar == null) return;
        for (Player p : Bukkit.getOnlinePlayers()) p.hideBossBar(bar);
    }

    protected List<Player> onlineJoined() {
        List<Player> out = new ArrayList<>();
        for (UUID id : joined) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.getWorld().equals(mgr.eventsWorld())) out.add(p);
        }
        return out;
    }

    protected void broadcast(String mm) { Bukkit.broadcast(Fmt.msg(mm)); }

    protected Location arena(String key, double defX, double defY, double defZ) {
        return new Location(mgr.eventsWorld(), plugin.getConfig().getDouble("events.arenas." + key + ".x", defX),
                plugin.getConfig().getDouble("events.arenas." + key + ".y", defY), plugin.getConfig().getDouble("events.arenas." + key + ".z", defZ));
    }
}

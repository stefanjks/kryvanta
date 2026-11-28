package net.kryvanta.survival.core;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.quest.QuestType;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Учёт активного времени (без АФК) и пройденного пути. Проверка раз в минуту, без тяжёлых событий. */
public final class Activity implements Listener {
    private static final Statistic[] WALK = {
            Statistic.WALK_ONE_CM, Statistic.SPRINT_ONE_CM, Statistic.CROUCH_ONE_CM,
            Statistic.SWIM_ONE_CM, Statistic.WALK_ON_WATER_ONE_CM, Statistic.WALK_UNDER_WATER_ONE_CM
    };

    private final KSPlugin plugin;
    private final Map<UUID, Long> lastActive = new ConcurrentHashMap<>();
    private final Map<UUID, Long> walkBase = new ConcurrentHashMap<>();
    private final Map<UUID, Long> walkRemainder = new ConcurrentHashMap<>();

    public Activity(KSPlugin plugin) { this.plugin = plugin; }

    public void start() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            lastActive.put(p.getUniqueId(), System.currentTimeMillis());
            walkBase.put(p.getUniqueId(), walked(p));
        }
        KS.timer(1200, 1200, this::tick);
    }

    public boolean isAfk(Player p) {
        long afkMs = plugin.getConfig().getLong("activity.afk-minutes", 5) * 60_000L;
        Long l = lastActive.get(p.getUniqueId());
        return l == null || System.currentTimeMillis() - l > afkMs;
    }

    private long walked(Player p) {
        long cm = 0;
        for (Statistic s : WALK) {
            try { cm += p.getStatistic(s); } catch (Throwable ignored) {}
        }
        return cm;
    }

    private void tick() {
        String day = plugin.periods().day();
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerState s = plugin.players().get(p);
            if (!isAfk(p)) {
                s.activeMinutes++;
                s.dirty = true;
                if (!day.equals(s.activityDay)) { s.activityDay = day; s.activityMinutes = 0; }
                s.activityMinutes++;
                s.activityDirty = true;
                plugin.quests().progress(p, QuestType.PLAYTIME, null, 1);
            }
            long now = walked(p);
            Long base = walkBase.put(p.getUniqueId(), now);
            if (base != null && now > base) {
                long delta = now - base + walkRemainder.getOrDefault(p.getUniqueId(), 0L);
                // Ограничение: не больше ~1500 блоков за минуту (защита от странных значений).
                long blocks = Math.min(delta / 100, 1500);
                walkRemainder.put(p.getUniqueId(), delta % 100);
                if (blocks > 0) plugin.quests().progress(p, QuestType.WALK, null, blocks);
            }
        }
    }

    private void touch(Player p) { lastActive.put(p.getUniqueId(), System.currentTimeMillis()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location f = e.getFrom(), t = e.getTo();
        if (f.getYaw() != t.getYaw() || f.getPitch() != t.getPitch()) touch(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChat(AsyncChatEvent e) { touch(e.getPlayer()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCmd(PlayerCommandPreprocessEvent e) { touch(e.getPlayer()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInteract(PlayerInteractEvent e) { touch(e.getPlayer()); }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        touch(e.getPlayer());
        walkBase.put(e.getPlayer().getUniqueId(), walked(e.getPlayer()));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        lastActive.remove(id);
        walkBase.remove(id);
        walkRemainder.remove(id);
    }
}

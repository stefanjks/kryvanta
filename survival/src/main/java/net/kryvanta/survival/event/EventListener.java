package net.kryvanta.survival.event;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Fmt;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityBreakDoorEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityCombustByBlockEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

/** Обработка игровых событий для глобальных событий и защита мира событий. */
public final class EventListener implements Listener {
    private final KSPlugin plugin;

    public EventListener(KSPlugin plugin) { this.plugin = plugin; }

    private EventManager em() { return plugin.events(); }

    private static Player playerOf(Entity damager) {
        if (damager instanceof Player p) return p;
        if (damager instanceof Projectile pr && pr.getShooter() instanceof Player p) return p;
        return null;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(EntityDeathEvent e) {
        if (!GameEvent.isEventEntity(e.getEntity())) return;
        GameEvent ev = em().current();
        if (ev != null && ev.running) ev.onMobDeath(e, e.getEntity().getKiller());
        else e.getDrops().clear();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (!GameEvent.isEventEntity(e.getEntity())) return;
        if (e.getEntity() instanceof Interaction) {
            e.setCancelled(true);
            Player p = playerOf(e.getDamager());
            if (p != null && em().current() instanceof MeteorEvent m) m.hit(p, e.getEntity());
            return;
        }
        GameEvent ev = em().current();
        if (ev != null && ev.running) ev.onDamage(e, playerOf(e.getDamager()));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onAttack(PrePlayerAttackEntityEvent e) {
        if (!(e.getAttacked() instanceof Interaction i) || !GameEvent.isEventEntity(i)) return;
        e.setCancelled(true);
        if (em().current() instanceof MeteorEvent m) m.hit(e.getPlayer(), i);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        if (!(e.getRightClicked() instanceof Interaction i) || !GameEvent.isEventEntity(i)) return;
        e.setCancelled(true);
        if (em().current() instanceof MeteorEvent m) m.hit(e.getPlayer(), i);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        if (GameEvent.isEventEntity(e.getEntity()) || em().isEventsWorld(e.getLocation().getWorld())) e.blockList().clear();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChangeBlock(EntityChangeBlockEvent e) {
        if (GameEvent.isEventEntity(e.getEntity()) || (em().isEventsWorld(e.getBlock().getWorld()) && !(e.getEntity() instanceof Player))) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDoor(EntityBreakDoorEvent e) {
        if (GameEvent.isEventEntity(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTransform(EntityTransformEvent e) {
        if (GameEvent.isEventEntity(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCombust(EntityCombustEvent e) {
        if (e instanceof EntityCombustByEntityEvent || e instanceof EntityCombustByBlockEvent) return;
        if (GameEvent.isEventEntity(e.getEntity()) && em().isEventsWorld(e.getEntity().getWorld())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (!em().isEventsWorld(e.getBlock().getWorld())) return;
        if (e.getPlayer().hasPermission("kryvanta.survival.admin") && plugin.settlements().hasBypass(e.getPlayer())) return;
        GameEvent ev = em().current();
        if (ev != null && ev.running && ev.allowBreak(e)) return;
        e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (!em().isEventsWorld(e.getBlock().getWorld())) return;
        if (e.getPlayer().hasPermission("kryvanta.survival.admin") && plugin.settlements().hasBypass(e.getPlayer())) return;
        e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucket(PlayerBucketEmptyEvent e) {
        if (em().isEventsWorld(e.getBlock().getWorld()) && !plugin.settlements().hasBypass(e.getPlayer())) e.setCancelled(true);
    }

    /** В мир событий можно попасть только через меню событий (или админу). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        if (e.getTo() == null || !em().isEventsWorld(e.getTo().getWorld())) return;
        if (em().isEventsWorld(e.getFrom().getWorld())) return;
        if (plugin.returns().isPluginTeleport(e.getPlayer().getUniqueId())) return;
        if (e.getPlayer().hasPermission("kryvanta.survival.admin")) return;
        e.setCancelled(true);
        e.getPlayer().sendMessage(Fmt.msg(Fmt.RED + "Попасть на арену событий можно только через " + Fmt.GOLD + "/events"));
    }

    @EventHandler
    public void onChangedWorld(PlayerChangedWorldEvent e) {
        if (!em().isEventsWorld(e.getFrom())) return;
        GameEvent ev = em().current();
        if (ev != null && ev.bar != null) e.getPlayer().hideBossBar(ev.bar);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        if (!em().isEventsWorld(p.getWorld())) return;
        GameEvent ev = em().current();
        if (ev != null && ev.running && ev.isParticipant(p.getUniqueId()) && ev.type.arena) {
            int[] c = switch (ev.type) {
                case SIEGE -> Arenas.siege(plugin);
                case WORLD_BOSS -> Arenas.boss(plugin);
                default -> Arenas.mine(plugin);
            };
            double dz = ev.type == EventType.RARE_MINE ? -12.5 : ev.type == EventType.WORLD_BOSS ? -16 : 0.5;
            e.setRespawnLocation(new org.bukkit.Location(em().eventsWorld(), c[0] + 0.5, c[1] + (ev.type == EventType.RARE_MINE ? 1 : 0), c[2] + dz));
            return;
        }
        org.bukkit.Location back = plugin.returns().peek(p.getUniqueId());
        e.setRespawnLocation(back != null ? back : plugin.returns().fallback());
        plugin.returns().forget(p.getUniqueId());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (!em().isEventsWorld(p.getWorld())) return;
        GameEvent ev = em().current();
        if (ev != null && ev.running && ev.joinable() && ev.isParticipant(p.getUniqueId())) {
            ev.showBar(p);
            return;
        }
        plugin.returns().sendBack(p);
        p.sendMessage(Fmt.msg(Fmt.GRAY + "Событие закончилось, пока тебя не было — ты возвращён назад."));
    }
}

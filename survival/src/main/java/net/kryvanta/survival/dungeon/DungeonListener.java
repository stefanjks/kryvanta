package net.kryvanta.survival.dungeon;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Fmt;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityCombustByBlockEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

/** Защита мира подземелий и обработка кнопок/плит/сундуков. */
public final class DungeonListener implements Listener {
    private final KSPlugin plugin;

    public DungeonListener(KSPlugin plugin) { this.plugin = plugin; }

    private DungeonService ds() { return plugin.dungeons(); }

    private boolean bypass(Player p) { return plugin.settlements().hasBypass(p); }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (ds().isDungeonWorld(e.getBlock().getWorld()) && !bypass(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (ds().isDungeonWorld(e.getBlock().getWorld()) && !bypass(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucket(PlayerBucketEmptyEvent e) {
        if (ds().isDungeonWorld(e.getBlock().getWorld()) && !bypass(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (b == null || !ds().isDungeonWorld(b.getWorld())) return;
        Player p = e.getPlayer();
        Material m = b.getType();
        if (e.getAction() == Action.PHYSICAL) {
            e.setCancelled(true);
            if (m == Material.STONE_PRESSURE_PLATE) ds().onPlate(p, b);
            return;
        }
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (m == Material.CHEST) { e.setCancelled(true); ds().onChest(p, b); return; }
        if (Tag.BUTTONS.isTagged(m)) { e.setCancelled(true); ds().onButton(p, b); return; }
        if (m.isInteractable() && !bypass(p)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(EntityDeathEvent e) {
        if (ds().isDungeonWorld(e.getEntity().getWorld()) && !(e.getEntity() instanceof Player)) ds().onMobDeath(e.getEntity(), e);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        if (ds().isDungeonWorld(e.getLocation().getWorld())) e.blockList().clear();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChangeBlock(EntityChangeBlockEvent e) {
        if (ds().isDungeonWorld(e.getBlock().getWorld()) && !(e.getEntity() instanceof Player)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCombust(EntityCombustEvent e) {
        if (e instanceof EntityCombustByEntityEvent || e instanceof EntityCombustByBlockEvent) return;
        if (ds().isDungeonWorld(e.getEntity().getWorld()) && !(e.getEntity() instanceof Player)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerDeath(PlayerDeathEvent e) {
        if (!ds().isDungeonWorld(e.getEntity().getWorld())) return;
        ds().onLeave(e.getEntity());
        e.getEntity().sendMessage(Fmt.msg(Fmt.RED + "Ты пал в подземелье. " + Fmt.GRAY + "Вещи сохранены, ты вернёшься назад."));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        if (!ds().isDungeonWorld(p.getWorld())) return;
        org.bukkit.Location back = plugin.returns().peek(p.getUniqueId());
        e.setRespawnLocation(back != null ? back : plugin.returns().fallback());
        plugin.returns().forget(p.getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        if (e.getTo() == null || !ds().isDungeonWorld(e.getTo().getWorld())) return;
        if (ds().isDungeonWorld(e.getFrom().getWorld())) {
            // внутри мира подземелий — только в пределах своего прохождения
            DungeonInstance in = ds().instanceOf(e.getPlayer().getUniqueId());
            if (in != null && in.contains(e.getTo())) return;
            if (plugin.returns().isPluginTeleport(e.getPlayer().getUniqueId()) || e.getPlayer().hasPermission("kryvanta.survival.admin")) return;
            e.setCancelled(true);
            return;
        }
        if (plugin.returns().isPluginTeleport(e.getPlayer().getUniqueId()) || e.getPlayer().hasPermission("kryvanta.survival.admin")) return;
        e.setCancelled(true);
        e.getPlayer().sendMessage(Fmt.msg(Fmt.RED + "В подземелья можно попасть только через " + Fmt.GOLD + "/dungeon"));
    }

    @EventHandler
    public void onChangedWorld(PlayerChangedWorldEvent e) {
        if (!ds().isDungeonWorld(e.getFrom())) return;
        ds().onLeave(e.getPlayer());
        DungeonInstance in = ds().instanceOf(e.getPlayer().getUniqueId());
        if (in != null && in.bar != null) e.getPlayer().hideBossBar(in.bar);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        if (ds().isDungeonWorld(e.getPlayer().getWorld())) ds().onLeave(e.getPlayer());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (!ds().isDungeonWorld(p.getWorld())) return;
        plugin.returns().sendBack(p);
        p.sendMessage(Fmt.msg(Fmt.GRAY + "Ты вышел из игры в подземелье — прохождение для тебя завершено."));
    }
}

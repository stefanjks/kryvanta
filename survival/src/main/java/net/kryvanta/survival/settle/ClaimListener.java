package net.kryvanta.survival.settle;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Fmt;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.entity.Animals;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Защита территории поселений. Работает поверх существующих защит (WorldGuard, /kchest
 * KryvantaNewbieGuard): только отменяет действия чужаков внутри занятых чанков.
 */
public final class ClaimListener implements Listener {
    private static final Set<Material> FREE_USE = EnumSet.of(Material.CRAFTING_TABLE, Material.ENDER_CHEST, Material.ENCHANTING_TABLE,
            Material.STONECUTTER, Material.CARTOGRAPHY_TABLE, Material.LOOM, Material.GRINDSTONE, Material.SMITHING_TABLE);

    private final KSPlugin plugin;
    private final Map<UUID, Long> lastWarn = new HashMap<>();

    public ClaimListener(KSPlugin plugin) { this.plugin = plugin; }

    private SettlementService ss() { return plugin.settlements(); }

    private boolean deny(Player p, Location l) {
        if (ss().canBuild(p, l)) return false;
        long now = System.currentTimeMillis();
        Long last = lastWarn.get(p.getUniqueId());
        if (last == null || now - last > 1500) {
            lastWarn.put(p.getUniqueId(), now);
            Settlement s = ss().at(l);
            p.sendActionBar(Fmt.mm(Fmt.RED + "✖ Территория поселения «" + Fmt.esc(s == null ? "?" : s.name) + "»"));
        }
        return true;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) { if (deny(e.getPlayer(), e.getBlock().getLocation())) e.setCancelled(true); }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) { if (deny(e.getPlayer(), e.getBlock().getLocation())) e.setCancelled(true); }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucket(PlayerBucketEmptyEvent e) { if (deny(e.getPlayer(), e.getBlock().getLocation())) e.setCancelled(true); }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent e) { if (deny(e.getPlayer(), e.getBlock().getLocation())) e.setCancelled(true); }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (b == null) return;
        if (e.getAction() == Action.PHYSICAL) {
            // вытаптывание грядок и нажимные плиты
            if (deny(e.getPlayer(), b.getLocation())) e.setCancelled(true);
            return;
        }
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Material m = b.getType();
        if (FREE_USE.contains(m)) return;
        boolean interactive = m.isInteractable() || Tag.FLOWER_POTS.isTagged(m) || m == Material.COMPOSTER || m == Material.CAKE;
        boolean placingItem = e.getItem() != null && (e.getItem().getType() == Material.BONE_MEAL || e.getItem().getType().name().endsWith("_SPAWN_EGG")
                || e.getItem().getType() == Material.ARMOR_STAND || e.getItem().getType() == Material.ITEM_FRAME || e.getItem().getType() == Material.GLOW_ITEM_FRAME
                || e.getItem().getType() == Material.PAINTING || e.getItem().getType() == Material.FLINT_AND_STEEL || e.getItem().getType() == Material.FIRE_CHARGE
                || Tag.ITEMS_BOATS.isTagged(e.getItem().getType()) || e.getItem().getType().name().endsWith("MINECART"));
        if ((interactive || placingItem) && deny(e.getPlayer(), b.getLocation())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityInteract(PlayerInteractEntityEvent e) {
        Entity en = e.getRightClicked();
        if (en instanceof Villager) return; // торговать можно везде
        if (en instanceof Hanging || en instanceof ArmorStand || en instanceof Animals || en instanceof org.bukkit.entity.minecart.StorageMinecart
                || en instanceof org.bukkit.entity.ChestBoat) {
            if (deny(e.getPlayer(), en.getLocation())) e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        Entity victim = e.getEntity();
        if (victim instanceof Player || victim instanceof org.bukkit.entity.Enemy) return;
        if (!(victim instanceof Animals || victim instanceof Villager || victim instanceof ArmorStand || victim instanceof Hanging
                || victim instanceof org.bukkit.entity.Golem)) return;
        Player p = attacker(e.getDamager());
        if (p != null && deny(p, victim.getLocation())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingBreak(HangingBreakByEntityEvent e) {
        Player p = attacker(e.getRemover());
        if (p != null && deny(p, e.getEntity().getLocation())) e.setCancelled(true);
    }

    private static Player attacker(Entity d) {
        if (d instanceof Player p) return p;
        if (d instanceof Projectile pr && pr.getShooter() instanceof Player p) return p;
        return null;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        if (!ss().protection()) return;
        e.blockList().removeIf(b -> ss().at(b.getLocation()) != null);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        if (!ss().protection()) return;
        e.blockList().removeIf(b -> ss().at(b.getLocation()) != null);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        if (ss().protection() && ss().at(e.getBlock().getLocation()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        if (!ss().protection() || ss().at(e.getBlock().getLocation()) == null) return;
        if (e.getPlayer() != null) { if (deny(e.getPlayer(), e.getBlock().getLocation())) e.setCancelled(true); }
        else if (e.getCause() == BlockIgniteEvent.IgniteCause.SPREAD || e.getCause() == BlockIgniteEvent.IgniteCause.LAVA) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent e) {
        if (!ss().protection()) return;
        Settlement to = ss().at(e.getToBlock().getLocation());
        if (to == null) return;
        if (to != ss().at(e.getBlock().getLocation())) e.setCancelled(true); // жидкость снаружи не течёт внутрь
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent e) {
        if (!ss().protection()) return;
        Settlement from = ss().at(e.getBlock().getLocation());
        for (Block b : e.getBlocks()) {
            if (ss().at(b.getRelative(e.getDirection()).getLocation()) != from) { e.setCancelled(true); return; }
        }
        if (ss().at(e.getBlock().getRelative(e.getDirection()).getLocation()) != from) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent e) {
        if (!ss().protection()) return;
        Settlement from = ss().at(e.getBlock().getLocation());
        for (Block b : e.getBlocks()) if (ss().at(b.getLocation()) != from) { e.setCancelled(true); return; }
    }

    /** Надпись при входе на территорию поселения (только при смене чанка). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location f = e.getFrom(), t = e.getTo();
        if ((f.getBlockX() >> 4) == (t.getBlockX() >> 4) && (f.getBlockZ() >> 4) == (t.getBlockZ() >> 4) && f.getWorld() == t.getWorld()) return;
        Settlement a = ss().at(f), b = ss().at(t);
        if (a == b) return;
        if (b != null) e.getPlayer().sendActionBar(Fmt.mm(Fmt.GOLD + "✦ Поселение «" + Fmt.esc(b.name) + "» " + Fmt.GRAY + "• " + Fmt.esc(b.descr == null ? "" : b.descr)));
        else e.getPlayer().sendActionBar(Fmt.mm(Fmt.GRAY + "Дикие земли"));
    }
}

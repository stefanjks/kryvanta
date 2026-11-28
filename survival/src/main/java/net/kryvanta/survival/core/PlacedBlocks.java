package net.kryvanta.survival.core;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Отмечает блоки, поставленные игроками (руды, дыни, тыквы), в данных чанка.
 * Задания и профессии засчитывают только природные блоки — так нельзя «фармить»
 * опыт, ставя и ломая одну и ту же руду.
 */
public final class PlacedBlocks implements Listener {
    private final NamespacedKey key;
    private final Set<Material> tracked = EnumSet.noneOf(Material.class);
    private final Map<Block, Boolean> breaking = new HashMap<>();
    private boolean clearScheduled;

    public PlacedBlocks() {
        this.key = KS.key("placed");
        for (Material m : Material.values()) {
            if (m.isLegacy() || !m.isBlock()) continue;
            String n = m.name();
            if (n.endsWith("_ORE") || m == Material.ANCIENT_DEBRIS || m == Material.MELON || m == Material.PUMPKIN
                    || m == Material.SUGAR_CANE || m == Material.CACTUS || m == Material.BAMBOO) {
                tracked.add(m);
            }
        }
    }

    public boolean isTracked(Material m) { return tracked.contains(m); }

    private static long pack(Block b) {
        return ((long) (b.getY() + 2048) << 8) | ((long) (b.getX() & 15) << 4) | (b.getZ() & 15);
    }

    public boolean isPlaced(Block b) {
        if (!tracked.contains(b.getType())) return false;
        long[] arr = b.getChunk().getPersistentDataContainer().get(key, PersistentDataType.LONG_ARRAY);
        if (arr == null) return false;
        long k = pack(b);
        for (long v : arr) if (v == k) return true;
        return false;
    }

    /** Был ли ломаемый сейчас блок природным (корректно и после снятия отметки). */
    public boolean wasNatural(Block b) {
        Boolean v = breaking.get(b);
        return v != null ? v : !isPlaced(b);
    }

    public void mark(Block b) {
        PersistentDataContainer pdc = b.getChunk().getPersistentDataContainer();
        long[] arr = pdc.get(key, PersistentDataType.LONG_ARRAY);
        long k = pack(b);
        if (arr != null) for (long v : arr) if (v == k) return;
        long[] out = arr == null ? new long[1] : java.util.Arrays.copyOf(arr, arr.length + 1);
        out[out.length - 1] = k;
        pdc.set(key, PersistentDataType.LONG_ARRAY, out);
    }

    public void unmark(Block b) {
        PersistentDataContainer pdc = b.getChunk().getPersistentDataContainer();
        long[] arr = pdc.get(key, PersistentDataType.LONG_ARRAY);
        if (arr == null) return;
        long k = pack(b);
        int idx = -1;
        for (int i = 0; i < arr.length; i++) if (arr[i] == k) { idx = i; break; }
        if (idx < 0) return;
        if (arr.length == 1) { pdc.remove(key); return; }
        long[] out = new long[arr.length - 1];
        System.arraycopy(arr, 0, out, 0, idx);
        System.arraycopy(arr, idx + 1, out, idx, arr.length - idx - 1);
        pdc.set(key, PersistentDataType.LONG_ARRAY, out);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (tracked.contains(e.getBlockPlaced().getType())) mark(e.getBlockPlaced());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBreakEarly(BlockBreakEvent e) {
        Block b = e.getBlock();
        if (!tracked.contains(b.getType())) return;
        breaking.put(b, !isPlaced(b));
        if (!clearScheduled) {
            clearScheduled = true;
            KS.later(1, () -> { breaking.clear(); clearScheduled = false; });
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (tracked.contains(e.getBlock().getType())) unmark(e.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent e) { moved(e.getBlocks(), e.getDirection()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent e) { moved(e.getBlocks(), e.getDirection()); }

    private void moved(List<Block> blocks, BlockFace dir) {
        List<Block> targets = new ArrayList<>();
        for (Block b : blocks) {
            if (!tracked.contains(b.getType())) continue;
            unmark(b);
            targets.add(b.getRelative(dir));
        }
        // Сдвинутый поршнем блок считается поставленным (иначе можно «размножать» руду механизмами).
        KS.later(1, () -> { for (Block t : targets) if (tracked.contains(t.getType())) mark(t); });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        for (Block b : e.blockList()) if (tracked.contains(b.getType())) unmark(b);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        for (Block b : e.blockList()) if (tracked.contains(b.getType())) unmark(b);
    }
}

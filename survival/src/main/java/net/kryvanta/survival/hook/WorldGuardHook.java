package net.kryvanta.survival.hook;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import org.bukkit.World;

/**
 * Проверка, не пересекается ли чанк с регионами WorldGuard (спавн, хаб и т.д.).
 * Класс загружается только если WorldGuard установлен.
 */
public final class WorldGuardHook {
    private WorldGuardHook() {}

    public static boolean overlaps(World world, int cx, int cz) {
        RegionManager rm = WorldGuard.getInstance().getPlatform().getRegionContainer().get(BukkitAdapter.adapt(world));
        if (rm == null) return false;
        BlockVector3 min = BlockVector3.at(cx << 4, world.getMinHeight(), cz << 4);
        BlockVector3 max = BlockVector3.at((cx << 4) + 15, world.getMaxHeight() - 1, (cz << 4) + 15);
        ProtectedCuboidRegion test = new ProtectedCuboidRegion("__ksurv_test__", true, min, max);
        ApplicableRegionSet set = rm.getApplicableRegions(test);
        for (ProtectedRegion r : set) {
            if (!r.getId().equals(ProtectedRegion.GLOBAL_REGION)) return true;
        }
        return false;
    }
}

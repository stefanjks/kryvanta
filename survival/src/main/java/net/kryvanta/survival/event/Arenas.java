package net.kryvanta.survival.event;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.BlockQueue;
import net.kryvanta.survival.core.KS;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.persistence.PersistentDataType;

/** Арены в отдельном мире событий: деревня для осады, арена босса, каркас редкой шахты. */
public final class Arenas {
    private Arenas() {}

    private static final int VERSION = 1;

    public static int[] siege(KSPlugin p) { return xyz(p, "siege", 0, 64, 0); }
    public static int[] boss(KSPlugin p) { return xyz(p, "boss", 1000, 64, 0); }
    public static int[] mine(KSPlugin p) { return xyz(p, "mine", 2000, 61, 0); }

    private static int[] xyz(KSPlugin p, String k, int x, int y, int z) {
        return new int[]{p.getConfig().getInt("events.arenas." + k + ".x", x), p.getConfig().getInt("events.arenas." + k + ".y", y),
                p.getConfig().getInt("events.arenas." + k + ".z", z)};
    }

    public static void ensureBuilt(KSPlugin plugin, World w) {
        Integer v = w.getPersistentDataContainer().get(KS.key("arenas"), PersistentDataType.INTEGER);
        if (v != null && v >= VERSION) return;
        plugin.getLogger().info("[События] Строю арены в мире " + w.getName() + "…");
        BlockQueue q = new BlockQueue(w);
        buildSiege(q, siege(plugin));
        buildBoss(q, boss(plugin));
        buildMineShell(q, mine(plugin));
        int total = q.size();
        q.run(4000, () -> {
            w.getPersistentDataContainer().set(KS.key("arenas"), PersistentDataType.INTEGER, VERSION);
            plugin.getLogger().info("[События] Арены готовы (" + total + " блоков).");
        });
    }

    private static void buildSiege(BlockQueue q, int[] c) {
        int cx = c[0], y = c[1] - 1, cz = c[2], r = 30;
        q.box(cx - r, y - 3, cz - r, cx + r, y - 1, cz + r, Material.DIRT);
        q.box(cx - r, y, cz - r, cx + r, y, cz + r, Material.GRASS_BLOCK);
        q.box(cx - 1, y, cz - r, cx + 1, y, cz + r, Material.DIRT_PATH);
        q.box(cx - r, y, cz - 1, cx + r, y, cz + 1, Material.DIRT_PATH);
        for (int i = -r; i <= r; i++) {
            for (int[] e : new int[][]{{cx + i, cz - r}, {cx + i, cz + r}, {cx - r, cz + i}, {cx + r, cz + i}}) {
                q.set(e[0], y + 1, e[1], Material.OAK_FENCE);
                q.box(e[0], y + 2, e[1], e[0], y + 8, e[1], Material.BARRIER);
            }
        }
        for (int[] h : new int[][]{{12, 12}, {-12, 12}, {12, -12}, {-12, -12}}) hut(q, cx + h[0], y, cz + h[1]);
        q.box(cx - 2, y + 1, cz - 2, cx + 2, y + 1, cz + 2, Material.AIR);
        q.set(cx, y + 1, cz, Material.HAY_BLOCK);
        q.set(cx, y + 2, cz, Material.LANTERN);
        for (int[] k : new int[][]{{-r, -r}, {r, -r}, {-r, r}, {r, r}}) q.set(cx + k[0], y + 2, cz + k[1], Material.LANTERN);
    }

    private static void hut(BlockQueue q, int x, int y, int z) {
        q.box(x - 3, y, z - 3, x + 3, y, z + 3, Material.OAK_PLANKS);
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
            boolean wall = Math.abs(dx) == 3 || Math.abs(dz) == 3;
            for (int dy = 1; dy <= 3; dy++) {
                Material m = wall ? (Math.abs(dx) == 3 && Math.abs(dz) == 3 ? Material.OAK_LOG : Material.OAK_PLANKS) : Material.AIR;
                if (wall && dy == 2 && (dx == 0 || dz == 0)) m = Material.GLASS_PANE;
                q.set(x + dx, y + dy, z + dz, m);
            }
            q.set(x + dx, y + 4, z + dz, Material.SPRUCE_PLANKS);
        }
        int doorZ = z < 0 ? z + 3 : z - 3;
        q.set(x, y + 1, doorZ, Material.AIR);
        q.set(x, y + 2, doorZ, Material.AIR);
        q.set(x, y + 3, z, Material.LANTERN);
    }

    private static void buildBoss(BlockQueue q, int[] c) {
        int cx = c[0], y = c[1] - 1, cz = c[2], r = 22;
        for (int dx = -r - 1; dx <= r + 1; dx++) for (int dz = -r - 1; dz <= r + 1; dz++) {
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d <= r) {
                Material top = Math.abs(d - 10) < 0.7 ? Material.GILDED_BLACKSTONE : (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) ? Material.CRYING_OBSIDIAN
                        : ((dx + dz) % 2 == 0 ? Material.POLISHED_BLACKSTONE_BRICKS : Material.POLISHED_BLACKSTONE);
                q.set(cx + dx, y, cz + dz, top);
                q.set(cx + dx, y - 1, cz + dz, Material.BLACKSTONE);
            } else if (d <= r + 1.2) {
                q.set(cx + dx, y, cz + dz, Material.BLACKSTONE);
                q.box(cx + dx, y + 1, cz + dz, cx + dx, y + 12, cz + dz, Material.BARRIER);
            }
        }
        for (int a = 0; a < 8; a++) {
            double ang = a * Math.PI / 4;
            int px = cx + (int) Math.round(Math.cos(ang) * 19), pz = cz + (int) Math.round(Math.sin(ang) * 19);
            q.box(px, y + 1, pz, px, y + 5, pz, Material.OBSIDIAN);
            q.set(px, y + 6, pz, Material.SOUL_LANTERN);
        }
    }

    private static void buildMineShell(BlockQueue q, int[] c) {
        int mx = c[0], top = c[1], mz = c[2];
        int x1 = mx - 11, x2 = mx + 11, z1 = mz - 11, z2 = mz + 11, yb = top - 22;
        q.box(x1, yb, z1, x2, yb, z2, Material.BEDROCK);
        q.box(x1, yb, z1, x1, top, z2, Material.BEDROCK);
        q.box(x2, yb, z1, x2, top, z2, Material.BEDROCK);
        q.box(x1, yb, z1, x2, top, z1, Material.BEDROCK);
        q.box(x1, yb, z2, x2, top, z2, Material.BEDROCK);
        for (int x = mx - 15; x <= mx + 15; x++) for (int z = mz - 15; z <= mz + 15; z++) {
            boolean inner = x >= x1 && x <= x2 && z >= z1 && z <= z2;
            if (!inner) q.set(x, top, z, Material.POLISHED_ANDESITE);
            boolean edge = x == mx - 15 || x == mx + 15 || z == mz - 15 || z == mz + 15;
            if (edge) q.box(x, top + 1, z, x, top + 6, z, Material.BARRIER);
        }
    }

    /** Заполнить шахту рудами (в начале события «Редкая шахта»). */
    public static void fillMine(KSPlugin plugin, World w, Runnable done) {
        int[] c = mine(plugin);
        int mx = c[0], top = c[1], mz = c[2];
        java.util.Random rnd = new java.util.Random();
        BlockQueue q = new BlockQueue(w);
        for (int x = mx - 10; x <= mx + 10; x++)
            for (int z = mz - 10; z <= mz + 10; z++)
                for (int y = top - 21; y <= top - 1; y++) {
                    boolean deep = y < top - 11;
                    q.set(x, y, z, roll(rnd, deep));
                }
        q.run(3000, done);
    }

    public static boolean inMine(KSPlugin plugin, org.bukkit.Location l) {
        int[] c = mine(plugin);
        return l.getBlockX() >= c[0] - 10 && l.getBlockX() <= c[0] + 10 && l.getBlockZ() >= c[2] - 10 && l.getBlockZ() <= c[2] + 10
                && l.getBlockY() >= c[1] - 21 && l.getBlockY() <= c[1] - 1;
    }

    private static Material roll(java.util.Random r, boolean deep) {
        double v = r.nextDouble() * 100;
        if ((v -= 1.4) < 0) return deep ? Material.DEEPSLATE_DIAMOND_ORE : Material.DIAMOND_ORE;
        if ((v -= 0.7) < 0) return deep ? Material.DEEPSLATE_EMERALD_ORE : Material.EMERALD_ORE;
        if ((v -= 0.25) < 0) return Material.ANCIENT_DEBRIS;
        if ((v -= 4) < 0) return deep ? Material.DEEPSLATE_GOLD_ORE : Material.GOLD_ORE;
        if ((v -= 3) < 0) return deep ? Material.DEEPSLATE_LAPIS_ORE : Material.LAPIS_ORE;
        if ((v -= 3.5) < 0) return deep ? Material.DEEPSLATE_REDSTONE_ORE : Material.REDSTONE_ORE;
        if ((v -= 8) < 0) return deep ? Material.DEEPSLATE_IRON_ORE : Material.IRON_ORE;
        if ((v -= 4) < 0) return deep ? Material.DEEPSLATE_COPPER_ORE : Material.COPPER_ORE;
        if ((v -= 7) < 0) return deep ? Material.DEEPSLATE_COAL_ORE : Material.COAL_ORE;
        return deep ? Material.DEEPSLATE : Material.STONE;
    }
}

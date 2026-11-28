package net.kryvanta.survival.dungeon;

import net.kryvanta.survival.core.BlockQueue;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Sign;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.FaceAttachable;
import org.bukkit.block.data.type.Switch;
import org.bukkit.block.sign.Side;
import org.bukkit.entity.LivingEntity;
import net.kyori.adventure.bossbar.BossBar;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Одно прохождение подземелья: случайный лабиринт комнат в отдельном мире.
 * Сетка N×N комнат, каждая S×S блоков. Комнаты: старт, бои, ловушки, сокровища, головоломка, босс.
 */
public final class DungeonInstance {
    public enum Role { START, COMBAT, TRAP, TREASURE, PUZZLE, BOSS }

    public static final int N = 4, S = 13, Y0 = 60, H = 6;
    private static final Material[] WOOL = {Material.RED_WOOL, Material.YELLOW_WOOL, Material.LIME_WOOL, Material.BLUE_WOOL};
    public static final String[] WOOL_NAMES = {"<red>Красный</red>", "<yellow>Жёлтый</yellow>", "<green>Зелёный</green>", "<blue>Синий</blue>"};
    private static final String[] SQUARES = {"<red>■</red>", "<yellow>■</yellow>", "<green>■</green>", "<blue>■</blue>"};

    public final int slot;
    public final World world;
    public final int x0, z0;
    public final Theme theme;
    public final long started;
    public final Random rnd;
    public final Role[][] roles = new Role[N][N];
    /** Проходы: ключ «x,z>x2,z2» в обе стороны. */
    private final Set<String> links = new HashSet<>();
    public int bossX, bossZ, puzzleX, puzzleZ;
    private BlockFace bossDoorSide; // сторона двери в комнате-головоломке
    public final Set<UUID> party = new LinkedHashSet<>();
    public final Set<UUID> inside = new LinkedHashSet<>();
    public final Map<UUID, String> names = new HashMap<>();
    public final Set<String> triggered = new HashSet<>();
    public final Map<String, List<LivingEntity>> roomMobs = new HashMap<>();
    public final Set<String> cleared = new HashSet<>();
    public final Map<Location, Integer> puzzleButtons = new HashMap<>();
    public int[] puzzleOrder;
    public int puzzleStep;
    public boolean puzzleSolved;
    public final Map<Location, Set<UUID>> chests = new HashMap<>();
    public final Map<Location, Long> plates = new HashMap<>();
    public LivingEntity boss;
    public boolean bossSpawned, bossDead;
    public double bossMax;
    public int bossPhase;
    public long endsAt;
    public boolean ready, finished;
    public BossBar bar;
    public long runKey;

    public DungeonInstance(int slot, World world, Theme theme, long seed) {
        this.slot = slot;
        this.world = world;
        this.x0 = slot * 200;
        this.z0 = 0;
        this.theme = theme;
        this.started = System.currentTimeMillis();
        this.rnd = new Random(seed);
        layout();
    }

    private static String link(int ax, int az, int bx, int bz) { return ax + "," + az + ">" + bx + "," + bz; }

    public boolean linked(int ax, int az, int bx, int bz) { return links.contains(link(ax, az, bx, bz)); }

    private void layout() {
        boolean[][] seen = new boolean[N][N];
        Deque<int[]> stack = new ArrayDeque<>();
        stack.push(new int[]{0, 0});
        seen[0][0] = true;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!stack.isEmpty()) {
            int[] c = stack.peek();
            List<int[]> next = new ArrayList<>();
            for (int[] d : dirs) {
                int nx = c[0] + d[0], nz = c[1] + d[1];
                if (nx >= 0 && nz >= 0 && nx < N && nz < N && !seen[nx][nz]) next.add(new int[]{nx, nz});
            }
            if (next.isEmpty()) { stack.pop(); continue; }
            int[] n = next.get(rnd.nextInt(next.size()));
            seen[n[0]][n[1]] = true;
            links.add(link(c[0], c[1], n[0], n[1]));
            links.add(link(n[0], n[1], c[0], c[1]));
            stack.push(n);
        }
        // Пара лишних проходов — чтобы лабиринт не был строго «деревом»
        for (int i = 0; i < 2; i++) {
            int x = rnd.nextInt(N - 1), z = rnd.nextInt(N);
            links.add(link(x, z, x + 1, z));
            links.add(link(x + 1, z, x, z));
        }
        // BFS от старта
        int[][] dist = new int[N][N];
        int[][][] parent = new int[N][N][];
        for (int[] row : dist) java.util.Arrays.fill(row, -1);
        Deque<int[]> q = new ArrayDeque<>();
        q.add(new int[]{0, 0});
        dist[0][0] = 0;
        int far = 0;
        bossX = 0;
        bossZ = 0;
        while (!q.isEmpty()) {
            int[] c = q.poll();
            for (int[] d : dirs) {
                int nx = c[0] + d[0], nz = c[1] + d[1];
                if (nx < 0 || nz < 0 || nx >= N || nz >= N || dist[nx][nz] >= 0 || !linked(c[0], c[1], nx, nz)) continue;
                dist[nx][nz] = dist[c[0]][c[1]] + 1;
                parent[nx][nz] = c;
                q.add(new int[]{nx, nz});
                if (dist[nx][nz] > far) { far = dist[nx][nz]; bossX = nx; bossZ = nz; }
            }
        }
        // У босса оставляем единственный вход — из комнаты-головоломки
        int[] p = parent[bossX][bossZ];
        puzzleX = p[0];
        puzzleZ = p[1];
        for (int[] d : dirs) {
            int nx = bossX + d[0], nz = bossZ + d[1];
            if (nx == puzzleX && nz == puzzleZ) continue;
            links.remove(link(bossX, bossZ, nx, nz));
            links.remove(link(nx, nz, bossX, bossZ));
        }
        int dx = bossX - puzzleX, dz = bossZ - puzzleZ;
        bossDoorSide = dx == 1 ? BlockFace.EAST : dx == -1 ? BlockFace.WEST : dz == 1 ? BlockFace.SOUTH : BlockFace.NORTH;
        for (int x = 0; x < N; x++) for (int z = 0; z < N; z++) roles[x][z] = Role.COMBAT;
        roles[0][0] = Role.START;
        roles[bossX][bossZ] = Role.BOSS;
        roles[puzzleX][puzzleZ] = Role.PUZZLE;
        List<int[]> free = new ArrayList<>();
        for (int x = 0; x < N; x++) for (int z = 0; z < N; z++) if (roles[x][z] == Role.COMBAT) free.add(new int[]{x, z});
        Collections.shuffle(free, rnd);
        int treasures = 0, traps = 0;
        for (int[] c : free) {
            int deg = 0;
            for (int[] d : dirs) if (linked(c[0], c[1], c[0] + d[0], c[1] + d[1])) deg++;
            if (deg == 1 && treasures < 3) { roles[c[0]][c[1]] = Role.TREASURE; treasures++; }
        }
        for (int[] c : free) {
            if (roles[c[0]][c[1]] != Role.COMBAT) continue;
            if (traps < 3) { roles[c[0]][c[1]] = Role.TRAP; traps++; }
        }
        if (treasures == 0) for (int[] c : free) if (roles[c[0]][c[1]] == Role.COMBAT) { roles[c[0]][c[1]] = Role.TREASURE; break; }
    }

    public int bx(int cx) { return x0 + cx * S; }

    public int bz(int cz) { return z0 + cz * S; }

    public Location spawn() { return new Location(world, bx(0) + 6.5, Y0 + 1, bz(0) + 6.5); }

    public Location center(int cx, int cz) { return new Location(world, bx(cx) + 6.5, Y0 + 1, bz(cz) + 6.5); }

    /** Комната по координатам, либо null. */
    public int[] cellAt(Location l) {
        if (!l.getWorld().equals(world)) return null;
        int lx = l.getBlockX() - x0, lz = l.getBlockZ() - z0;
        if (lx < 0 || lz < 0 || lx >= N * S || lz >= N * S) return null;
        if (l.getBlockY() < Y0 - 2 || l.getBlockY() > Y0 + H + 2) return null;
        return new int[]{lx / S, lz / S};
    }

    public boolean contains(Location l) {
        if (!l.getWorld().equals(world)) return false;
        int lx = l.getBlockX() - x0, lz = l.getBlockZ() - z0;
        return lx >= -2 && lz >= -2 && lx <= N * S + 2 && lz <= N * S + 2;
    }

    public long combatRooms() {
        long n = 0;
        for (int x = 0; x < N; x++) for (int z = 0; z < N; z++) if (roles[x][z] == Role.COMBAT || roles[x][z] == Role.TRAP) n++;
        return n;
    }

    // ------------------------------------------------------------------ постройка

    private Material pick(Material[] arr) { return arr[rnd.nextInt(arr.length)]; }

    public void build(Runnable done) {
        BlockQueue q = new BlockQueue(world);
        int size = N * S;
        for (int x = 0; x < size; x++) for (int z = 0; z < size; z++) {
            q.set(x0 + x, Y0, z0 + z, pick(theme.floors));
            q.set(x0 + x, Y0 + H, z0 + z, pick(theme.walls));
        }
        for (int cx = 0; cx < N; cx++) for (int cz = 0; cz < N; cz++) buildCell(q, cx, cz);
        q.run(3000, () -> { decorate(); ready = true; if (done != null) done.run(); });
    }

    private void buildCell(BlockQueue q, int cx, int cz) {
        int bx = bx(cx), bz = bz(cz);
        for (int i = 0; i < S; i++) for (int y = Y0 + 1; y < Y0 + H; y++) {
            q.set(bx + i, y, bz, pick(theme.walls));
            q.set(bx + i, y, bz + S - 1, pick(theme.walls));
            q.set(bx, y, bz + i, pick(theme.walls));
            q.set(bx + S - 1, y, bz + i, pick(theme.walls));
        }
        // проходы
        for (int d = -1; d <= 1; d++) for (int y = Y0 + 1; y <= Y0 + 3; y++) {
            if (linked(cx, cz, cx + 1, cz)) q.set(bx + S - 1, y, bz + 6 + d, Material.AIR);
            if (linked(cx, cz, cx - 1, cz)) q.set(bx, y, bz + 6 + d, Material.AIR);
            if (linked(cx, cz, cx, cz + 1)) q.set(bx + 6 + d, y, bz + S - 1, Material.AIR);
            if (linked(cx, cz, cx, cz - 1)) q.set(bx + 6 + d, y, bz, Material.AIR);
        }
        q.set(bx + 6, Y0 + H, bz + 6, theme.ceilingLight);
        for (int[] c : new int[][]{{2, 2}, {10, 2}, {2, 10}, {10, 10}}) q.set(bx + c[0], Y0 + 1, bz + c[1], theme.lamp);
    }

    /** Двери босса, головоломка, сундуки, плиты — после основной постройки. */
    private void decorate() {
        // решётка на входе к боссу (в обеих стенах)
        int bx = bx(puzzleX), bz = bz(puzzleZ);
        for (int d = -1; d <= 1; d++) for (int y = Y0 + 1; y <= Y0 + 3; y++) {
            for (Block b : bossDoorBlocks(bx, bz, d, y)) b.setType(Material.IRON_BARS, true);
        }
        buildPuzzle();
        for (int cx = 0; cx < N; cx++) for (int cz = 0; cz < N; cz++) {
            int x = bx(cx), z = bz(cz);
            switch (roles[cx][cz]) {
                case TREASURE -> {
                    Block b = world.getBlockAt(x + 6, Y0 + 1, z + 6);
                    b.setType(Material.CHEST, false);
                    if (b.getBlockData() instanceof Directional dd) { dd.setFacing(BlockFace.SOUTH); b.setBlockData(dd, false); }
                    chests.put(b.getLocation(), new HashSet<>());
                }
                case TRAP -> {
                    for (int i = 0; i < 9; i++) {
                        Block b = world.getBlockAt(x + 2 + rnd.nextInt(9), Y0 + 1, z + 2 + rnd.nextInt(9));
                        if (b.getType() != Material.AIR) continue;
                        b.setType(Material.STONE_PRESSURE_PLATE, false);
                        plates.put(b.getLocation(), 0L);
                    }
                }
                case START -> {
                    Block s = world.getBlockAt(x + 1, Y0 + 2, z + 4);
                    sign(s, BlockFace.EAST, "<gold>✦ Подземелье ✦", "<yellow>" + theme.label, "<gray>Найди головоломку,", "<gray>победи босса!");
                }
                default -> {}
            }
        }
    }

    private List<Block> bossDoorBlocks(int bx, int bz, int d, int y) {
        List<Block> out = new ArrayList<>();
        switch (bossDoorSide) {
            case EAST -> { out.add(world.getBlockAt(bx + S - 1, y, bz + 6 + d)); out.add(world.getBlockAt(bx + S, y, bz + 6 + d)); }
            case WEST -> { out.add(world.getBlockAt(bx, y, bz + 6 + d)); out.add(world.getBlockAt(bx - 1, y, bz + 6 + d)); }
            case SOUTH -> { out.add(world.getBlockAt(bx + 6 + d, y, bz + S - 1)); out.add(world.getBlockAt(bx + 6 + d, y, bz + S)); }
            default -> { out.add(world.getBlockAt(bx + 6 + d, y, bz)); out.add(world.getBlockAt(bx + 6 + d, y, bz - 1)); }
        }
        return out;
    }

    public void openBossDoor() {
        int bx = bx(puzzleX), bz = bz(puzzleZ);
        for (int d = -1; d <= 1; d++) for (int y = Y0 + 1; y <= Y0 + 3; y++) for (Block b : bossDoorBlocks(bx, bz, d, y)) b.setType(Material.AIR, false);
        world.playSound(center(puzzleX, puzzleZ), org.bukkit.Sound.BLOCK_IRON_DOOR_OPEN, 2f, 0.6f);
    }

    private void buildPuzzle() {
        int bx = bx(puzzleX), bz = bz(puzzleZ);
        // стена для кнопок — противоположная двери босса (там точно нет прохода к боссу)
        BlockFace wall = bossDoorSide.getOppositeFace();
        List<Integer> order = new ArrayList<>(List.of(0, 1, 2, 3));
        Collections.shuffle(order, rnd);
        List<Integer> positions = new ArrayList<>(List.of(0, 1, 2, 3));
        Collections.shuffle(positions, rnd);
        int[] offs = {2, 4, 8, 10}; // не попадаем в проход (5..7)
        for (int i = 0; i < 4; i++) {
            int colour = positions.get(i);
            int o = offs[i];
            int y = Y0 + 2;
            Block woolB, btn;
            BlockFace facing;
            switch (wall) {
                case NORTH -> { woolB = world.getBlockAt(bx + o, y, bz); btn = world.getBlockAt(bx + o, y, bz + 1); facing = BlockFace.SOUTH; }
                case SOUTH -> { woolB = world.getBlockAt(bx + o, y, bz + S - 1); btn = world.getBlockAt(bx + o, y, bz + S - 2); facing = BlockFace.NORTH; }
                case WEST -> { woolB = world.getBlockAt(bx, y, bz + o); btn = world.getBlockAt(bx + 1, y, bz + o); facing = BlockFace.EAST; }
                default -> { woolB = world.getBlockAt(bx + S - 1, y, bz + o); btn = world.getBlockAt(bx + S - 2, y, bz + o); facing = BlockFace.WEST; }
            }
            woolB.setType(WOOL[colour], false);
            BlockData bd = Material.STONE_BUTTON.createBlockData();
            if (bd instanceof Switch sw) {
                sw.setAttachedFace(FaceAttachable.AttachedFace.WALL);
                sw.setFacing(facing);
            }
            btn.setBlockData(bd, false);
            puzzleButtons.put(btn.getLocation(), colour);
        }
        puzzleOrder = order.stream().mapToInt(Integer::intValue).toArray();
        // табличка с порядком — на соседней стене
        BlockFace side = wall == BlockFace.NORTH || wall == BlockFace.SOUTH ? BlockFace.WEST : BlockFace.NORTH;
        Block s = side == BlockFace.WEST ? world.getBlockAt(bx + 1, Y0 + 2, bz + 3) : world.getBlockAt(bx + 3, Y0 + 2, bz + 1);
        StringBuilder squares = new StringBuilder();
        for (int i = 0; i < 4; i++) squares.append(i > 0 ? "<dark_gray>→</dark_gray>" : "").append(SQUARES[puzzleOrder[i]]);
        sign(s, side.getOppositeFace(), "<gold>Нажми кнопки", "<gold>по порядку:", squares.toString(), "<gray>Ошибка — больно!");
    }

    private void sign(Block b, BlockFace facing, String... lines) {
        b.setType(Material.OAK_WALL_SIGN, false);
        if (b.getBlockData() instanceof Directional d) { d.setFacing(facing); b.setBlockData(d, false); }
        if (b.getState() instanceof Sign sign) {
            for (int i = 0; i < lines.length && i < 4; i++) sign.getSide(Side.FRONT).line(i, net.kryvanta.survival.core.Fmt.mm(lines[i]));
            sign.setWaxed(true);
            sign.update(true, false);
        }
    }

    /** Полная очистка объёма (после прохождения). */
    public void clear(Runnable done) {
        BlockQueue q = new BlockQueue(world);
        int size = N * S;
        q.box(x0 - 2, Y0 - 1, z0 - 2, x0 + size + 2, Y0 + H + 1, z0 + size + 2, Material.AIR);
        q.run(5000, done);
    }

    public String key(int x, int z) { return x + "," + z; }
}

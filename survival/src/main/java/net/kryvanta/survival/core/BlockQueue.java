package net.kryvanta.survival.core;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayDeque;
import java.util.Deque;

/** Постановка большого количества блоков порциями, чтобы не было лагов. */
public final class BlockQueue {
    private record Op(int x, int y, int z, BlockData data) {}

    private final World world;
    private final Deque<Op> ops = new ArrayDeque<>();
    private BukkitTask task;

    public BlockQueue(World world) { this.world = world; }

    public BlockQueue set(int x, int y, int z, Material m) { ops.add(new Op(x, y, z, m.createBlockData())); return this; }

    public BlockQueue set(int x, int y, int z, BlockData d) { ops.add(new Op(x, y, z, d)); return this; }

    public BlockQueue box(int x1, int y1, int z1, int x2, int y2, int z2, Material m) {
        BlockData d = m.createBlockData();
        for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++)
            for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++)
                for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++) ops.add(new Op(x, y, z, d));
        return this;
    }

    public int size() { return ops.size(); }

    /** Запустить; perTick — сколько блоков за тик. */
    public void run(int perTick, Runnable done) {
        task = KS.timer(1, 1, () -> {
            int n = 0;
            while (n++ < perTick && !ops.isEmpty()) {
                Op o = ops.poll();
                world.getBlockAt(o.x, o.y, o.z).setBlockData(o.data, false);
            }
            if (ops.isEmpty()) {
                task.cancel();
                if (done != null) done.run();
            }
        });
    }

    /** Выполнить сразу (для маленьких объёмов). */
    public void runNow() {
        while (!ops.isEmpty()) {
            Op o = ops.poll();
            world.getBlockAt(o.x, o.y, o.z).setBlockData(o.data, false);
        }
    }
}

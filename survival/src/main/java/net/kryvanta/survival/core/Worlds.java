package net.kryvanta.survival.core;

import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.generator.ChunkGenerator;
import org.jetbrains.annotations.NotNull;

import java.util.Random;

/**
 * Отдельные «пустые» миры для событий и подземелий. В них ничего не генерируется,
 * поэтому постройки и территории игроков в основном мире никогда не затрагиваются.
 */
public final class Worlds {
    private Worlds() {}

    public static final class VoidGenerator extends ChunkGenerator {
        @Override
        public Location getFixedSpawnLocation(@NotNull World world, @NotNull Random random) {
            return new Location(world, 0.5, 65, 0.5);
        }
    }

    @SuppressWarnings("removal")
    private static <T> void rule(World w, GameRule<T> r, T v) {
        try { w.setGameRule(r, v); } catch (Throwable ignored) {}
    }

    @SuppressWarnings("removal")
    public static World ensure(String name, boolean night) {
        World w = Bukkit.getWorld(name);
        if (w == null) {
            WorldCreator wc = new WorldCreator(name).generator(new VoidGenerator()).generateStructures(false)
                    .environment(World.Environment.NORMAL);
            w = Bukkit.createWorld(wc);
        }
        if (w == null) return null;
        rule(w, GameRule.DO_DAYLIGHT_CYCLE, false);
        rule(w, GameRule.DO_WEATHER_CYCLE, false);
        rule(w, GameRule.DO_MOB_SPAWNING, false);
        rule(w, GameRule.KEEP_INVENTORY, true);
        rule(w, GameRule.MOB_GRIEFING, false);
        rule(w, GameRule.DO_FIRE_TICK, false);
        rule(w, GameRule.ANNOUNCE_ADVANCEMENTS, false);
        rule(w, GameRule.DO_TRADER_SPAWNING, false);
        rule(w, GameRule.DO_PATROL_SPAWNING, false);
        rule(w, GameRule.DO_INSOMNIA, false);
        w.setDifficulty(Difficulty.NORMAL);
        w.setTime(night ? 18000 : 6000);
        w.setStorm(false);
        w.setThundering(false);
        w.setAutoSave(true);
        return w;
    }
}

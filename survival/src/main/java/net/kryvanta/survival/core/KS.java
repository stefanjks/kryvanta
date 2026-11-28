package net.kryvanta.survival.core;

import net.kryvanta.survival.KSPlugin;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

/** Небольшие общие помощники: основной поток, звуки, ключи PDC. */
public final class KS {
    private KS() {}

    private static KSPlugin plugin;

    public static void init(KSPlugin p) { plugin = p; }

    public static KSPlugin plugin() { return plugin; }

    public static void main(Runnable r) {
        if (plugin == null) { r.run(); return; }
        if (Bukkit.isPrimaryThread()) r.run();
        else if (plugin.isEnabled()) Bukkit.getScheduler().runTask(plugin, r);
    }

    public static BukkitTask later(long ticks, Runnable r) {
        return Bukkit.getScheduler().runTaskLater(plugin, r, ticks);
    }

    public static BukkitTask timer(long delay, long period, Runnable r) {
        return Bukkit.getScheduler().runTaskTimer(plugin, r, delay, period);
    }

    public static NamespacedKey key(String k) { return new NamespacedKey(plugin, k); }

    public static void sound(Player p, String key, float volume, float pitch) {
        p.playSound(Sound.sound(Key.key(key), Sound.Source.MASTER, volume, pitch));
    }

    public static void click(Player p) { sound(p, "minecraft:ui.button.click", 0.6f, 1.2f); }
    public static void success(Player p) { sound(p, "minecraft:entity.player.levelup", 0.7f, 1.4f); }
    public static void deny(Player p) { sound(p, "minecraft:entity.villager.no", 0.7f, 1f); }
    public static void coin(Player p) { sound(p, "minecraft:entity.experience_orb.pickup", 0.8f, 1.1f); }
}

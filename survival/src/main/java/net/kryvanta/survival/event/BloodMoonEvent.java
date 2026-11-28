package net.kryvanta.survival.event;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Fmt;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDeathEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/** Кровавая луна: ночью рядом с игроками появляются усиленные «кровавые» мобы. Взрывы не ломают блоки. */
public final class BloodMoonEvent extends GameEvent {
    private static final EntityType[] MOBS = {EntityType.ZOMBIE, EntityType.ZOMBIE, EntityType.SKELETON, EntityType.SPIDER, EntityType.HUSK, EntityType.CREEPER};
    private final Random rnd = new Random();
    private int ticks;

    public BloodMoonEvent(KSPlugin plugin, EventManager mgr) { super(plugin, mgr, EventType.BLOOD_MOON); }

    private World main() { return Bukkit.getWorld(plugin.getConfig().getString("worlds.main", "world")); }

    @Override
    public boolean canStart(StringBuilder reason) {
        World w = main();
        if (w == null) { reason.append("нет основного мира"); return false; }
        long t = w.getTime();
        if (t < 13000 || t > 22000) { reason.append("сейчас не ночь"); return false; }
        return true;
    }

    @Override
    public boolean start() {
        endsAt = System.currentTimeMillis() + cfg().getLong("max-minutes", 11) * 60_000L;
        bar = BossBar.bossBar(Fmt.mm(Fmt.RED + "🌑 Кровавая луна"), 1f, BossBar.Color.RED, BossBar.Overlay.NOTCHED_10);
        for (Player p : main().getPlayers()) showBar(p);
        broadcast(Fmt.RED + "🌑 Восходит кровавая луна! " + Fmt.GRAY + "Мобы сильнее и их больше. Убивай кровавых мобов до рассвета — получишь награду.");
        mgr.announceTitle(Fmt.RED + "🌑 Кровавая луна", Fmt.GRAY + "Продержись до рассвета", main().getPlayers());
        main().playSound(main().getSpawnLocation(), org.bukkit.Sound.AMBIENT_CAVE, 1f, 0.5f);
        for (Player p : main().getPlayers()) p.playSound(p.getLocation(), org.bukkit.Sound.ENTITY_WITHER_SPAWN, 0.4f, 0.6f);
        return true;
    }

    @Override
    public void tick() {
        World w = main();
        if (w == null) { finish(false); return; }
        long t = w.getTime();
        if (t >= 23000 || t < 12500) { finish(true); return; }
        ticks++;
        float prog = (float) Math.max(0, Math.min(1, (23000 - t) / 10000.0));
        bar.progress(prog);
        bar.name(Fmt.mm(Fmt.RED + "🌑 Кровавая луна " + Fmt.GRAY + "• убито кровавых мобов: " + Fmt.LIGHT + totalKills()));
        for (Player p : w.getPlayers()) showBar(p);
        int every = cfg().getInt("spawn-every-seconds", 15);
        if (ticks % every != 0) return;
        int perPlayer = cfg().getInt("mobs-per-wave", 2), cap = cfg().getInt("max-alive-per-player", 8);
        spawned.removeIf(e -> !e.isValid());
        for (Player p : w.getPlayers()) {
            if (p.getGameMode() != GameMode.SURVIVAL || plugin.activity().isAfk(p)) continue;
            if (plugin.settlements().at(p.getLocation()) != null && !cfg().getBoolean("spawn-in-settlements", false)) continue;
            int near = 0;
            for (Entity e : p.getNearbyEntities(32, 16, 32)) if (isEventEntity(e)) near++;
            for (int i = 0; i < perPlayer && near < cap; i++) {
                Location l = spot(p);
                if (l == null) continue;
                spawnMob(l);
                near++;
            }
        }
    }

    private long totalKills() {
        long n = 0;
        for (long v : scores.values()) n += v;
        return n;
    }

    private Location spot(Player p) {
        World w = p.getWorld();
        for (int i = 0; i < 6; i++) {
            double ang = rnd.nextDouble() * Math.PI * 2, r = 14 + rnd.nextDouble() * 12;
            int x = (int) (p.getLocation().getX() + Math.cos(ang) * r), z = (int) (p.getLocation().getZ() + Math.sin(ang) * r);
            Block top = w.getHighestBlockAt(x, z);
            if (Math.abs(top.getY() - p.getLocation().getY()) > 10 || top.isLiquid()) continue;
            Location l = top.getLocation().add(0.5, 1, 0.5);
            if (plugin.settlements().at(l) != null) continue;
            return l;
        }
        return null;
    }

    private void spawnMob(Location l) {
        EntityType t = MOBS[rnd.nextInt(MOBS.length)];
        Entity e = l.getWorld().spawnEntity(l, t);
        if (!(e instanceof LivingEntity le)) { e.remove(); return; }
        tag(le);
        double hpMul = cfg().getDouble("health-multiplier", 1.5), dmgMul = cfg().getDouble("damage-multiplier", 1.25);
        AttributeInstance hp = le.getAttribute(Attribute.MAX_HEALTH);
        if (hp != null) { hp.setBaseValue(hp.getBaseValue() * hpMul); le.setHealth(hp.getBaseValue()); }
        AttributeInstance dmg = le.getAttribute(Attribute.ATTACK_DAMAGE);
        if (dmg != null) dmg.setBaseValue(dmg.getBaseValue() * dmgMul);
        le.customName(Fmt.mm(Fmt.RED + "Кровавый " + (t == EntityType.CREEPER ? "крипер" : t == EntityType.SKELETON ? "скелет" : t == EntityType.SPIDER ? "паук" : "зомби")));
        le.setCustomNameVisible(false);
        if (le instanceof Mob mob) {
            Player target = null;
            double best = Double.MAX_VALUE;
            for (Player p : l.getWorld().getPlayers()) {
                double d = p.getLocation().distanceSquared(l);
                if (d < best && p.getGameMode() == GameMode.SURVIVAL) { best = d; target = p; }
            }
            if (target != null) mob.setTarget(target);
        }
        l.getWorld().spawnParticle(org.bukkit.Particle.DUST, l.clone().add(0, 1, 0), 20, 0.4, 0.8, 0.4,
                new org.bukkit.Particle.DustOptions(org.bukkit.Color.fromRGB(170, 0, 0), 1.5f));
    }

    @Override
    public void onMobDeath(EntityDeathEvent e, Player killer) {
        if (killer == null) return;
        score(killer, 1);
        if (rnd.nextDouble() < cfg().getDouble("bonus-drop-chance", 0.15)) {
            e.getDrops().add(new org.bukkit.inventory.ItemStack(rnd.nextDouble() < 0.2 ? org.bukkit.Material.DIAMOND : org.bukkit.Material.GOLD_INGOT));
        }
        killer.sendActionBar(Fmt.mm(Fmt.RED + "🌑 +1 " + Fmt.GRAY + "• твоих убийств: " + Fmt.LIGHT + scores.get(killer.getUniqueId())));
    }

    @Override
    public void finish(boolean success) {
        if (!running) return;
        running = false;
        long min = cfg().getLong("min-kills", 3), base = cfg().getLong("reward-base", 60), per = cfg().getLong("reward-per-kill", 8), cap = cfg().getLong("reward-cap", 320);
        Map<UUID, Long> rewards = new HashMap<>();
        List<Map.Entry<UUID, Long>> sorted = new ArrayList<>(scores.entrySet());
        sorted.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        long[] top = {cfg().getLong("top-bonus.1", 200), cfg().getLong("top-bonus.2", 120), cfg().getLong("top-bonus.3", 80)};
        for (int i = 0; i < sorted.size(); i++) {
            Map.Entry<UUID, Long> e = sorted.get(i);
            if (e.getValue() < min) continue;
            long r = Math.min(cap, base + per * e.getValue()) + (i < 3 ? top[i] : 0);
            rewards.put(e.getKey(), r);
        }
        for (Entity e : spawned) {
            if (e.isValid()) {
                e.getWorld().spawnParticle(org.bukkit.Particle.SMOKE, e.getLocation().add(0, 1, 0), 10, 0.3, 0.5, 0.3, 0.02);
                e.remove();
            }
        }
        spawned.clear();
        StringBuilder sb = new StringBuilder(Fmt.GOLD + "☀ Рассвет! Кровавая луна закончилась. ");
        if (!sorted.isEmpty()) {
            sb.append(Fmt.GRAY).append("Лучшие охотники: ");
            for (int i = 0; i < Math.min(3, sorted.size()); i++) {
                if (i > 0) sb.append(Fmt.GRAY).append(", ");
                sb.append(Fmt.LIGHT).append(Fmt.esc(names.getOrDefault(sorted.get(i).getKey(), "?"))).append(Fmt.GRAY).append(" (").append(sorted.get(i).getValue()).append(")");
            }
        }
        broadcast(sb.toString());
        mgr.complete(this, success && !rewards.isEmpty(), rewards, Map.of());
    }

    @Override
    public String status() { return "убито кровавых мобов: " + totalKills(); }
}

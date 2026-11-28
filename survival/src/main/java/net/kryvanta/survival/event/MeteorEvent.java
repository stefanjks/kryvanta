package net.kryvanta.survival.event;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.core.PlayerState;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Метеорит в основном мире. Метеорит — это только «дисплей»-сущности (визуальные блоки),
 * ландшафт и постройки не меняются. Игроки разбивают его киркой (клик по метеориту).
 */
public final class MeteorEvent extends GameEvent {
    private final Random rnd = new Random();
    private Location impact;
    private Interaction hitbox;
    private TextDisplay label;
    private BlockDisplay falling;
    private BukkitTask fallTask;
    private int hp, maxHp;
    private boolean landed;
    private final Map<UUID, Long> lastHit = new HashMap<>();

    public MeteorEvent(KSPlugin plugin, EventManager mgr) { super(plugin, mgr, EventType.METEOR); }

    private World main() { return Bukkit.getWorld(plugin.getConfig().getString("worlds.main", "world")); }

    private List<Player> candidates() {
        List<Player> out = new ArrayList<>();
        World w = main();
        if (w == null) return out;
        for (Player p : w.getPlayers()) if (p.getGameMode() == GameMode.SURVIVAL && !plugin.activity().isAfk(p)) out.add(p);
        return out;
    }

    @Override
    public boolean canStart(StringBuilder reason) {
        if (main() == null) { reason.append("нет основного мира"); return false; }
        if (candidates().isEmpty()) { reason.append("в основном мире нет активных игроков"); return false; }
        return true;
    }

    @Override
    public boolean start() {
        List<Player> cand = candidates();
        Player near = cand.get(rnd.nextInt(cand.size()));
        impact = findSpot(near);
        if (impact == null) return false;
        int players = main().getPlayers().size();
        maxHp = hp = (int) Math.min(cfg().getInt("max-hp", 220), cfg().getInt("base-hp", 45) + (long) cfg().getInt("hp-per-player", 15) * players);
        endsAt = System.currentTimeMillis() + cfg().getLong("duration-minutes", 15) * 60_000L;
        bar = BossBar.bossBar(Fmt.mm(Fmt.GOLD + "☄ Метеорит падает…"), 1f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
        for (Player p : main().getPlayers()) showBar(p);
        double dist = Math.sqrt(Math.pow(impact.getX() - near.getLocation().getX(), 2) + Math.pow(impact.getZ() - near.getLocation().getZ(), 2));
        String dir = compass(near.getLocation(), impact);
        broadcast(Fmt.GOLD + "☄️ С неба падает метеорит! " + Fmt.GRAY + "Он упадёт недалеко от " + Fmt.LIGHT + Fmt.esc(near.getName())
                + Fmt.GRAY + " — на " + Fmt.LIGHT + dir + Fmt.GRAY + ", примерно в " + Fmt.LIGHT + (Math.round(dist / 10) * 10) + " блоках. Возьми кирку и разбей его!");
        mgr.announceTitle(Fmt.GOLD + "☄️ Метеорит!", Fmt.GRAY + "Ищи его " + dir + " от " + Fmt.esc(near.getName()), main().getPlayers());
        // держим чанк загруженным, пока идёт событие (иначе метеорит пропадёт, если рядом никого нет)
        impact.getChunk().addPluginChunkTicket(plugin);
        spawnFalling();
        return true;
    }

    private void releaseChunk() {
        if (impact != null) {
            try { impact.getChunk().removePluginChunkTicket(plugin); } catch (Throwable ignored) {}
        }
    }

    private Location findSpot(Player near) {
        World w = near.getWorld();
        double spawnR = plugin.getConfig().getDouble("settlements.spawn-protection-radius", 200);
        for (int i = 0; i < 25; i++) {
            double ang = rnd.nextDouble() * Math.PI * 2;
            double r = cfg().getInt("min-distance", 70) + rnd.nextDouble() * (cfg().getInt("max-distance", 150) - cfg().getInt("min-distance", 70));
            int x = (int) (near.getLocation().getX() + Math.cos(ang) * r), z = (int) (near.getLocation().getZ() + Math.sin(ang) * r);
            Location spawn = w.getSpawnLocation();
            if (Math.abs(spawn.getX() - x) < spawnR && Math.abs(spawn.getZ() - z) < spawnR) continue;
            Location test = new Location(w, x, 64, z);
            if (plugin.settlements().at(test) != null) continue;
            Block top = w.getHighestBlockAt(x, z);
            if (top.getType().isAir() || top.isLiquid() || Tag.LEAVES.isTagged(top.getType()) || top.getY() <= w.getMinHeight()) continue;
            return top.getLocation().add(0.5, 1, 0.5);
        }
        return null;
    }

    private static String compass(Location from, Location to) {
        double dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        double ang = Math.toDegrees(Math.atan2(dx, -dz));
        if (ang < 0) ang += 360;
        String[] n = {"север", "северо-восток", "восток", "юго-восток", "юг", "юго-запад", "запад", "северо-запад"};
        return n[(int) Math.round(ang / 45) % 8];
    }

    private void spawnFalling() {
        World w = impact.getWorld();
        Location startLoc = impact.clone().add(0, 70, 0);
        falling = tag(w.spawn(startLoc, BlockDisplay.class, d -> {
            d.setBlock(Material.MAGMA_BLOCK.createBlockData());
            d.setTransformation(new Transformation(new Vector3f(-1.5f, 0, -1.5f), new AxisAngle4f(), new Vector3f(3, 3, 3), new AxisAngle4f()));
            d.setBrightness(new Display.Brightness(15, 15));
        }));
        final int ticks = 60;
        final int[] t = {0};
        fallTask = KS.timer(1, 1, () -> {
            if (!running && t[0] > 0) { fallTask.cancel(); return; }
            t[0]++;
            double y = startLoc.getY() - (70.0 * t[0] / ticks);
            Location l = impact.clone();
            l.setY(y);
            if (falling.isValid()) falling.teleport(l);
            w.spawnParticle(Particle.FLAME, l.clone().add(0, 1.5, 0), 20, 0.8, 0.8, 0.8, 0.02);
            w.spawnParticle(Particle.LARGE_SMOKE, l.clone().add(0, 2.5, 0), 8, 0.6, 0.6, 0.6, 0.01);
            if (t[0] >= ticks) {
                fallTask.cancel();
                land();
            }
        });
    }

    private void land() {
        World w = impact.getWorld();
        if (falling != null && falling.isValid()) falling.remove();
        w.spawnParticle(Particle.EXPLOSION_EMITTER, impact, 2);
        w.spawnParticle(Particle.LAVA, impact, 40, 2, 1, 2);
        w.playSound(impact, org.bukkit.Sound.ENTITY_GENERIC_EXPLODE, 4f, 0.6f);
        Material[] parts = {Material.MAGMA_BLOCK, Material.BLACKSTONE, Material.OBSIDIAN, Material.GILDED_BLACKSTONE, Material.ANCIENT_DEBRIS};
        tag(w.spawn(impact, BlockDisplay.class, d -> {
            d.setBlock(Material.MAGMA_BLOCK.createBlockData());
            d.setTransformation(new Transformation(new Vector3f(-1.1f, 0, -1.1f), new AxisAngle4f(0.3f, 0, 1, 0), new Vector3f(2.2f, 2.2f, 2.2f), new AxisAngle4f()));
            d.setBrightness(new Display.Brightness(15, 15));
        }));
        for (int i = 0; i < 7; i++) {
            Material m = parts[rnd.nextInt(parts.length)];
            float s = 0.6f + rnd.nextFloat() * 0.6f;
            float ox = (rnd.nextFloat() - 0.5f) * 3f, oz = (rnd.nextFloat() - 0.5f) * 3f, oy = rnd.nextFloat() * 1.2f;
            tag(w.spawn(impact, BlockDisplay.class, d -> {
                d.setBlock(m.createBlockData());
                d.setTransformation(new Transformation(new Vector3f(ox, oy, oz), new AxisAngle4f(rnd.nextFloat() * 3, 0, 1, 0), new Vector3f(s, s, s), new AxisAngle4f()));
            }));
        }
        hitbox = tag(w.spawn(impact.clone().add(0, 0, 0), Interaction.class, i -> {
            i.setInteractionWidth(3.2f);
            i.setInteractionHeight(2.6f);
            i.setResponsive(true);
        }));
        label = tag(w.spawn(impact.clone().add(0, 3.3, 0), TextDisplay.class, td -> {
            td.setBillboard(Display.Billboard.CENTER);
            td.text(Fmt.mm(Fmt.GOLD + "☄ Метеорит\n" + Fmt.LIGHT + hp + " / " + maxHp));
        }));
        landed = true;
        updateBar();
    }

    private void updateBar() {
        if (bar == null) return;
        bar.name(Fmt.mm(Fmt.GOLD + "☄ Метеорит: " + Fmt.LIGHT + hp + "/" + maxHp + Fmt.GRAY + " • " + Fmt.duration(timeLeft())));
        bar.progress(Math.max(0f, Math.min(1f, (float) hp / Math.max(1, maxHp))));
        if (label != null && label.isValid()) label.text(Fmt.mm(Fmt.GOLD + "☄ Метеорит\n" + Fmt.LIGHT + hp + " / " + maxHp));
    }

    @Override
    public void tick() {
        if (!landed) return;
        updateBar();
        for (Player p : impact.getWorld().getPlayers()) showBar(p);
        impact.getWorld().spawnParticle(Particle.SMOKE, impact.clone().add(0, 2.2, 0), 6, 0.6, 0.4, 0.6, 0.01);
        // столб искр — видно издалека
        for (int y = 3; y < 40; y += 3) impact.getWorld().spawnParticle(Particle.END_ROD, impact.clone().add(0, y, 0), 1, 0.1, 0.4, 0.1, 0.01, null, true);
    }

    /** Удар по метеориту (ПКМ или ЛКМ по хитбоксу). */
    public void hit(Player p, org.bukkit.entity.Entity target) {
        if (!running || !landed || hitbox == null || !target.equals(hitbox)) return;
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (!Tag.ITEMS_PICKAXES.isTagged(hand.getType())) {
            p.sendActionBar(Fmt.mm(Fmt.RED + "Нужна кирка, чтобы разбить метеорит"));
            return;
        }
        long now = System.currentTimeMillis();
        Long last = lastHit.get(p.getUniqueId());
        if (last != null && now - last < 350) return;
        lastHit.put(p.getUniqueId(), now);
        hp--;
        score(p, 1);
        World w = impact.getWorld();
        w.spawnParticle(Particle.BLOCK, impact.clone().add(0, 1.2, 0), 12, 0.6, 0.6, 0.6, Material.MAGMA_BLOCK.createBlockData());
        w.playSound(impact, org.bukkit.Sound.BLOCK_ANCIENT_DEBRIS_BREAK, 1f, 0.8f + rnd.nextFloat() * 0.4f);
        p.sendActionBar(Fmt.mm(Fmt.GOLD + "☄ Удар! " + Fmt.GRAY + "Твой вклад: " + Fmt.LIGHT + scores.get(p.getUniqueId())));
        updateBar();
        if (hp <= 0) finish(true);
    }

    @Override
    public void finish(boolean success) {
        if (!running) return;
        running = false;
        if (fallTask != null) fallTask.cancel();
        Map<UUID, Long> rewards = new HashMap<>();
        Map<UUID, List<ItemStack>> items = new HashMap<>();
        long minHits = cfg().getLong("min-hits", 3);
        if (success) {
            impact.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, impact.clone().add(0, 1.5, 0), 80, 1.5, 1.5, 1.5, 0.3);
            impact.getWorld().playSound(impact, org.bukkit.Sound.BLOCK_AMETHYST_BLOCK_CHIME, 2f, 0.8f);
            long base = cfg().getLong("reward-base", 60), per = cfg().getLong("reward-per-hit", 6), cap = cfg().getLong("reward-cap", 400);
            for (Map.Entry<UUID, Long> e : scores.entrySet()) {
                if (e.getValue() < minHits) continue;
                rewards.put(e.getKey(), Math.min(cap, base + per * e.getValue()));
                List<ItemStack> loot = new ArrayList<>();
                double share = (double) e.getValue() / Math.max(1, maxHp);
                loot.add(new ItemStack(Material.IRON_INGOT, 4 + rnd.nextInt(6)));
                loot.add(new ItemStack(Material.GOLD_INGOT, 2 + rnd.nextInt(4)));
                int dia = (int) Math.min(5, 1 + Math.round(share * 8));
                loot.add(new ItemStack(Material.DIAMOND, dia));
                if (rnd.nextDouble() < 0.10 + share * 0.3) loot.add(new ItemStack(Material.NETHERITE_SCRAP, 1));
                items.put(e.getKey(), loot);
                Player p = Bukkit.getPlayer(e.getKey());
                if (p != null) {
                    PlayerState s = plugin.players().get(p);
                    s.meteors++;
                    s.dirty = true;
                }
            }
            broadcast(Fmt.GOLD + "☄️ Метеорит разбит! " + Fmt.GRAY + "Участников: " + Fmt.LIGHT + rewards.size() + Fmt.GRAY + ". Добыча роздана.");
        } else {
            broadcast(Fmt.GRAY + "☄️ Метеорит остыл и рассыпался в пыль…");
        }
        cleanupEntities();
        releaseChunk();
        mgr.complete(this, success, rewards, items);
    }

    @Override
    public void abort() {
        if (fallTask != null) fallTask.cancel();
        super.abort();
        releaseChunk();
    }

    @Override
    public String status() {
        return landed ? "прочность " + hp + "/" + maxHp + ", осталось " + Fmt.duration(timeLeft()) : "падает…";
    }
}

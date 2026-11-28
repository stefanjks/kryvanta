package net.kryvanta.survival.event;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.PlayerState;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.WitherSkeleton;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Мировой босс «Повелитель Пустоты» на арене в мире событий. Запас здоровья считается
 * плагином (чтобы босс был сильнее ванильного лимита и масштабировался от числа игроков).
 * Награда делится пропорционально нанесённому урону.
 */
public final class WorldBossEvent extends GameEvent {
    private enum Phase { GATHER, FIGHT }

    private final Random rnd = new Random();
    private Phase phase = Phase.GATHER;
    private long gatherEnds;
    private WitherSkeleton boss;
    private double hp, maxHp;
    private int abilityTimer;
    private final List<LivingEntity> minions = new ArrayList<>();

    public WorldBossEvent(KSPlugin plugin, EventManager mgr) { super(plugin, mgr, EventType.WORLD_BOSS); }

    @Override
    public boolean canStart(StringBuilder reason) {
        if (mgr.eventsWorld() == null) { reason.append("нет мира событий"); return false; }
        return true;
    }

    private Location center() { int[] c = Arenas.boss(plugin); return new Location(mgr.eventsWorld(), c[0] + 0.5, c[1], c[2] + 0.5); }

    @Override
    public boolean start() {
        long gather = cfg().getLong("gather-seconds", 90);
        gatherEnds = System.currentTimeMillis() + gather * 1000L;
        endsAt = gatherEnds + cfg().getLong("max-minutes", 12) * 60_000L;
        bar = BossBar.bossBar(Fmt.mm(Fmt.LIGHT + "👹 Повелитель Пустоты пробуждается…"), 1f, BossBar.Color.PURPLE, BossBar.Overlay.NOTCHED_20);
        broadcast(Fmt.LIGHT + "👹 Пробуждается мировой босс — " + Fmt.GOLD + "Повелитель Пустоты" + Fmt.LIGHT + "! " + Fmt.GRAY + "Сбор героев " + gather + " сек. "
                + Fmt.GREEN + "<click:run_command:'/events join'><hover:show_text:'Телепорт на арену босса'>[Сразиться]</hover></click>");
        for (Player p : Bukkit.getOnlinePlayers()) p.playSound(p.getLocation(), org.bukkit.Sound.ENTITY_WITHER_SPAWN, 0.5f, 0.8f);
        return true;
    }

    @Override
    public boolean joinable() { return running; }

    @Override
    public void join(Player p) {
        joined.add(p.getUniqueId());
        names.put(p.getUniqueId(), p.getName());
        double ang = rnd.nextDouble() * Math.PI * 2;
        Location l = center().add(Math.cos(ang) * 16, 0, Math.sin(ang) * 16);
        l.setDirection(center().toVector().subtract(l.toVector()));
        plugin.returns().teleport(p, l);
        showBar(p);
        p.sendMessage(Fmt.msg(Fmt.GOLD + "Ты на арене босса! " + Fmt.GRAY + "Награда — по нанесённому урону. Выйти: " + Fmt.LIGHT + "/events leave"));
    }

    @Override
    public void leave(Player p) { p.hideBossBar(bar); }

    private void spawnBoss() {
        World w = mgr.eventsWorld();
        int players = Math.max(1, onlineJoined().size());
        maxHp = hp = Math.min(cfg().getDouble("max-hp", 6000), cfg().getDouble("base-hp", 500) + cfg().getDouble("hp-per-player", 300) * players);
        boss = tag(w.spawn(center(), WitherSkeleton.class, b -> {
            b.customName(Fmt.mm(Fmt.LIGHT + "👹 " + Fmt.GOLD + "<b>Повелитель Пустоты</b>"));
            b.setCustomNameVisible(true);
            set(b, Attribute.MAX_HEALTH, 1024);
            b.setHealth(1024);
            set(b, Attribute.SCALE, cfg().getDouble("scale", 2.2));
            set(b, Attribute.ATTACK_DAMAGE, cfg().getDouble("damage", 6));
            set(b, Attribute.KNOCKBACK_RESISTANCE, 1);
            set(b, Attribute.MOVEMENT_SPEED, 0.3);
            set(b, Attribute.ARMOR, 10);
            set(b, Attribute.FOLLOW_RANGE, 48);
            EntityEquipment eq = b.getEquipment();
            if (eq != null) {
                eq.setItemInMainHand(new ItemStack(Material.NETHERITE_SWORD));
                eq.setHelmet(new ItemStack(Material.NETHERITE_HELMET));
                eq.setItemInMainHandDropChance(0);
                eq.setHelmetDropChance(0);
            }
            b.setRemoveWhenFarAway(false);
        }));
        w.strikeLightningEffect(center());
        w.spawnParticle(Particle.EXPLOSION_EMITTER, center(), 3);
        for (Player p : onlineJoined()) {
            p.showTitle(net.kyori.adventure.title.Title.title(Fmt.mm(Fmt.GOLD + "👹 Повелитель Пустоты"), Fmt.mm(Fmt.GRAY + "Здоровье: " + (int) maxHp)));
            p.playSound(p.getLocation(), org.bukkit.Sound.ENTITY_ENDER_DRAGON_GROWL, 1f, 0.7f);
        }
    }

    private static void set(LivingEntity e, Attribute a, double v) {
        AttributeInstance i = e.getAttribute(a);
        if (i != null) i.setBaseValue(v);
    }

    @Override
    public void tick() {
        for (Player p : onlineJoined()) showBar(p);
        long now = System.currentTimeMillis();
        if (phase == Phase.GATHER) {
            long left = gatherEnds - now;
            bar.name(Fmt.mm(Fmt.LIGHT + "👹 Сбор героев " + Fmt.GRAY + "• " + Math.max(0, left / 1000) + " сек. • героев: " + onlineJoined().size()));
            bar.progress(Math.max(0f, Math.min(1f, left / (cfg().getLong("gather-seconds", 90) * 1000f))));
            if (left <= 0) {
                if (onlineJoined().isEmpty()) {
                    broadcast(Fmt.GRAY + "👹 Никто не бросил вызов боссу — он снова уснул.");
                    finish(false);
                    return;
                }
                phase = Phase.FIGHT;
                spawnBoss();
            }
            return;
        }
        if (boss == null || !boss.isValid()) {
            if (hp > 0) { finish(false); }
            return;
        }
        if (onlineJoined().isEmpty()) {
            broadcast(Fmt.GRAY + "👹 Все герои покинули арену. Повелитель Пустоты победил.");
            finish(false);
            return;
        }
        // держим босса на арене
        if (boss.getLocation().distanceSquared(center()) > 21 * 21 || boss.getLocation().getY() < center().getY() - 3) boss.teleport(center());
        boss.setHealth(Math.max(1, 1024 * hp / maxHp));
        bar.progress((float) Math.max(0, Math.min(1, hp / maxHp)));
        bar.name(Fmt.mm(Fmt.GOLD + "👹 Повелитель Пустоты " + Fmt.LIGHT + (int) Math.ceil(hp) + Fmt.GRAY + " / " + (int) maxHp));
        Player target = nearest();
        if (target != null && boss.getTarget() == null) boss.setTarget(target);
        if (++abilityTimer >= cfg().getInt("ability-seconds", 8)) {
            abilityTimer = 0;
            ability();
        }
        minions.removeIf(m -> !m.isValid());
    }

    private Player nearest() {
        Player best = null;
        double bd = Double.MAX_VALUE;
        for (Player p : onlineJoined()) {
            if (p.isDead()) continue;
            double d = p.getLocation().distanceSquared(boss.getLocation());
            if (d < bd) { bd = d; best = p; }
        }
        return best;
    }

    private void ability() {
        World w = boss.getWorld();
        Location bl = boss.getLocation();
        int a = rnd.nextInt(4);
        switch (a) {
            case 0 -> { // призыв
                if (minions.size() >= 6) { ability(); return; }
                for (int i = 0; i < 3; i++) {
                    Location l = bl.clone().add(rnd.nextInt(7) - 3, 0, rnd.nextInt(7) - 3);
                    WitherSkeleton m = tag(w.spawn(l, WitherSkeleton.class, s -> s.customName(Fmt.mm(Fmt.GRAY + "Слуга Пустоты"))));
                    minions.add(m);
                    w.spawnParticle(Particle.SOUL_FIRE_FLAME, l.clone().add(0, 1, 0), 20, 0.3, 0.6, 0.3, 0.02);
                }
                say("Восстаньте, слуги!");
            }
            case 1 -> { // ударная волна
                w.spawnParticle(Particle.EXPLOSION, bl, 6, 3, 0.5, 3);
                w.playSound(bl, org.bukkit.Sound.ENTITY_GENERIC_EXPLODE, 2f, 0.6f);
                for (Player p : onlineJoined()) {
                    if (p.getLocation().distanceSquared(bl) > 9 * 9) continue;
                    Vector v = p.getLocation().toVector().subtract(bl.toVector()).setY(0);
                    if (v.lengthSquared() < 0.01) v = new Vector(1, 0, 0);
                    p.setVelocity(v.normalize().multiply(1.6).setY(0.7));
                    p.damage(cfg().getDouble("shockwave-damage", 5), boss);
                }
                say("Прочь!");
            }
            case 2 -> { // огненное кольцо
                for (int i = 0; i < 36; i++) {
                    double ang = i * Math.PI / 18;
                    w.spawnParticle(Particle.FLAME, bl.clone().add(Math.cos(ang) * 6, 0.3, Math.sin(ang) * 6), 3, 0.1, 0.1, 0.1, 0.01);
                }
                for (Player p : onlineJoined()) if (p.getLocation().distanceSquared(bl) <= 7 * 7) p.setFireTicks(80);
                say("Гори!");
            }
            default -> { // рывок к игроку
                List<Player> list = onlineJoined();
                if (list.isEmpty()) return;
                Player t = list.get(rnd.nextInt(list.size()));
                w.spawnParticle(Particle.PORTAL, bl, 60, 0.5, 1, 0.5);
                boss.teleport(t.getLocation().add(t.getLocation().getDirection().setY(0).normalize().multiply(-2)));
                t.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 60, 0));
                say("Я вижу тебя, " + Fmt.esc(t.getName()) + "…");
            }
        }
    }

    private void say(String text) {
        for (Player p : onlineJoined()) p.sendMessage(Fmt.mm(Fmt.LIGHT + "👹 Повелитель Пустоты: " + Fmt.GRAY + "<i>" + text + "</i>"));
    }

    @Override
    public void onDamage(EntityDamageByEntityEvent e, Player damager) {
        if (boss == null || !e.getEntity().equals(boss)) return;
        if (damager == null || !joined.contains(damager.getUniqueId())) { e.setCancelled(true); return; }
        double dmg = e.getFinalDamage();
        e.setDamage(0.0001);
        hp -= dmg;
        score(damager, Math.max(1, Math.round(dmg)));
        if (hp <= 0) {
            hp = 0;
            finish(true);
        }
    }

    @Override
    public void onMobDeath(EntityDeathEvent e, Player killer) {
        e.getDrops().clear();
        e.setDroppedExp(0);
        if (boss != null && e.getEntity().equals(boss) && hp > 0) {
            // босс погиб не от игроков (например, упал) — считаем, что он ушёл
            hp = 0;
        }
    }

    @Override
    public void finish(boolean success) {
        if (!running) return;
        running = false;
        Map<UUID, Long> rewards = new HashMap<>();
        Map<UUID, List<ItemStack>> items = new HashMap<>();
        if (success) {
            Location c = boss != null ? boss.getLocation() : center();
            c.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, c.clone().add(0, 2, 0), 150, 2, 2, 2, 0.4);
            c.getWorld().playSound(c, org.bukkit.Sound.UI_TOAST_CHALLENGE_COMPLETE, 2f, 1f);
            long total = 0;
            for (long v : scores.values()) total += v;
            int heroes = 0;
            for (UUID id : joined) if (scores.getOrDefault(id, 0L) > 0) heroes++;
            long pool = cfg().getLong("reward-pool-base", 2000) + cfg().getLong("reward-pool-per-player", 500) * heroes;
            long min = cfg().getLong("reward-min", 100);
            double minShare = cfg().getDouble("min-damage-share", 0.03);
            List<String> top = new ArrayList<>();
            List<Map.Entry<UUID, Long>> sorted = new ArrayList<>(scores.entrySet());
            sorted.sort((x, y) -> Long.compare(y.getValue(), x.getValue()));
            for (Map.Entry<UUID, Long> e : sorted) {
                double share = total == 0 ? 0 : (double) e.getValue() / total;
                if (share < minShare) continue;
                rewards.put(e.getKey(), Math.max(min, Math.round(pool * share)));
                List<ItemStack> loot = new ArrayList<>();
                loot.add(new ItemStack(Material.DIAMOND, 2 + (int) Math.round(share * 6)));
                loot.add(new ItemStack(Material.EXPERIENCE_BOTTLE, 8 + rnd.nextInt(8)));
                if (rnd.nextDouble() < 0.15 + share * 0.5) loot.add(new ItemStack(Material.NETHERITE_SCRAP, 1));
                if (rnd.nextDouble() < 0.05) loot.add(new ItemStack(Material.WITHER_SKELETON_SKULL, 1));
                items.put(e.getKey(), loot);
                Player p = Bukkit.getPlayer(e.getKey());
                if (p != null && share >= cfg().getDouble("achievement-share", 0.05)) {
                    PlayerState s = plugin.players().get(p);
                    s.bossKills++;
                    s.dirty = true;
                }
                if (top.size() < 3) top.add(Fmt.esc(names.getOrDefault(e.getKey(), "?")) + " (" + Math.round(share * 100) + "%)");
            }
            broadcast(Fmt.GOLD + "👹 Повелитель Пустоты повержен! " + Fmt.GRAY + "Лучшие герои: " + Fmt.LIGHT + String.join(Fmt.GRAY + ", " + Fmt.LIGHT, top));
            for (Player p : onlineJoined()) p.showTitle(net.kyori.adventure.title.Title.title(Fmt.mm(Fmt.GOLD + "Победа!"), Fmt.mm(Fmt.GRAY + "Мировой босс повержен")));
        } else if (phase == Phase.FIGHT) {
            broadcast(Fmt.GRAY + "👹 Повелитель Пустоты ускользнул… В следующий раз!");
        }
        cleanupEntities();
        minions.clear();
        mgr.complete(this, success, rewards, items);
    }

    @Override
    public String status() {
        return phase == Phase.GATHER ? "сбор героев, старт через " + Math.max(0, (gatherEnds - System.currentTimeMillis()) / 1000) + " сек."
                : "здоровье босса " + (int) Math.ceil(hp) + "/" + (int) maxHp;
    }
}

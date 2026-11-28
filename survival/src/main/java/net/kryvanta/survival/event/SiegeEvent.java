package net.kryvanta.survival.event;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Fmt;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/** Осада деревни на арене в мире событий: защитники против волн монстров. */
public final class SiegeEvent extends GameEvent {
    private enum Phase { GATHER, FIGHT }

    private static final EntityType[][] WAVES = {
            {EntityType.ZOMBIE, EntityType.ZOMBIE, EntityType.HUSK},
            {EntityType.ZOMBIE, EntityType.HUSK, EntityType.SKELETON, EntityType.SPIDER},
            {EntityType.VINDICATOR, EntityType.PILLAGER, EntityType.ZOMBIE, EntityType.HUSK},
            {EntityType.VINDICATOR, EntityType.PILLAGER, EntityType.WITCH, EntityType.SKELETON},
            {EntityType.RAVAGER, EntityType.EVOKER, EntityType.VINDICATOR, EntityType.PILLAGER}
    };

    private final Random rnd = new Random();
    private Phase phase = Phase.GATHER;
    private long gatherEnds;
    private int wave;
    private long nextWaveAt;
    private final List<LivingEntity> villagers = new ArrayList<>();
    private final List<LivingEntity> waveMobs = new ArrayList<>();
    private int villagersStart;

    public SiegeEvent(KSPlugin plugin, EventManager mgr) { super(plugin, mgr, EventType.SIEGE); }

    @Override
    public boolean canStart(StringBuilder reason) {
        if (mgr.eventsWorld() == null) { reason.append("нет мира событий"); return false; }
        return true;
    }

    private Location center() { int[] c = Arenas.siege(plugin); return new Location(mgr.eventsWorld(), c[0] + 0.5, c[1], c[2] + 0.5); }

    @Override
    public boolean start() {
        long gather = cfg().getLong("gather-seconds", 90);
        gatherEnds = System.currentTimeMillis() + gather * 1000L;
        endsAt = gatherEnds + cfg().getLong("max-minutes", 15) * 60_000L;
        bar = BossBar.bossBar(Fmt.mm(Fmt.GOLD + "🧟 Осада деревни: сбор защитников"), 1f, BossBar.Color.GREEN, BossBar.Overlay.PROGRESS);
        broadcast(Fmt.GOLD + "🧟 На деревню надвигается осада! " + Fmt.GRAY + "Через " + gather + " сек. начнутся волны монстров. "
                + Fmt.GREEN + "<click:run_command:'/events join'><hover:show_text:'Телепорт на арену'>[Присоединиться]</hover></click>");
        return true;
    }

    @Override
    public boolean joinable() { return running; }

    @Override
    public void join(Player p) {
        joined.add(p.getUniqueId());
        names.put(p.getUniqueId(), p.getName());
        Location l = center().add(rnd.nextInt(7) - 3, 0, rnd.nextInt(7) - 3);
        plugin.returns().teleport(p, l);
        showBar(p);
        p.sendMessage(Fmt.msg(Fmt.GOLD + "Ты защищаешь деревню! " + Fmt.GRAY + "Не дай монстрам убить всех жителей. Выйти: " + Fmt.LIGHT + "/events leave"));
    }

    @Override
    public void leave(Player p) {
        p.hideBossBar(bar);
    }

    private void spawnVillagers() {
        World w = mgr.eventsWorld();
        int n = cfg().getInt("villagers", 8);
        for (int i = 0; i < n; i++) {
            Location l = center().add(rnd.nextInt(11) - 5, 0, rnd.nextInt(11) - 5);
            Villager v = tag(w.spawn(l, Villager.class, vv -> {
                vv.customName(Fmt.mm(Fmt.LIGHT + "Житель деревни"));
                vv.setCustomNameVisible(false);
            }));
            villagers.add(v);
        }
        villagersStart = villagers.size();
    }

    private void spawnWave() {
        World w = mgr.eventsWorld();
        EntityType[] pool = WAVES[Math.min(wave, WAVES.length - 1)];
        int count = cfg().getInt("base-mobs", 4) + wave * 2 + onlineJoined().size() * cfg().getInt("mobs-per-player", 2);
        int r = 27;
        Location c = center();
        for (int i = 0; i < count; i++) {
            int side = rnd.nextInt(4);
            double off = rnd.nextInt(2 * r) - r;
            Location l = switch (side) {
                case 0 -> c.clone().add(off, 0, -r + 1);
                case 1 -> c.clone().add(off, 0, r - 1);
                case 2 -> c.clone().add(-r + 1, 0, off);
                default -> c.clone().add(r - 1, 0, off);
            };
            EntityType t = pool[rnd.nextInt(pool.length)];
            if (t == EntityType.RAVAGER && i > 0) t = EntityType.VINDICATOR; // один разоритель на волну
            Entity e = w.spawnEntity(l, t);
            if (!(e instanceof LivingEntity le)) { e.remove(); continue; }
            tag(le);
            AttributeInstance hp = le.getAttribute(Attribute.MAX_HEALTH);
            double mul = 1 + 0.12 * onlineJoined().size();
            if (hp != null) { hp.setBaseValue(hp.getBaseValue() * mul); le.setHealth(hp.getBaseValue()); }
            if (le instanceof Mob mob && !villagers.isEmpty()) mob.setTarget(villagers.get(rnd.nextInt(villagers.size())));
            waveMobs.add(le);
        }
        wave++;
        for (Player p : onlineJoined()) {
            p.showTitle(net.kyori.adventure.title.Title.title(Fmt.mm(Fmt.RED + "Волна " + wave + " / " + WAVES.length), Fmt.mm(Fmt.GRAY + "Монстров: " + count)));
            p.playSound(p.getLocation(), org.bukkit.Sound.EVENT_RAID_HORN, 1f, 1f);
        }
    }

    @Override
    public void tick() {
        long now = System.currentTimeMillis();
        for (Player p : onlineJoined()) showBar(p);
        if (phase == Phase.GATHER) {
            long left = gatherEnds - now;
            bar.name(Fmt.mm(Fmt.GOLD + "🧟 Осада: сбор защитников " + Fmt.GRAY + "• " + Math.max(0, left / 1000) + " сек. • защитников: " + onlineJoined().size()));
            bar.progress(Math.max(0f, Math.min(1f, left / (cfg().getLong("gather-seconds", 90) * 1000f))));
            if (left <= 0) {
                if (onlineJoined().isEmpty()) {
                    broadcast(Fmt.GRAY + "🧟 Никто не пришёл защищать деревню — осада отменена.");
                    finish(false);
                    return;
                }
                phase = Phase.FIGHT;
                spawnVillagers();
                nextWaveAt = now + 3000;
                bar.color(BossBar.Color.RED);
            }
            return;
        }
        villagers.removeIf(v -> !v.isValid() || v.isDead());
        waveMobs.removeIf(m -> !m.isValid() || m.isDead());
        if (villagers.isEmpty()) {
            broadcast(Fmt.RED + "🧟 Деревня пала… Все жители погибли.");
            finish(false);
            return;
        }
        if (onlineJoined().isEmpty()) {
            broadcast(Fmt.GRAY + "🧟 Все защитники покинули деревню — осада проиграна.");
            finish(false);
            return;
        }
        bar.name(Fmt.mm(Fmt.RED + "🧟 Волна " + Math.max(1, wave) + "/" + WAVES.length + Fmt.GRAY + " • монстров: " + Fmt.LIGHT + waveMobs.size()
                + Fmt.GRAY + " • жителей: " + Fmt.GREEN + villagers.size() + "/" + villagersStart));
        bar.progress(Math.max(0f, Math.min(1f, (float) villagers.size() / Math.max(1, villagersStart))));
        if (waveMobs.isEmpty()) {
            if (wave >= WAVES.length) { finish(true); return; }
            if (nextWaveAt == 0) {
                nextWaveAt = now + cfg().getLong("wave-pause-seconds", 10) * 1000L;
                for (Player p : onlineJoined()) p.sendMessage(Fmt.msg(Fmt.GREEN + "Волна отбита! " + Fmt.GRAY + "Следующая через " + cfg().getLong("wave-pause-seconds", 10) + " сек."));
            } else if (now >= nextWaveAt) {
                nextWaveAt = 0;
                spawnWave();
            }
        } else {
            // мобы не должны «застревать» без цели
            for (LivingEntity m : waveMobs) {
                if (m instanceof Mob mob && mob.getTarget() == null && !villagers.isEmpty()) mob.setTarget(villagers.get(rnd.nextInt(villagers.size())));
            }
        }
    }

    @Override
    public void onDamage(EntityDamageByEntityEvent e, Player damager) {
        if (damager != null && villagers.contains(e.getEntity())) e.setCancelled(true); // игроки не бьют жителей
    }

    @Override
    public void onMobDeath(EntityDeathEvent e, Player killer) {
        if (villagers.contains(e.getEntity())) {
            for (Player p : onlineJoined()) p.sendActionBar(Fmt.mm(Fmt.RED + "Житель погиб! Осталось: " + (villagers.size() - 1)));
            return;
        }
        e.getDrops().clear();
        e.setDroppedExp(Math.min(e.getDroppedExp(), 5));
        if (killer != null) score(killer, 1);
    }

    @Override
    public void finish(boolean success) {
        if (!running) return;
        running = false;
        Map<UUID, Long> rewards = new HashMap<>();
        Map<UUID, List<ItemStack>> items = new HashMap<>();
        if (success) {
            long base = cfg().getLong("reward-base", 150), per = cfg().getLong("reward-per-kill", 10), cap = cfg().getLong("reward-cap", 500);
            long bonus = cfg().getLong("reward-per-villager", 15) * villagers.size();
            java.util.Set<UUID> present = new java.util.HashSet<>();
            for (Player p : onlineJoined()) present.add(p.getUniqueId());
            for (UUID id : joined) {
                long kills = scores.getOrDefault(id, 0L);
                if (!present.contains(id) && kills == 0) continue; // зашёл и сразу ушёл — без награды
                rewards.put(id, Math.min(cap, base + per * kills) + bonus);
                List<ItemStack> loot = new ArrayList<>();
                loot.add(new ItemStack(Material.EMERALD, 3 + rnd.nextInt(5)));
                if (kills >= 5) loot.add(new ItemStack(Material.DIAMOND, 1 + rnd.nextInt(2)));
                items.put(id, loot);
            }
            broadcast(Fmt.GREEN + "🧟 Деревня спасена! " + Fmt.GRAY + "Выжило жителей: " + Fmt.LIGHT + villagers.size() + "/" + villagersStart + Fmt.GRAY + ". Награды выданы защитникам.");
            for (Player p : onlineJoined()) p.showTitle(net.kyori.adventure.title.Title.title(Fmt.mm(Fmt.GREEN + "Победа!"), Fmt.mm(Fmt.GRAY + "Деревня спасена")));
        }
        cleanupEntities();
        villagers.clear();
        waveMobs.clear();
        for (Player p : onlineJoined()) p.sendMessage(Fmt.msg(Fmt.GRAY + "Возвращение через " + plugin.getConfig().getLong("events.return-delay-seconds", 10) + " сек."));
        mgr.complete(this, success, rewards, items);
    }

    @Override
    public String status() {
        return phase == Phase.GATHER ? "сбор защитников, старт через " + Math.max(0, (gatherEnds - System.currentTimeMillis()) / 1000) + " сек."
                : "волна " + wave + "/" + WAVES.length + ", жителей " + villagers.size();
    }
}

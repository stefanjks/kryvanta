package net.kryvanta.survival.dungeon;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Db;
import net.kryvanta.survival.core.Eco;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.core.PlayerState;
import net.kryvanta.survival.core.Worlds;
import net.kryvanta.survival.quest.QuestType;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Секретные подземелья. Каждое прохождение — новый случайный лабиринт в отдельном мире
 * (основной мир не затрагивается). Ограничение повторов: перезарядка на игрока.
 */
public final class DungeonService {
    private record Loot(Material m, int min, int max, int weight) {}

    private final KSPlugin plugin;
    private final Random rnd = new Random();
    private World world;
    private final Map<Integer, DungeonInstance> bySlot = new HashMap<>();
    private final Map<UUID, DungeonInstance> byPlayer = new HashMap<>();
    private final Map<UUID, Set<UUID>> parties = new HashMap<>();
    private final Map<UUID, UUID> partyOf = new HashMap<>();
    private final Map<UUID, UUID> invites = new HashMap<>();
    private final Map<UUID, Long> inviteExpiry = new HashMap<>();
    private final Set<UUID> starting = new java.util.HashSet<>();
    private final List<Loot> loot = new ArrayList<>();

    public DungeonService(KSPlugin plugin) { this.plugin = plugin; }

    public void init() {
        loadLoot();
        if (!plugin.getConfig().getBoolean("dungeons.enabled", true)) return;
        world = Worlds.ensure(plugin.getConfig().getString("dungeons.world", "kryvanta_dungeons"), true);
        KS.timer(40, 10, this::tick);
    }

    private void loadLoot() {
        loot.clear();
        for (String line : plugin.getConfig().getStringList("dungeons.loot")) {
            String[] p = line.trim().split("\\s+");
            if (p.length < 3) continue;
            Material m = Material.matchMaterial(p[0]);
            if (m == null) continue;
            String[] r = p[1].split("-");
            try {
                int min = Integer.parseInt(r[0]), max = r.length > 1 ? Integer.parseInt(r[1]) : min;
                loot.add(new Loot(m, min, Math.max(min, max), Integer.parseInt(p[2])));
            } catch (NumberFormatException ignored) {}
        }
        if (loot.isEmpty()) loot.add(new Loot(Material.IRON_INGOT, 2, 6, 1));
    }

    public boolean isDungeonWorld(World w) { return world != null && world.equals(w); }

    public World world() { return world; }

    public DungeonInstance instanceOf(UUID id) { return byPlayer.get(id); }

    public int running() { return bySlot.size(); }

    private long cooldownMs() { return plugin.getConfig().getLong("dungeons.cooldown-hours", 12) * 3_600_000L; }

    public CompletableFuture<Long> cooldownLeft(UUID id) {
        final long cd = cooldownMs();
        return plugin.db().submit(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT MAX(started) FROM dungeon_runs WHERE uuid=?")) {
                ps.setString(1, id.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    long last = rs.next() ? rs.getLong(1) : 0;
                    return Math.max(0, last + cd - System.currentTimeMillis());
                }
            }
        });
    }

    // ------------------------------------------------------------------ группа

    public Set<UUID> party(UUID id) {
        UUID leader = partyOf.getOrDefault(id, id);
        Set<UUID> s = parties.get(leader);
        if (s == null) { s = new LinkedHashSet<>(); s.add(id); }
        return s;
    }

    public boolean isLeader(UUID id) { return !partyOf.containsKey(id) || partyOf.get(id).equals(id); }

    public void invite(Player leader, Player target) {
        if (!isLeader(leader.getUniqueId())) { leader.sendMessage(Fmt.msg(Fmt.RED + "Приглашать может только лидер группы.")); return; }
        if (target.equals(leader)) return;
        if (partyOf.containsKey(target.getUniqueId())) { leader.sendMessage(Fmt.msg(Fmt.RED + "Игрок уже в группе.")); return; }
        int max = plugin.getConfig().getInt("dungeons.max-party", 4);
        if (party(leader.getUniqueId()).size() >= max) { leader.sendMessage(Fmt.msg(Fmt.RED + "В группе максимум " + max + " игрока.")); return; }
        invites.put(target.getUniqueId(), leader.getUniqueId());
        inviteExpiry.put(target.getUniqueId(), System.currentTimeMillis() + 120_000L);
        leader.sendMessage(Fmt.msg(Fmt.GRAY + "Приглашение в подземелье отправлено " + Fmt.LIGHT + Fmt.esc(target.getName())));
        target.sendMessage(Fmt.msg(Fmt.LIGHT + Fmt.esc(leader.getName()) + Fmt.GRAY + " зовёт тебя в подземелье! "
                + Fmt.GREEN + "<click:run_command:'/dungeon accept'><hover:show_text:'Вступить в группу'>[Принять]</hover></click>"));
    }

    public void accept(Player p) {
        UUID leader = invites.remove(p.getUniqueId());
        Long exp = inviteExpiry.remove(p.getUniqueId());
        if (leader == null || exp == null || exp < System.currentTimeMillis()) { p.sendMessage(Fmt.msg(Fmt.RED + "Нет приглашений.")); return; }
        if (byPlayer.containsKey(leader)) { p.sendMessage(Fmt.msg(Fmt.RED + "Группа уже в подземелье.")); return; }
        Set<UUID> s = parties.computeIfAbsent(leader, k -> { Set<UUID> n = new LinkedHashSet<>(); n.add(leader); partyOf.put(leader, leader); return n; });
        if (s.size() >= plugin.getConfig().getInt("dungeons.max-party", 4)) { p.sendMessage(Fmt.msg(Fmt.RED + "Группа заполнена.")); return; }
        s.add(p.getUniqueId());
        partyOf.put(p.getUniqueId(), leader);
        for (UUID id : s) {
            Player m = Bukkit.getPlayer(id);
            if (m != null) m.sendMessage(Fmt.msg(Fmt.LIGHT + Fmt.esc(p.getName()) + Fmt.GRAY + " вступил в группу подземелья (" + s.size() + ")."));
        }
    }

    public void leaveParty(Player p) {
        UUID id = p.getUniqueId();
        UUID leader = partyOf.remove(id);
        if (leader == null) return;
        Set<UUID> s = parties.get(leader);
        if (s != null) {
            s.remove(id);
            if (leader.equals(id) || s.size() <= 1) {
                for (UUID m : s) partyOf.remove(m);
                parties.remove(leader);
            }
        }
        p.sendMessage(Fmt.msg(Fmt.GRAY + "Ты покинул группу подземелья."));
    }

    // ------------------------------------------------------------------ запуск

    public void start(Player leader) {
        if (world == null) { leader.sendMessage(Fmt.msg(Fmt.RED + "Подземелья отключены.")); return; }
        if (!isLeader(leader.getUniqueId())) { leader.sendMessage(Fmt.msg(Fmt.RED + "Начать может только лидер группы.")); return; }
        if (byPlayer.containsKey(leader.getUniqueId()) || !starting.add(leader.getUniqueId())) return;
        List<Player> members = new ArrayList<>();
        for (UUID id : party(leader.getUniqueId())) {
            Player m = Bukkit.getPlayer(id);
            if (m == null) continue;
            if (byPlayer.containsKey(id) || plugin.events().isEventsWorld(m.getWorld()) || m.getGameMode() != GameMode.SURVIVAL || m.isDead()) {
                leader.sendMessage(Fmt.msg(Fmt.RED + Fmt.esc(m.getName()) + " сейчас не может войти в подземелье."));
                starting.remove(leader.getUniqueId());
                return;
            }
            members.add(m);
        }
        int maxInst = plugin.getConfig().getInt("dungeons.max-instances", 6);
        int slot = -1;
        for (int i = 0; i < maxInst; i++) if (!bySlot.containsKey(i)) { slot = i; break; }
        if (slot < 0) { leader.sendMessage(Fmt.msg(Fmt.RED + "Все подземелья заняты, попробуй через пару минут.")); starting.remove(leader.getUniqueId()); return; }
        final int useSlot = slot;
        List<CompletableFuture<Long>> cds = new ArrayList<>();
        for (Player m : members) cds.add(cooldownLeft(m.getUniqueId()));
        CompletableFuture.allOf(cds.toArray(new CompletableFuture[0])).whenComplete((v, err) -> KS.main(() -> {
            starting.remove(leader.getUniqueId());
            if (err != null) { leader.sendMessage(Fmt.msg(Fmt.RED + "Ошибка проверки, попробуй позже.")); return; }
            for (int i = 0; i < members.size(); i++) {
                long left = cds.get(i).join();
                if (left > 0) {
                    leader.sendMessage(Fmt.msg(Fmt.RED + Fmt.esc(members.get(i).getName()) + " сможет пойти в подземелье через " + Fmt.duration(left) + "."));
                    return;
                }
            }
            if (bySlot.containsKey(useSlot)) { leader.sendMessage(Fmt.msg(Fmt.RED + "Подземелье занято, попробуй ещё раз.")); return; }
            begin(useSlot, members);
        }));
    }

    private void begin(int slot, List<Player> members) {
        Theme theme = Theme.values()[rnd.nextInt(Theme.values().length)];
        DungeonInstance in = new DungeonInstance(slot, world, theme, rnd.nextLong());
        in.runKey = in.started * 10 + slot;
        bySlot.put(slot, in);
        for (Player m : members) {
            in.party.add(m.getUniqueId());
            in.names.put(m.getUniqueId(), m.getName());
            byPlayer.put(m.getUniqueId(), in);
            m.sendMessage(Fmt.msg(Fmt.GOLD + "Подземелье готовится… " + Fmt.GRAY + "Тебя ждёт " + Fmt.LIGHT + "«" + theme.label + "»"));
        }
        final long now = System.currentTimeMillis();
        final List<String> ids = new ArrayList<>();
        for (Player m : members) ids.add(m.getUniqueId().toString());
        plugin.db().run(c -> { for (String id : ids) Db.update(c, "INSERT INTO dungeon_runs(uuid,started,result,theme) VALUES(?,?,?,?)", id, now, "STARTED", theme.name()); });
        in.clear(() -> in.build(() -> {
            in.endsAt = System.currentTimeMillis() + plugin.getConfig().getLong("dungeons.time-limit-minutes", 25) * 60_000L;
            in.bar = BossBar.bossBar(Fmt.mm(Fmt.GOLD + theme.label), 1f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
            for (UUID id : in.party) {
                Player m = Bukkit.getPlayer(id);
                if (m == null) continue;
                plugin.returns().remember(m, "dungeon");
                plugin.returns().teleport(m, in.spawn());
                in.inside.add(id);
                m.showBossBar(in.bar);
                m.showTitle(Title.title(Fmt.mm(Fmt.GOLD + "✦ " + theme.label + " ✦"), Fmt.mm(Fmt.GRAY + "Найди головоломку и победи босса")));
            }
            plugin.getLogger().info("[Подземелья] Слот " + slot + ": " + theme + ", игроков " + in.inside.size());
        }));
    }

    // ------------------------------------------------------------------ ход прохождения

    private void tick() {
        long now = System.currentTimeMillis();
        for (DungeonInstance in : new ArrayList<>(bySlot.values())) {
            if (!in.ready || in.finished) continue;
            in.inside.removeIf(id -> {
                Player p = Bukkit.getPlayer(id);
                return p == null || !in.contains(p.getLocation()) && !plugin.returns().isPluginTeleport(id);
            });
            if (in.inside.isEmpty()) { finish(in, false, "Все участники покинули подземелье."); continue; }
            if (now >= in.endsAt) { finish(in, false, "Время вышло!"); continue; }
            for (UUID id : in.inside) {
                Player p = Bukkit.getPlayer(id);
                if (p == null) continue;
                int[] cell = in.cellAt(p.getLocation());
                if (cell != null) enter(in, cell[0], cell[1], p);
            }
            // зачистка комнат
            for (Iterator<Map.Entry<String, List<LivingEntity>>> it = in.roomMobs.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<String, List<LivingEntity>> e = it.next();
                e.getValue().removeIf(m -> !m.isValid() || m.isDead());
                if (e.getValue().isEmpty()) {
                    it.remove();
                    if (e.getKey().startsWith("t")) { msgAll(in, Fmt.GREEN + "Стражи сокровищ повержены — открывай сундук!"); continue; }
                    in.cleared.add(e.getKey());
                    msgAll(in, Fmt.GREEN + "Комната зачищена! " + Fmt.GRAY + "(" + in.cleared.size() + "/" + in.combatRooms() + ")");
                }
            }
            if (in.bossSpawned && !in.bossDead) bossTick(in);
            float prog = (float) Math.max(0, Math.min(1, (in.endsAt - now) / (plugin.getConfig().getLong("dungeons.time-limit-minutes", 25) * 60_000.0)));
            in.bar.progress(prog);
            String bossPart = in.bossSpawned && in.boss != null && in.boss.isValid()
                    ? Fmt.RED + " • " + in.theme.bossName + ": " + (int) Math.ceil(in.boss.getHealth()) + "/" + (int) in.bossMax : "";
            in.bar.name(Fmt.mm(Fmt.GOLD + in.theme.label + Fmt.GRAY + " • комнат " + in.cleared.size() + "/" + in.combatRooms()
                    + " • " + Fmt.duration(in.endsAt - now + 59_000) + bossPart));
        }
    }

    private void enter(DungeonInstance in, int cx, int cz, Player p) {
        String k = in.key(cx, cz);
        if (in.triggered.contains(k)) return;
        DungeonInstance.Role role = in.roles[cx][cz];
        switch (role) {
            case COMBAT, TRAP, TREASURE -> {
                in.triggered.add(k);
                int count = role == DungeonInstance.Role.COMBAT ? 2 + in.party.size() + rnd.nextInt(2)
                        : role == DungeonInstance.Role.TRAP ? 1 + in.party.size() / 2 : rnd.nextInt(2);
                if (count <= 0) { if (role != DungeonInstance.Role.TREASURE) in.cleared.add(k); return; }
                List<LivingEntity> mobs = new ArrayList<>();
                for (int i = 0; i < count; i++) {
                    Location l = new Location(world, in.bx(cx) + 2.5 + rnd.nextInt(9), DungeonInstance.Y0 + 1, in.bz(cz) + 2.5 + rnd.nextInt(9));
                    LivingEntity m = spawnMob(in, in.theme.mobs[rnd.nextInt(in.theme.mobs.length)], l, 1);
                    if (m != null) { mobs.add(m); if (m instanceof Mob mob) mob.setTarget(p); }
                }
                if (role == DungeonInstance.Role.TREASURE) { if (!mobs.isEmpty()) in.roomMobs.put("t" + k, mobs); return; }
                in.roomMobs.put(k, mobs);
                world.playSound(p.getLocation(), org.bukkit.Sound.ENTITY_EVOKER_PREPARE_SUMMON, 0.8f, 1f);
            }
            case PUZZLE -> {
                in.triggered.add(k);
                msgAll(in, Fmt.GOLD + "Головоломка! " + Fmt.GRAY + "Нажми цветные кнопки в порядке, указанном на табличке, чтобы открыть путь к боссу.");
            }
            case BOSS -> {
                if (!in.puzzleSolved) return;
                in.triggered.add(k);
                spawnBoss(in, cx, cz);
            }
            default -> in.triggered.add(k);
        }
    }

    private LivingEntity spawnMob(DungeonInstance in, EntityType t, Location l, double extra) {
        Entity e = world.spawnEntity(l, t);
        if (!(e instanceof LivingEntity le)) { e.remove(); return null; }
        le.getPersistentDataContainer().set(KS.key("dungeon"), PersistentDataType.INTEGER, in.slot);
        le.setPersistent(false);
        le.setRemoveWhenFarAway(false);
        AttributeInstance hp = le.getAttribute(Attribute.MAX_HEALTH);
        double mul = (1 + 0.2 * (in.party.size() - 1)) * extra;
        if (hp != null) { hp.setBaseValue(Math.min(1024, hp.getBaseValue() * mul)); le.setHealth(hp.getBaseValue()); }
        return le;
    }

    private void spawnBoss(DungeonInstance in, int cx, int cz) {
        Location l = in.center(cx, cz);
        LivingEntity b = spawnMob(in, in.theme.boss, l, 1);
        if (b == null) return;
        double max = Math.min(1024, plugin.getConfig().getDouble("dungeons.boss-base-hp", 140) + plugin.getConfig().getDouble("dungeons.boss-hp-per-player", 80) * in.party.size());
        AttributeInstance hp = b.getAttribute(Attribute.MAX_HEALTH);
        if (hp != null) { hp.setBaseValue(max); b.setHealth(max); }
        AttributeInstance sc = b.getAttribute(Attribute.SCALE);
        if (sc != null) sc.setBaseValue(in.theme.boss == EntityType.SPIDER ? 2.2 : 1.7);
        AttributeInstance kb = b.getAttribute(Attribute.KNOCKBACK_RESISTANCE);
        if (kb != null) kb.setBaseValue(0.8);
        AttributeInstance dmg = b.getAttribute(Attribute.ATTACK_DAMAGE);
        if (dmg != null) dmg.setBaseValue(dmg.getBaseValue() + 3);
        b.customName(Fmt.mm(Fmt.RED + "☠ " + Fmt.GOLD + "<b>" + in.theme.bossName + "</b>"));
        b.setCustomNameVisible(true);
        EntityEquipment eq = b.getEquipment();
        if (eq != null && in.theme.boss != EntityType.SPIDER) {
            eq.setHelmet(new ItemStack(Material.IRON_HELMET));
            eq.setChestplate(new ItemStack(Material.IRON_CHESTPLATE));
            eq.setItemInMainHand(new ItemStack(in.theme.boss == EntityType.DROWNED ? Material.TRIDENT : in.theme.boss == EntityType.PIGLIN_BRUTE ? Material.GOLDEN_AXE : Material.IRON_SWORD));
            eq.setHelmetDropChance(0);
            eq.setChestplateDropChance(0);
            eq.setItemInMainHandDropChance(0);
        }
        if (b instanceof org.bukkit.entity.PiglinAbstract pa) pa.setImmuneToZombification(true);
        in.boss = b;
        in.bossMax = max;
        in.bossSpawned = true;
        world.strikeLightningEffect(l);
        for (UUID id : in.inside) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) continue;
            p.showTitle(Title.title(Fmt.mm(Fmt.RED + "☠ " + in.theme.bossName), Fmt.mm(Fmt.GRAY + "Хранитель подземелья пробудился")));
            p.playSound(p.getLocation(), org.bukkit.Sound.ENTITY_RAVAGER_ROAR, 1f, 0.7f);
        }
    }

    private void bossTick(DungeonInstance in) {
        LivingEntity b = in.boss;
        if (b == null || !b.isValid()) return;
        double f = b.getHealth() / Math.max(1, in.bossMax);
        if ((in.bossPhase == 0 && f < 0.66) || (in.bossPhase == 1 && f < 0.33)) {
            in.bossPhase++;
            msgAll(in, Fmt.RED + in.theme.bossName + ": " + Fmt.GRAY + "<i>Ко мне, слуги!</i>");
            for (int i = 0; i < 2 + in.party.size(); i++) {
                Location l = b.getLocation().add(rnd.nextInt(5) - 2, 0, rnd.nextInt(5) - 2);
                l.setY(DungeonInstance.Y0 + 1);
                spawnMob(in, in.theme.mobs[rnd.nextInt(in.theme.mobs.length)], l, 1);
            }
        }
        if (b.getTicksLived() % 200 < 10) {
            world.spawnParticle(Particle.EXPLOSION, b.getLocation(), 4, 2, 0.3, 2);
            for (UUID id : in.inside) {
                Player p = Bukkit.getPlayer(id);
                if (p == null || p.getLocation().distanceSquared(b.getLocation()) > 25) continue;
                Vector v = p.getLocation().toVector().subtract(b.getLocation().toVector()).setY(0);
                if (v.lengthSquared() < 0.01) v = new Vector(0, 0, 1);
                p.setVelocity(v.normalize().multiply(1.2).setY(0.5));
                p.damage(3, b);
            }
        }
        if (b instanceof Mob mob && mob.getTarget() == null) {
            for (UUID id : in.inside) { Player p = Bukkit.getPlayer(id); if (p != null) { mob.setTarget(p); break; } }
        }
    }

    // ------------------------------------------------------------------ взаимодействия

    public void onButton(Player p, Block b) {
        DungeonInstance in = byPlayer.get(p.getUniqueId());
        if (in == null || in.puzzleSolved) return;
        Integer colour = in.puzzleButtons.get(b.getLocation());
        if (colour == null) return;
        if (in.puzzleOrder[in.puzzleStep] == colour) {
            in.puzzleStep++;
            world.playSound(b.getLocation(), org.bukkit.Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 0.8f + in.puzzleStep * 0.2f);
            p.sendActionBar(Fmt.mm(Fmt.GREEN + "Верно! " + Fmt.GRAY + in.puzzleStep + "/4"));
            if (in.puzzleStep >= 4) {
                in.puzzleSolved = true;
                in.openBossDoor();
                msgAll(in, Fmt.GOLD + "Головоломка решена! " + Fmt.GRAY + "Решётка открылась — путь к боссу свободен.");
            }
        } else {
            in.puzzleStep = 0;
            world.playSound(b.getLocation(), org.bukkit.Sound.ENTITY_VILLAGER_NO, 1f, 0.8f);
            p.damage(4);
            p.sendActionBar(Fmt.mm(Fmt.RED + "Неверно! Начни сначала."));
        }
    }

    public void onPlate(Player p, Block b) {
        DungeonInstance in = byPlayer.get(p.getUniqueId());
        if (in == null) return;
        Long last = in.plates.get(b.getLocation());
        if (last == null) return;
        long now = System.currentTimeMillis();
        if (now - last < 2500) return;
        in.plates.put(b.getLocation(), now);
        world.playSound(b.getLocation(), org.bukkit.Sound.BLOCK_DISPENSER_LAUNCH, 1f, 1f);
        int[] cell = in.cellAt(b.getLocation());
        if (cell == null) return;
        for (int i = 0; i < 3; i++) {
            int side = rnd.nextInt(4);
            int bx = in.bx(cell[0]), bz = in.bz(cell[1]);
            Location from = switch (side) {
                case 0 -> new Location(world, bx + 1.5, DungeonInstance.Y0 + 2.2, bz + 2 + rnd.nextInt(9));
                case 1 -> new Location(world, bx + DungeonInstance.S - 1.5, DungeonInstance.Y0 + 2.2, bz + 2 + rnd.nextInt(9));
                case 2 -> new Location(world, bx + 2 + rnd.nextInt(9), DungeonInstance.Y0 + 2.2, bz + 1.5);
                default -> new Location(world, bx + 2 + rnd.nextInt(9), DungeonInstance.Y0 + 2.2, bz + DungeonInstance.S - 1.5);
            };
            Vector dir = p.getEyeLocation().toVector().subtract(from.toVector()).normalize();
            Arrow a = world.spawnArrow(from, dir, 1.4f, 4f);
            a.setPickupStatus(org.bukkit.entity.AbstractArrow.PickupStatus.DISALLOWED);
            a.setPersistent(false);
        }
        p.sendActionBar(Fmt.mm(Fmt.RED + "Ловушка!"));
    }

    public void onChest(Player p, Block b) {
        DungeonInstance in = byPlayer.get(p.getUniqueId());
        if (in == null) return;
        Set<UUID> looted = in.chests.get(b.getLocation());
        if (looted == null) return;
        int[] cell = in.cellAt(b.getLocation());
        if (cell != null && in.roomMobs.containsKey("t" + in.key(cell[0], cell[1]))) {
            p.sendActionBar(Fmt.mm(Fmt.RED + "Сначала разберись со стражами сокровищ!"));
            return;
        }
        if (!looted.add(p.getUniqueId())) { p.sendActionBar(Fmt.mm(Fmt.GRAY + "Ты уже забрал свою долю из этого сундука.")); return; }
        List<ItemStack> items = roll(plugin.getConfig().getInt("dungeons.chest-rolls", 3));
        give(p, items);
        world.playSound(b.getLocation(), org.bukkit.Sound.BLOCK_CHEST_OPEN, 1f, 1f);
        world.spawnParticle(Particle.HAPPY_VILLAGER, b.getLocation().add(0.5, 1, 0.5), 15, 0.4, 0.4, 0.4);
        p.sendMessage(Fmt.msg(Fmt.GOLD + "Сокровища! " + Fmt.GRAY + "Каждый участник получает свою долю из сундука."));
    }

    private List<ItemStack> roll(int rolls) {
        List<ItemStack> out = new ArrayList<>();
        int total = 0;
        for (Loot l : loot) total += l.weight();
        for (int i = 0; i < rolls; i++) {
            int r = rnd.nextInt(Math.max(1, total));
            for (Loot l : loot) {
                r -= l.weight();
                if (r >= 0) continue;
                int n = l.min() + rnd.nextInt(l.max() - l.min() + 1);
                ItemStack it = new ItemStack(l.m(), Math.max(1, n));
                if (l.m() == Material.ENCHANTED_BOOK && it.getItemMeta() instanceof EnchantmentStorageMeta em) {
                    List<Enchantment> all = new ArrayList<>();
                    Registry.ENCHANTMENT.forEach(all::add);
                    if (!all.isEmpty()) {
                        Enchantment en = all.get(rnd.nextInt(all.size()));
                        em.addStoredEnchant(en, 1 + rnd.nextInt(Math.max(1, en.getMaxLevel())), true);
                        it.setItemMeta(em);
                    }
                }
                out.add(it);
                break;
            }
        }
        return out;
    }

    private static void give(Player p, List<ItemStack> items) {
        for (ItemStack it : items) for (ItemStack left : p.getInventory().addItem(it).values()) p.getWorld().dropItemNaturally(p.getLocation(), left);
    }

    public void onMobDeath(LivingEntity e, org.bukkit.event.entity.EntityDeathEvent ev) {
        Integer slot = e.getPersistentDataContainer().get(KS.key("dungeon"), PersistentDataType.INTEGER);
        if (slot == null) return;
        DungeonInstance in = bySlot.get(slot);
        ev.setDroppedExp(Math.min(ev.getDroppedExp(), 6));
        if (in == null) { ev.getDrops().clear(); return; }
        if (e.equals(in.boss)) {
            ev.getDrops().clear();
            in.bossDead = true;
            finish(in, true, null);
        }
    }

    public void onLeave(Player p) {
        DungeonInstance in = byPlayer.get(p.getUniqueId());
        if (in != null) in.inside.remove(p.getUniqueId());
    }

    // ------------------------------------------------------------------ завершение

    private void finish(DungeonInstance in, boolean success, String reason) {
        if (in.finished) return;
        in.finished = true;
        final long now = System.currentTimeMillis();
        final String result = success ? "SUCCESS" : "FAIL";
        final List<String> ids = new ArrayList<>();
        for (UUID id : in.party) ids.add(id.toString());
        final long started = in.started;
        plugin.db().run(c -> { for (String id : ids) Db.update(c, "UPDATE dungeon_runs SET finished=?, result=? WHERE uuid=? AND started=?", now, result, id, started); });
        if (success) {
            long base = plugin.getConfig().getLong("dungeons.reward-base", 250), perRoom = plugin.getConfig().getLong("dungeons.reward-per-room", 30);
            long reward = base + perRoom * in.cleared.size();
            msgAll(in, Fmt.GOLD + "✦ " + in.theme.bossName + " повержен! Подземелье пройдено! ✦");
            for (UUID id : in.party) {
                Player p = Bukkit.getPlayer(id);
                boolean present = in.inside.contains(id);
                if (!present) continue; // награда — тем, кто дошёл до конца
                plugin.eco().reward(p, reward, "DUNGEON", "dungeon:" + in.runKey + ":" + id, in.theme.name(), null, r -> {
                    if (r == Eco.Result.OK) p.sendMessage(Fmt.msg(Fmt.GOLD + "Награда подземелья: +" + Fmt.kry(reward)));
                });
                give(p, roll(plugin.getConfig().getInt("dungeons.boss-rolls", 4)));
                if (rnd.nextDouble() < plugin.getConfig().getDouble("dungeons.relic-chance", 0.25)) give(p, List.of(relic(in)));
                PlayerState s = plugin.players().get(p);
                s.dungeonsDone++;
                s.dirty = true;
                plugin.quests().progress(p, QuestType.DUNGEON, in.theme.name(), 1);
                plugin.achievements().check(p);
                p.showTitle(Title.title(Fmt.mm(Fmt.GOLD + "Победа!"), Fmt.mm(Fmt.GRAY + "Выход через 15 секунд")));
                KS.success(p);
            }
            plugin.discord().announce("🗝 Подземелье пройдено", String.join(", ", in.names.values()) + " прошли подземелье «" + in.theme.label + "»", 0xF5C542);
        } else {
            msgAll(in, Fmt.RED + "Подземелье не пройдено. " + Fmt.GRAY + (reason == null ? "" : reason));
        }
        KS.later(success ? 20L * 15 : 20L * 3, () -> close(in));
    }

    private ItemStack relic(DungeonInstance in) {
        ItemStack it = new ItemStack(Material.ECHO_SHARD);
        var meta = it.getItemMeta();
        meta.displayName(Fmt.item(Fmt.GOLD + "✦ Реликвия: " + in.theme.label + " ✦"));
        meta.lore(Fmt.lore(List.of(Fmt.GRAY + "Редкий трофей из секретного подземелья.", Fmt.DARK + "Коллекционный предмет KRYVANTA")));
        meta.setEnchantmentGlintOverride(true);
        meta.getPersistentDataContainer().set(KS.key("relic"), PersistentDataType.STRING, in.theme.name());
        it.setItemMeta(meta);
        return it;
    }

    private void close(DungeonInstance in) {
        for (UUID id : in.party) {
            byPlayer.remove(id);
            Player p = Bukkit.getPlayer(id);
            if (p == null) continue;
            if (in.bar != null) p.hideBossBar(in.bar);
            if (isDungeonWorld(p.getWorld()) && in.contains(p.getLocation())) plugin.returns().sendBack(p);
        }
        for (Entity e : world.getEntities()) {
            Integer slot = e.getPersistentDataContainer().get(KS.key("dungeon"), PersistentDataType.INTEGER);
            if (slot != null && slot == in.slot) e.remove();
            else if (e instanceof Arrow a && in.contains(a.getLocation())) a.remove();
            else if (e instanceof org.bukkit.entity.Item item && in.contains(item.getLocation())) item.remove();
        }
        in.clear(() -> bySlot.remove(in.slot));
    }

    private void msgAll(DungeonInstance in, String mm) {
        for (UUID id : in.party) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && isDungeonWorld(p.getWorld())) p.sendMessage(Fmt.msg(mm));
        }
    }

    public void adminStopAll() {
        for (DungeonInstance in : new ArrayList<>(bySlot.values())) finish(in, false, "Остановлено администратором.");
    }

    public void shutdown() {
        for (DungeonInstance in : new ArrayList<>(bySlot.values())) {
            for (UUID id : in.party) {
                Player p = Bukkit.getPlayer(id);
                if (p != null && isDungeonWorld(p.getWorld())) plugin.returns().sendBackNow(p);
            }
        }
    }
}

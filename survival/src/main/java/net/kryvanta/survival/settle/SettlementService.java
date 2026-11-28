package net.kryvanta.survival.settle;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Db;
import net.kryvanta.survival.core.Eco;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.hook.WorldGuardHook;
import net.kryvanta.survival.quest.QuestDef;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * Поселения: участники, казна KRY, территория (чанки), общие задания, уровни, рейтинг.
 * Все изменения казны — атомарные UPDATE в БД с проверкой остатка, затем обновление памяти.
 */
public final class SettlementService {
    public record ChunkKey(String world, int x, int z) {
        public static ChunkKey of(Location l) { return new ChunkKey(l.getWorld().getName(), l.getBlockX() >> 4, l.getBlockZ() >> 4); }
    }

    private record Invite(int sid, long expires, String from) {}

    private static final Pattern NAME = Pattern.compile("^[A-Za-zА-Яа-яЁё0-9_ ]+$");

    private final KSPlugin plugin;
    private final Map<Integer, Settlement> byId = new HashMap<>();
    private final Map<UUID, Integer> memberOf = new HashMap<>();
    private final Map<ChunkKey, Integer> claims = new HashMap<>();
    private final Map<UUID, Invite> invites = new HashMap<>();
    private final Map<String, Long> questTotals = new HashMap<>();
    private final Set<String> questDone = new HashSet<>();
    private final Set<String> questDirty = new HashSet<>();
    private final Set<UUID> bypass = new HashSet<>();
    private final Set<Integer> busy = new HashSet<>();

    public SettlementService(KSPlugin plugin) { this.plugin = plugin; }

    private FileConfiguration cfg() { return plugin.getConfig(); }

    public boolean enabled() { return cfg().getBoolean("settlements.enabled", true); }

    public boolean protection() { return cfg().getBoolean("settlements.protection", true); }

    // ------------------------------------------------------------------ загрузка

    public void load() {
        String week = plugin.periods().week();
        plugin.db().sync(c -> {
            byId.clear(); memberOf.clear(); claims.clear(); questTotals.clear(); questDone.clear();
            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT id,name,descr,owner,treasury,created,level,xp,quests_done FROM settlements")) {
                while (rs.next()) {
                    Settlement s = new Settlement(rs.getInt(1), rs.getString(2));
                    s.descr = rs.getString(3);
                    s.owner = rs.getString(4) == null ? null : UUID.fromString(rs.getString(4));
                    s.treasury = rs.getLong(5);
                    s.created = rs.getLong(6);
                    s.level = rs.getInt(7);
                    s.xp = rs.getLong(8);
                    s.questsDone = rs.getLong(9);
                    byId.put(s.id, s);
                }
            }
            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT uuid,sid,role,name FROM settlement_members")) {
                while (rs.next()) {
                    Settlement s = byId.get(rs.getInt(2));
                    if (s == null) continue;
                    UUID id = UUID.fromString(rs.getString(1));
                    Settlement.Role r;
                    try { r = Settlement.Role.valueOf(rs.getString(3)); } catch (Exception e) { r = Settlement.Role.MEMBER; }
                    s.members.put(id, r);
                    s.memberNames.put(id, rs.getString(4));
                    memberOf.put(id, s.id);
                }
            }
            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT world,cx,cz,sid FROM settlement_claims")) {
                while (rs.next()) {
                    Settlement s = byId.get(rs.getInt(4));
                    if (s == null) continue;
                    claims.put(new ChunkKey(rs.getString(1), rs.getInt(2), rs.getInt(3)), s.id);
                    s.claims++;
                }
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT sid,quest,period,total,done FROM settlement_quests WHERE period=?")) {
                ps.setString(1, week);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String k = rs.getInt(1) + "|" + rs.getString(2) + "|" + rs.getString(3);
                        questTotals.put(k, rs.getLong(4));
                        if (rs.getInt(5) == 1) questDone.add(k);
                    }
                }
            }
            return null;
        }, 30);
        plugin.getLogger().info("[Поселения] Загружено поселений: " + byId.size() + ", чанков: " + claims.size());
    }

    // ------------------------------------------------------------------ запросы

    public Settlement of(UUID player) {
        Integer id = memberOf.get(player);
        return id == null ? null : byId.get(id);
    }

    public Settlement at(Location l) {
        if (l == null || l.getWorld() == null) return null;
        Integer id = claims.get(ChunkKey.of(l));
        return id == null ? null : byId.get(id);
    }

    public Settlement at(ChunkKey k) {
        Integer id = claims.get(k);
        return id == null ? null : byId.get(id);
    }

    public Settlement byName(String name) {
        for (Settlement s : byId.values()) if (s.name.equalsIgnoreCase(name)) return s;
        return null;
    }

    public List<Settlement> top(int n) {
        List<Settlement> l = new ArrayList<>(byId.values());
        l.sort(Comparator.comparingInt((Settlement s) -> s.level).thenComparingLong(s -> s.xp).thenComparingLong(s -> s.treasury).reversed());
        return l.subList(0, Math.min(n, l.size()));
    }

    public int count() { return byId.size(); }

    public int maxClaims(Settlement s) {
        int v = cfg().getInt("settlements.base-claims", 4) + cfg().getInt("settlements.claims-per-member", 2) * s.members.size()
                + cfg().getInt("settlements.claims-per-level", 2) * (s.level - 1);
        return Math.min(v, cfg().getInt("settlements.max-claims", 64));
    }

    public int maxMembers(Settlement s) {
        return Math.min(cfg().getInt("settlements.base-members", 4) + cfg().getInt("settlements.members-per-level", 2) * (s.level - 1),
                cfg().getInt("settlements.max-members", 24));
    }

    public long xpPerLevel() { return cfg().getLong("settlements.xp-per-level", 1000); }

    public int maxLevel() { return cfg().getInt("settlements.max-level", 10); }

    public boolean hasBypass(Player p) {
        return bypass.contains(p.getUniqueId()) && p.hasPermission("kryvanta.survival.admin");
    }

    public boolean toggleBypass(Player p) {
        if (!bypass.add(p.getUniqueId())) { bypass.remove(p.getUniqueId()); return false; }
        return true;
    }

    /** Может ли игрок строить/взаимодействовать в этом месте. */
    public boolean canBuild(Player p, Location l) {
        if (!protection()) return true;
        Settlement s = at(l);
        if (s == null) return true;
        if (s.members.containsKey(p.getUniqueId())) return true;
        return hasBypass(p);
    }

    // ------------------------------------------------------------------ создание и участники

    private void msg(Player p, String s) { p.sendMessage(Fmt.msg(s)); }

    public void create(Player p, String rawName) {
        if (!enabled()) { msg(p, Fmt.RED + "Поселения отключены."); return; }
        if (of(p.getUniqueId()) != null) { msg(p, Fmt.RED + "Ты уже состоишь в поселении."); return; }
        String name = rawName.trim().replaceAll("\\s+", " ");
        int min = cfg().getInt("settlements.name-min", 3), max = cfg().getInt("settlements.name-max", 20);
        if (name.length() < min || name.length() > max || !NAME.matcher(name).matches()) {
            msg(p, Fmt.RED + "Название: " + min + "–" + max + " символов, буквы, цифры, пробел и _.");
            return;
        }
        if (byName(name) != null) { msg(p, Fmt.RED + "Поселение с таким названием уже есть."); return; }
        long cost = cfg().getLong("settlements.create-cost", 1000);
        final UUID owner = p.getUniqueId();
        final String ownerName = p.getName();
        final long now = System.currentTimeMillis();
        final AtomicInteger newId = new AtomicInteger();
        plugin.eco().charge(p, cost, "SETTLEMENT_CREATE", name, c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM settlements WHERE name=? COLLATE NOCASE")) {
                ps.setString(1, name);
                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) return false; }
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM settlement_members WHERE uuid=?")) {
                ps.setString(1, owner.toString());
                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) return false; }
            }
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO settlements(name,descr,owner,treasury,created,level,xp) VALUES(?,?,?,0,?,1,0)", Statement.RETURN_GENERATED_KEYS)) {
                Db.bind(ps, name, "Новое поселение", owner.toString(), now);
                ps.executeUpdate();
                try (ResultSet rs = ps.getGeneratedKeys()) { if (rs.next()) newId.set(rs.getInt(1)); }
            }
            Db.update(c, "INSERT INTO settlement_members(uuid,sid,role,joined,name) VALUES(?,?,?,?,?)", owner.toString(), newId.get(), "OWNER", now, ownerName);
            return newId.get() > 0;
        }, r -> {
            if (r == Eco.Result.NO_MONEY) { msg(p, Fmt.RED + "Основание поселения стоит " + Fmt.kry(cost) + "."); return; }
            if (r != Eco.Result.OK) { msg(p, Fmt.RED + "Не удалось создать поселение (имя занято?). Деньги возвращены."); return; }
            Settlement s = new Settlement(newId.get(), name);
            s.descr = "Новое поселение";
            s.owner = owner;
            s.created = now;
            s.level = 1;
            s.members.put(owner, Settlement.Role.OWNER);
            s.memberNames.put(owner, ownerName);
            byId.put(s.id, s);
            memberOf.put(owner, s.id);
            Bukkit.broadcast(Fmt.msg(Fmt.LIGHT + Fmt.esc(ownerName) + Fmt.GRAY + " основал поселение " + Fmt.GOLD + "«" + Fmt.esc(name) + "»" + Fmt.GRAY + "!"));
            plugin.discord().announce("🏘 Новое поселение", ownerName + " основал поселение «" + name + "»", 0xF5C542);
            msg(p, Fmt.GRAY + "Теперь займи территорию: встань на нужное место и нажми «Занять чанк» в " + Fmt.GOLD + "/settlement");
            KS.success(p);
            plugin.achievements().check(p);
        });
    }

    public void invite(Player p, Player target) {
        Settlement s = of(p.getUniqueId());
        if (s == null || !s.canManage(p.getUniqueId())) { msg(p, Fmt.RED + "Приглашать могут глава и старейшины."); return; }
        if (of(target.getUniqueId()) != null) { msg(p, Fmt.RED + "Игрок уже состоит в поселении."); return; }
        if (s.members.size() >= maxMembers(s)) { msg(p, Fmt.RED + "Достигнут лимит жителей (" + maxMembers(s) + "). Повышай уровень поселения."); return; }
        invites.put(target.getUniqueId(), new Invite(s.id, System.currentTimeMillis() + 5 * 60_000L, p.getName()));
        msg(p, Fmt.GRAY + "Приглашение отправлено игроку " + Fmt.LIGHT + Fmt.esc(target.getName()));
        target.sendMessage(Fmt.msg(Fmt.LIGHT + Fmt.esc(p.getName()) + Fmt.GRAY + " приглашает тебя в поселение " + Fmt.GOLD + "«" + Fmt.esc(s.name) + "» "
                + Fmt.GREEN + "<click:run_command:'/settlement accept'><hover:show_text:'Вступить'>[Принять]</hover></click>"));
        KS.click(target);
    }

    public void accept(Player p) {
        Invite inv = invites.remove(p.getUniqueId());
        if (inv == null || inv.expires < System.currentTimeMillis()) { msg(p, Fmt.RED + "Нет активных приглашений."); return; }
        Settlement s = byId.get(inv.sid);
        if (s == null) { msg(p, Fmt.RED + "Поселение больше не существует."); return; }
        if (of(p.getUniqueId()) != null) { msg(p, Fmt.RED + "Ты уже состоишь в поселении."); return; }
        if (s.members.size() >= maxMembers(s)) { msg(p, Fmt.RED + "В поселении нет мест."); return; }
        final UUID id = p.getUniqueId();
        final String name = p.getName();
        plugin.db().submit(c -> Db.update(c, "INSERT INTO settlement_members(uuid,sid,role,joined,name) VALUES(?,?,?,?,?) ON CONFLICT DO NOTHING",
                id.toString(), s.id, "MEMBER", System.currentTimeMillis(), name)).thenAccept(n -> KS.main(() -> {
            if (n == 0) { msg(p, Fmt.RED + "Не удалось вступить."); return; }
            s.members.put(id, Settlement.Role.MEMBER);
            s.memberNames.put(id, name);
            memberOf.put(id, s.id);
            broadcastTo(s, Fmt.LIGHT + Fmt.esc(name) + Fmt.GRAY + " вступил в поселение!");
            plugin.achievements().check(p);
        }));
    }

    public void leave(Player p) {
        Settlement s = of(p.getUniqueId());
        if (s == null) { msg(p, Fmt.RED + "Ты не состоишь в поселении."); return; }
        if (s.role(p.getUniqueId()) == Settlement.Role.OWNER) { msg(p, Fmt.RED + "Глава не может уйти. Передай главенство или распусти поселение."); return; }
        removeMember(s, p.getUniqueId(), () -> {
            msg(p, Fmt.GRAY + "Ты покинул поселение «" + Fmt.esc(s.name) + "».");
            broadcastTo(s, Fmt.LIGHT + Fmt.esc(p.getName()) + Fmt.GRAY + " покинул поселение.");
        });
    }

    public void kick(Player p, String targetName) {
        Settlement s = of(p.getUniqueId());
        if (s == null || !s.canManage(p.getUniqueId())) { msg(p, Fmt.RED + "Исключать могут глава и старейшины."); return; }
        UUID target = null;
        for (Map.Entry<UUID, String> e : s.memberNames.entrySet()) if (e.getValue() != null && e.getValue().equalsIgnoreCase(targetName)) target = e.getKey();
        if (target == null) { msg(p, Fmt.RED + "Такого жителя нет."); return; }
        Settlement.Role r = s.role(target);
        if (r == Settlement.Role.OWNER || (r == Settlement.Role.OFFICER && s.role(p.getUniqueId()) != Settlement.Role.OWNER)) {
            msg(p, Fmt.RED + "Нельзя исключить этого жителя.");
            return;
        }
        final UUID t = target;
        removeMember(s, t, () -> {
            broadcastTo(s, Fmt.LIGHT + Fmt.esc(targetName) + Fmt.GRAY + " исключён из поселения.");
            Player tp = Bukkit.getPlayer(t);
            if (tp != null) msg(tp, Fmt.RED + "Тебя исключили из поселения «" + Fmt.esc(s.name) + "».");
        });
    }

    private void removeMember(Settlement s, UUID id, Runnable after) {
        plugin.db().submit(c -> Db.update(c, "DELETE FROM settlement_members WHERE uuid=? AND sid=? AND role<>'OWNER'", id.toString(), s.id)).thenAccept(n -> KS.main(() -> {
            if (n == 0) return;
            s.members.remove(id);
            s.memberNames.remove(id);
            memberOf.remove(id);
            after.run();
        }));
    }

    public void setRole(Player p, String targetName, Settlement.Role role) {
        Settlement s = of(p.getUniqueId());
        if (s == null || s.role(p.getUniqueId()) != Settlement.Role.OWNER) { msg(p, Fmt.RED + "Это может только глава."); return; }
        UUID target = null;
        for (Map.Entry<UUID, String> e : s.memberNames.entrySet()) if (e.getValue() != null && e.getValue().equalsIgnoreCase(targetName)) target = e.getKey();
        if (target == null || target.equals(p.getUniqueId())) { msg(p, Fmt.RED + "Такого жителя нет."); return; }
        final UUID t = target;
        if (role == Settlement.Role.OWNER) {
            plugin.db().tx(c -> {
                Db.update(c, "UPDATE settlement_members SET role='OFFICER' WHERE uuid=? AND sid=?", p.getUniqueId().toString(), s.id);
                Db.update(c, "UPDATE settlement_members SET role='OWNER' WHERE uuid=? AND sid=?", t.toString(), s.id);
                return Db.update(c, "UPDATE settlements SET owner=? WHERE id=?", t.toString(), s.id);
            }).thenAccept(n -> KS.main(() -> {
                s.members.put(p.getUniqueId(), Settlement.Role.OFFICER);
                s.members.put(t, Settlement.Role.OWNER);
                s.owner = t;
                broadcastTo(s, Fmt.GOLD + "Новый глава поселения: " + Fmt.LIGHT + Fmt.esc(targetName));
            }));
            return;
        }
        plugin.db().submit(c -> Db.update(c, "UPDATE settlement_members SET role=? WHERE uuid=? AND sid=?", role.name(), t.toString(), s.id)).thenAccept(n -> KS.main(() -> {
            s.members.put(t, role);
            broadcastTo(s, Fmt.LIGHT + Fmt.esc(targetName) + Fmt.GRAY + " теперь " + role.label.toLowerCase() + ".");
        }));
    }

    public void setDescription(Player p, String text) {
        Settlement s = of(p.getUniqueId());
        if (s == null || !s.canManage(p.getUniqueId())) { msg(p, Fmt.RED + "Описание меняют глава и старейшины."); return; }
        String d = text.trim();
        if (d.length() > 80) d = d.substring(0, 80);
        final String desc = d;
        plugin.db().submit(c -> Db.update(c, "UPDATE settlements SET descr=? WHERE id=?", desc, s.id)).thenAccept(n -> KS.main(() -> {
            s.descr = desc;
            msg(p, Fmt.GRAY + "Описание обновлено.");
        }));
    }

    public void disband(Player p) {
        Settlement s = of(p.getUniqueId());
        if (s == null || s.role(p.getUniqueId()) != Settlement.Role.OWNER) { msg(p, Fmt.RED + "Распустить поселение может только глава."); return; }
        disbandInternal(s, p.getUniqueId(), r -> {
            if (r == Eco.Result.OK) msg(p, Fmt.GRAY + "Поселение распущено. Казна возвращена главе.");
            else msg(p, Fmt.RED + "Не удалось распустить поселение, попробуй ещё раз.");
        });
    }

    public void adminDisband(String name, java.util.function.Consumer<String> reply) {
        Settlement s = byName(name);
        if (s == null) { reply.accept("Поселение не найдено."); return; }
        disbandInternal(s, s.owner, r -> reply.accept(r == Eco.Result.OK ? "Поселение «" + s.name + "» распущено, казна возвращена главе." : "Ошибка: " + r));
    }

    private void disbandInternal(Settlement s, UUID payTo, java.util.function.Consumer<Eco.Result> cb) {
        if (!busy.add(s.id)) return;
        final long treasury = s.treasury;
        plugin.eco().reward(Bukkit.getOfflinePlayer(payTo), treasury, "SETTLEMENT_DISBAND", "settle:" + s.id + ":disband", s.name, c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT treasury FROM settlements WHERE id=?")) {
                ps.setInt(1, s.id);
                try (ResultSet rs = ps.executeQuery()) { if (!rs.next() || rs.getLong(1) != treasury) return false; }
            }
            Db.update(c, "DELETE FROM settlement_members WHERE sid=?", s.id);
            Db.update(c, "DELETE FROM settlement_claims WHERE sid=?", s.id);
            Db.update(c, "DELETE FROM settlement_quests WHERE sid=?", s.id);
            return Db.update(c, "DELETE FROM settlements WHERE id=?", s.id) == 1;
        }, r -> {
            busy.remove(s.id);
            if (r == Eco.Result.OK || r == Eco.Result.FAILED) {
                for (UUID m : s.members.keySet()) memberOf.remove(m);
                claims.values().removeIf(v -> v == s.id);
                byId.remove(s.id);
                broadcastTo(s, Fmt.RED + "Поселение «" + Fmt.esc(s.name) + "» распущено.");
            }
            cb.accept(r);
        });
    }

    // ------------------------------------------------------------------ казна

    public void deposit(Player p, long amount) {
        Settlement s = of(p.getUniqueId());
        if (s == null) { msg(p, Fmt.RED + "Ты не состоишь в поселении."); return; }
        if (amount <= 0 || amount > 100_000_000) { msg(p, Fmt.RED + "Неверная сумма."); return; }
        final String uuid = p.getUniqueId().toString();
        plugin.eco().charge(p, amount, "SETTLEMENT_DEPOSIT", s.name, c -> {
            if (Db.update(c, "UPDATE settlements SET treasury=treasury+? WHERE id=?", amount, s.id) != 1) return false;
            Db.update(c, "INSERT INTO settlement_log(sid,uuid,amount,kind,at) VALUES(?,?,?,?,?)", s.id, uuid, amount, "DEPOSIT", System.currentTimeMillis());
            return true;
        }, r -> {
            if (r == Eco.Result.NO_MONEY) { msg(p, Fmt.RED + "Недостаточно KRY."); return; }
            if (r != Eco.Result.OK) { msg(p, Fmt.RED + "Операция не выполнена, деньги возвращены."); return; }
            s.treasury += amount;
            broadcastTo(s, Fmt.LIGHT + Fmt.esc(p.getName()) + Fmt.GRAY + " пополнил казну на " + Fmt.GOLD + Fmt.kry(amount) + Fmt.GRAY + ". В казне: " + Fmt.GOLD + Fmt.kry(s.treasury));
            KS.coin(p);
        });
    }

    public void withdraw(Player p, long amount) {
        Settlement s = of(p.getUniqueId());
        if (s == null || s.role(p.getUniqueId()) != Settlement.Role.OWNER) { msg(p, Fmt.RED + "Снимать деньги из казны может только глава."); return; }
        if (amount <= 0 || amount > s.treasury) { msg(p, Fmt.RED + "В казне только " + Fmt.kry(s.treasury) + "."); return; }
        final String uuid = p.getUniqueId().toString();
        plugin.eco().reward(p, amount, "SETTLEMENT_WITHDRAW", "settle:" + s.id + ":w:" + UUID.randomUUID(), s.name, c -> {
            if (Db.update(c, "UPDATE settlements SET treasury=treasury-? WHERE id=? AND treasury>=?", amount, s.id, amount) != 1) return false;
            Db.update(c, "INSERT INTO settlement_log(sid,uuid,amount,kind,at) VALUES(?,?,?,?,?)", s.id, uuid, -amount, "WITHDRAW", System.currentTimeMillis());
            return true;
        }, r -> {
            if (r == Eco.Result.OK || r == Eco.Result.FAILED) s.treasury -= amount;
            if (r == Eco.Result.OK) {
                broadcastTo(s, Fmt.LIGHT + Fmt.esc(p.getName()) + Fmt.GRAY + " снял из казны " + Fmt.GOLD + Fmt.kry(amount) + Fmt.GRAY + ". В казне: " + Fmt.GOLD + Fmt.kry(s.treasury));
                KS.coin(p);
            } else if (r == Eco.Result.GUARD_FAILED) msg(p, Fmt.RED + "В казне недостаточно средств.");
            else msg(p, Fmt.RED + "Ошибка операции: " + r);
        });
    }

    // ------------------------------------------------------------------ территория

    public String claimProblem(Player p, Location l) {
        World w = l.getWorld();
        if (!cfg().getStringList("settlements.allowed-worlds").contains(w.getName())) return "В этом мире нельзя занимать территорию.";
        double r = cfg().getDouble("settlements.spawn-protection-radius", 200);
        Location spawn = w.getSpawnLocation();
        if (r > 0 && Math.abs(spawn.getX() - l.getX()) < r + 16 && Math.abs(spawn.getZ() - l.getZ()) < r + 16) return "Слишком близко к спавну.";
        List<?> zones = cfg().getList("settlements.protected-zones");
        if (zones != null) {
            for (Object o : zones) {
                if (!(o instanceof Map<?, ?> z)) continue;
                String zw = String.valueOf(z.get("world"));
                if (!zw.equals(w.getName())) continue;
                double zx = toD(z.get("x")), zz = toD(z.get("z")), zr = toD(z.get("radius"));
                if (Math.abs(zx - l.getX()) < zr + 16 && Math.abs(zz - l.getZ()) < zr + 16) return "Это защищённая зона сервера.";
            }
        }
        if (Bukkit.getPluginManager().isPluginEnabled("WorldGuard")) {
            try {
                if (WorldGuardHook.overlaps(w, l.getBlockX() >> 4, l.getBlockZ() >> 4)) return "Здесь регион WorldGuard (защита сервера).";
            } catch (Throwable t) {
                plugin.getLogger().warning("[Поселения] Проверка WorldGuard не удалась: " + t);
                return "Не удалось проверить защиту сервера, попробуй позже.";
            }
        }
        return null;
    }

    private static double toD(Object o) {
        if (o instanceof Number n) return n.doubleValue();
        try { return Double.parseDouble(String.valueOf(o)); } catch (Exception e) { return 0; }
    }

    public void claimHere(Player p) {
        Settlement s = of(p.getUniqueId());
        if (s == null || !s.canManage(p.getUniqueId())) { msg(p, Fmt.RED + "Занимать территорию могут глава и старейшины."); return; }
        Location l = p.getLocation();
        ChunkKey k = ChunkKey.of(l);
        Settlement other = at(k);
        if (other != null) { msg(p, Fmt.RED + (other == s ? "Этот чанк уже ваш." : "Этот чанк занят поселением «" + Fmt.esc(other.name) + "».")); return; }
        String problem = claimProblem(p, l);
        if (problem != null) { msg(p, Fmt.RED + problem); return; }
        if (s.claims >= maxClaims(s)) { msg(p, Fmt.RED + "Лимит территории: " + maxClaims(s) + " чанков. Больше жителей и уровень — больше земли."); return; }
        if (s.claims > 0 && !adjacent(s, k)) { msg(p, Fmt.RED + "Новый чанк должен граничить с территорией поселения."); return; }
        long cost = cfg().getLong("settlements.claim-cost", 200);
        if (s.claims == 0) cost = 0; // первый чанк бесплатно
        final long price = cost;
        final String uuid = p.getUniqueId().toString();
        plugin.db().tx(c -> {
            if (price > 0 && Db.update(c, "UPDATE settlements SET treasury=treasury-? WHERE id=? AND treasury>=?", price, s.id, price) != 1) { c.rollback(); return 1; }
            if (Db.update(c, "INSERT INTO settlement_claims(world,cx,cz,sid,claimed) VALUES(?,?,?,?,?) ON CONFLICT DO NOTHING", k.world(), k.x(), k.z(), s.id, System.currentTimeMillis()) != 1) {
                c.rollback();
                return 2;
            }
            if (price > 0) Db.update(c, "INSERT INTO settlement_log(sid,uuid,amount,kind,at) VALUES(?,?,?,?,?)", s.id, uuid, -price, "CLAIM", System.currentTimeMillis());
            return 0;
        }).thenAccept(code -> KS.main(() -> {
            if (code == 1) { msg(p, Fmt.RED + "В казне нужно " + Fmt.kry(price) + " (пополни: /settlement deposit <сумма>)."); return; }
            if (code == 2) { msg(p, Fmt.RED + "Чанк уже занят."); return; }
            claims.put(k, s.id);
            s.claims++;
            s.treasury -= price;
            msg(p, Fmt.GREEN + "Чанк занят! " + Fmt.GRAY + "Территория: " + s.claims + "/" + maxClaims(s) + (price > 0 ? ", списано из казны " + Fmt.kry(price) : " (первый — бесплатно)"));
            showBorder(p, k);
            KS.success(p);
        }));
    }

    private boolean adjacent(Settlement s, ChunkKey k) {
        int[][] d = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] o : d) {
            Integer id = claims.get(new ChunkKey(k.world(), k.x() + o[0], k.z() + o[1]));
            if (id != null && id == s.id) return true;
        }
        return false;
    }

    public void unclaimHere(Player p) {
        Settlement s = of(p.getUniqueId());
        if (s == null || !s.canManage(p.getUniqueId())) { msg(p, Fmt.RED + "Освобождать территорию могут глава и старейшины."); return; }
        ChunkKey k = ChunkKey.of(p.getLocation());
        if (at(k) != s) { msg(p, Fmt.RED + "Этот чанк не принадлежит вашему поселению."); return; }
        plugin.db().submit(c -> Db.update(c, "DELETE FROM settlement_claims WHERE world=? AND cx=? AND cz=? AND sid=?", k.world(), k.x(), k.z(), s.id)).thenAccept(n -> KS.main(() -> {
            if (n == 0) return;
            claims.remove(k);
            s.claims--;
            msg(p, Fmt.GRAY + "Чанк освобождён. Территория: " + s.claims + "/" + maxClaims(s));
        }));
    }

    public void showBorder(Player p, ChunkKey k) {
        World w = p.getWorld();
        int x0 = k.x() << 4, z0 = k.z() << 4;
        double y = p.getLocation().getY() + 1;
        org.bukkit.Particle.DustOptions dust = new org.bukkit.Particle.DustOptions(org.bukkit.Color.fromRGB(245, 197, 66), 1.2f);
        for (int i = 0; i <= 16; i++) {
            p.spawnParticle(org.bukkit.Particle.DUST, x0 + i, y, z0, 1, dust);
            p.spawnParticle(org.bukkit.Particle.DUST, x0 + i, y, z0 + 16, 1, dust);
            p.spawnParticle(org.bukkit.Particle.DUST, x0, y, z0 + i, 1, dust);
            p.spawnParticle(org.bukkit.Particle.DUST, x0 + 16, y, z0 + i, 1, dust);
        }
    }

    public List<ChunkKey> claimsOf(Settlement s) {
        List<ChunkKey> out = new ArrayList<>();
        for (Map.Entry<ChunkKey, Integer> e : claims.entrySet()) if (e.getValue() == s.id) out.add(e.getKey());
        return out;
    }

    public boolean isClaimed(Chunk ch) {
        return claims.containsKey(new ChunkKey(ch.getWorld().getName(), ch.getX(), ch.getZ()));
    }

    // ------------------------------------------------------------------ общие задания и уровень

    private String qkey(Settlement s, QuestDef d, String period) { return s.id + "|" + d.id() + "|" + period; }

    public long questTotal(Settlement s, QuestDef d) {
        return questTotals.getOrDefault(qkey(s, d, plugin.quests().period(d.category())), 0L);
    }

    public boolean questDone(Settlement s, QuestDef d) {
        return questDone.contains(qkey(s, d, plugin.quests().period(d.category())));
    }

    public void questProgress(Player p, QuestDef d, String period, long amount) {
        Settlement s = of(p.getUniqueId());
        if (s == null) return;
        String k = qkey(s, d, period);
        if (questDone.contains(k)) return;
        long total = Math.min(d.amount(), questTotals.getOrDefault(k, 0L) + amount);
        questTotals.put(k, total);
        questDirty.add(k);
        if (total < d.amount()) return;
        questDone.add(k);
        final long reward = d.reward(), xp = d.xp();
        plugin.db().tx(c -> {
            int n = Db.update(c, "INSERT INTO settlement_quests(sid,quest,period,total,done) VALUES(?,?,?,?,1) " +
                    "ON CONFLICT(sid,quest,period) DO UPDATE SET total=excluded.total, done=1 WHERE settlement_quests.done=0", s.id, d.id(), period, total);
            if (n != 1) return false;
            Db.update(c, "UPDATE settlements SET treasury=treasury+?, xp=xp+?, quests_done=quests_done+1 WHERE id=?", reward, xp, s.id);
            Db.update(c, "INSERT INTO settlement_log(sid,uuid,amount,kind,at) VALUES(?,?,?,?,?)", s.id, null, reward, "QUEST:" + d.id(), System.currentTimeMillis());
            return true;
        }).thenAccept(ok -> KS.main(() -> {
            if (!ok) return;
            s.treasury += reward;
            s.questsDone++;
            broadcastTo(s, Fmt.GOLD + "✦ Общее задание выполнено: " + Fmt.LIGHT + d.name() + Fmt.GRAY + ". В казну: " + Fmt.GOLD + "+" + Fmt.kry(reward) + Fmt.GRAY + ", опыт поселения +" + xp);
            addXp(s, xp, false);
        }));
    }

    /** Опыт поселения. persist=false если xp уже записан в БД вызывающим кодом. */
    public void addXp(Settlement s, long xp, boolean persist) {
        int before = s.level;
        s.xp += xp;
        int lvl = (int) Math.min(maxLevel(), 1 + s.xp / Math.max(1, xpPerLevel()));
        final long newXp = s.xp;
        if (lvl != s.level) s.level = lvl;
        final int newLevel = s.level;
        plugin.db().run(c -> {
            if (persist) Db.update(c, "UPDATE settlements SET xp=?, level=? WHERE id=?", newXp, newLevel, s.id);
            else Db.update(c, "UPDATE settlements SET level=? WHERE id=?", newLevel, s.id);
        });
        if (newLevel > before) {
            broadcastTo(s, Fmt.GOLD + "✦ Поселение достигло " + newLevel + " уровня! " + Fmt.GRAY + "Больше жителей и территории.");
            Bukkit.broadcast(Fmt.msg(Fmt.GRAY + "Поселение " + Fmt.GOLD + "«" + Fmt.esc(s.name) + "»" + Fmt.GRAY + " достигло " + Fmt.LIGHT + newLevel + " уровня" + Fmt.GRAY + "!"));
        }
    }

    public void flush() {
        if (questDirty.isEmpty()) return;
        List<Object[]> rows = new ArrayList<>();
        for (String k : questDirty) {
            String[] parts = k.split("\\|", 3);
            rows.add(new Object[]{Integer.parseInt(parts[0]), parts[1], parts[2], questTotals.getOrDefault(k, 0L)});
        }
        questDirty.clear();
        plugin.db().run(c -> {
            for (Object[] r : rows) Db.update(c, "INSERT INTO settlement_quests(sid,quest,period,total,done) VALUES(?,?,?,?,0) " +
                    "ON CONFLICT(sid,quest,period) DO UPDATE SET total=MAX(settlement_quests.total, excluded.total)", r);
        });
    }

    public void broadcastTo(Settlement s, String text) {
        for (UUID id : s.members.keySet()) {
            Player m = Bukkit.getPlayer(id);
            if (m != null) m.sendMessage(Fmt.mm(Fmt.GOLD + "[" + Fmt.esc(s.name) + "] " + Fmt.GRAY + text));
        }
    }

    /** Для админов: обновить имя жителя после смены ника. */
    public void touchName(Player p) {
        Settlement s = of(p.getUniqueId());
        if (s == null) return;
        String old = s.memberNames.get(p.getUniqueId());
        if (p.getName().equals(old)) return;
        s.memberNames.put(p.getUniqueId(), p.getName());
        plugin.db().run(c -> Db.update(c, "UPDATE settlement_members SET name=? WHERE uuid=?", p.getName(), p.getUniqueId().toString()));
    }
}

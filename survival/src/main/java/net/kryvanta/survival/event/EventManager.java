package net.kryvanta.survival.event;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Db;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.core.PlayerState;
import net.kryvanta.survival.core.Worlds;
import net.kryvanta.survival.quest.QuestType;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Планировщик и управление глобальными событиями. Одновременно идёт не больше одного события. */
public final class EventManager {
    private final KSPlugin plugin;
    private final Random rnd = new Random();
    private World eventsWorld;
    private GameEvent current;
    private long nextAuto;
    private boolean pendingBloodMoon;
    private long lastBloodMoonCheckDay = -1;
    private String lastFixedKey = "";
    private final Map<EventType, Long> lastRun = new EnumMap<>(EventType.class);
    private long lastStreamStart;

    public EventManager(KSPlugin plugin) { this.plugin = plugin; }

    public void init() {
        if (!plugin.getConfig().getBoolean("events.enabled", true)) return;
        eventsWorld = Worlds.ensure(plugin.getConfig().getString("events.world", "kryvanta_events"), false);
        if (eventsWorld != null) Arenas.ensureBuilt(plugin, eventsWorld);
        scheduleNext();
        KS.timer(40, 20, this::tick);
    }

    public World eventsWorld() { return eventsWorld; }

    public boolean isEventsWorld(World w) { return eventsWorld != null && eventsWorld.equals(w); }

    public GameEvent current() { return current; }

    public long nextAutoAt() { return nextAuto; }

    private void scheduleNext() {
        long min = plugin.getConfig().getLong("events.auto.interval-min-minutes", 90);
        long max = Math.max(min, plugin.getConfig().getLong("events.auto.interval-max-minutes", 150));
        nextAuto = System.currentTimeMillis() + (min + (long) (rnd.nextDouble() * (max - min))) * 60_000L;
    }

    private GameEvent create(EventType t) {
        return switch (t) {
            case METEOR -> new MeteorEvent(plugin, this);
            case BLOOD_MOON -> new BloodMoonEvent(plugin, this);
            case SIEGE -> new SiegeEvent(plugin, this);
            case RARE_MINE -> new RareMineEvent(plugin, this);
            case WORLD_BOSS -> new WorldBossEvent(plugin, this);
        };
    }

    public boolean typeEnabled(EventType t) {
        return plugin.getConfig().getBoolean("events.types." + t.key() + ".enabled", true);
    }

    /** Запуск события. sender может быть null (автозапуск). */
    public boolean start(EventType t, String source, CommandSender sender) {
        if (eventsWorld == null && t.arena) { reply(sender, "Мир событий не создан (events.enabled = false?)."); return false; }
        if (current != null) { reply(sender, "Сейчас уже идёт событие: " + current.type.label); return false; }
        if (!typeEnabled(t)) { reply(sender, "Событие " + t.label + " выключено в конфиге."); return false; }
        GameEvent ev = create(t);
        StringBuilder why = new StringBuilder();
        if (!ev.canStart(why)) {
            if (t == EventType.BLOOD_MOON && sender != null) {
                pendingBloodMoon = true;
                reply(sender, "Кровавая луна начнётся с наступлением ночи.");
                return true;
            }
            reply(sender, "Нельзя запустить " + t.label + ": " + why);
            return false;
        }
        ev.startedAt = System.currentTimeMillis();
        if (!ev.start()) { reply(sender, "Не удалось запустить событие."); return false; }
        ev.running = true;
        current = ev;
        lastRun.put(t, ev.startedAt);
        final long started = ev.startedAt;
        plugin.db().submit(c -> {
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO event_log(type,started,result) VALUES(?,?,'RUNNING')", Statement.RETURN_GENERATED_KEYS)) {
                Db.bind(ps, t.name(), started);
                ps.executeUpdate();
                try (ResultSet rs = ps.getGeneratedKeys()) { return rs.next() ? rs.getLong(1) : 0L; }
            }
        }).thenAccept(id -> KS.main(() -> ev.logId = id));
        plugin.getLogger().info("[События] Запущено " + t.name() + " (" + source + ")");
        plugin.discord().announce(t.label + " на KRYVANTA!", Fmt.MM.stripTags(t.about) + (t.arena ? "\nЗаходи в игру: /events" : ""), 0xF5C542);
        reply(sender, "Событие " + t.label + " запущено.");
        return true;
    }

    private static void reply(CommandSender s, String msg) { if (s != null) s.sendMessage(Fmt.msg(msg)); }

    public void stopCurrent(boolean success) {
        if (current != null) current.finish(success);
    }

    /**
     * Вызывается событием при завершении: выплаты, статистика, задания, журнал, возврат игроков.
     * rewards — KRY каждому, items — предметы (выдаются только тем, кто онлайн).
     */
    public void complete(GameEvent ev, boolean success, Map<UUID, Long> rewards, Map<UUID, List<ItemStack>> items) {
        if (current != ev) return;
        ev.running = false;
        current = null;
        ev.hideBarAll();
        Set<UUID> participants = new HashSet<>(ev.scores.keySet());
        participants.addAll(ev.joined);
        long minScore = plugin.getConfig().getLong("events.min-score-for-participation", 1);
        for (UUID id : participants) {
            boolean counts = ev.joined.contains(id) || ev.scores.getOrDefault(id, 0L) >= minScore;
            if (!counts) continue;
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                PlayerState s = plugin.players().get(p);
                s.eventsJoined++;
                s.dirty = true;
                plugin.quests().progress(p, QuestType.EVENT, ev.type.name(), 1);
            } else {
                final String uid = id.toString();
                plugin.db().run(c -> Db.update(c, "UPDATE players SET events_joined=events_joined+1 WHERE uuid=?", uid));
            }
        }
        for (Map.Entry<UUID, Long> e : rewards.entrySet()) {
            if (e.getValue() <= 0) continue;
            UUID id = e.getKey();
            long amount = e.getValue();
            String ref = "event:" + ev.type.name() + ":" + ev.startedAt + ":" + id;
            plugin.eco().reward(Bukkit.getOfflinePlayer(id), amount, "EVENT", ref, ev.type.name(), null, r -> {
                Player p = Bukkit.getPlayer(id);
                if (p != null && r == net.kryvanta.survival.core.Eco.Result.OK) {
                    p.sendMessage(Fmt.msg(Fmt.GOLD + "Награда за событие " + ev.type.label + ": " + Fmt.GOLD + "+" + Fmt.kry(amount)));
                    KS.coin(p);
                }
            });
        }
        for (Map.Entry<UUID, List<ItemStack>> e : items.entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            if (p == null) continue;
            for (ItemStack it : e.getValue()) for (ItemStack left : p.getInventory().addItem(it).values()) p.getWorld().dropItemNaturally(p.getLocation(), left);
        }
        for (UUID id : participants) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) plugin.achievements().check(p);
        }
        final long logId = ev.logId;
        final String result = success ? "SUCCESS" : "FAIL";
        final int count = participants.size();
        final List<Object[]> parts = new ArrayList<>();
        for (UUID id : participants) parts.add(new Object[]{logId, id.toString(), ev.names.getOrDefault(id, "?"), ev.scores.getOrDefault(id, 0L), rewards.getOrDefault(id, 0L)});
        plugin.db().run(c -> {
            Db.update(c, "UPDATE event_log SET ended=?, result=?, participants=? WHERE id=?", System.currentTimeMillis(), result, count, logId);
            for (Object[] r : parts) Db.update(c, "INSERT OR IGNORE INTO event_part(event_id,uuid,name,score,reward) VALUES(?,?,?,?,?)", r);
        });
        if (ev.type.arena) {
            List<UUID> toReturn = new ArrayList<>(ev.joined);
            KS.later(20L * plugin.getConfig().getLong("events.return-delay-seconds", 10), () -> {
                for (UUID id : toReturn) {
                    Player p = Bukkit.getPlayer(id);
                    if (p != null && isEventsWorld(p.getWorld())) plugin.returns().sendBack(p);
                }
            });
        }
        plugin.discord().announce(ev.type.label + (success ? " — победа!" : " — завершено"),
                "Участников: " + count + (success ? ". Спасибо всем, кто участвовал!" : "."), success ? 0x7CFC8A : 0xB4B4B4);
        plugin.getLogger().info("[События] Завершено " + ev.type.name() + ": " + result + ", участников " + count);
        scheduleNext();
    }

    // ------------------------------------------------------------------ участие в аренах

    public void join(Player p) {
        GameEvent ev = current;
        if (ev == null || !ev.joinable()) { p.sendMessage(Fmt.msg(Fmt.RED + "Сейчас нет события, к которому можно присоединиться.")); return; }
        if (ev.isParticipant(p.getUniqueId()) && isEventsWorld(p.getWorld())) return;
        if (plugin.dungeons().isDungeonWorld(p.getWorld())) { p.sendMessage(Fmt.msg(Fmt.RED + "Сначала выйди из подземелья.")); return; }
        if (p.getGameMode() == GameMode.SPECTATOR) return;
        if (!isEventsWorld(p.getWorld())) plugin.returns().remember(p, "event");
        ev.join(p);
    }

    public void leave(Player p) {
        GameEvent ev = current;
        if (ev != null) ev.leave(p);
        if (isEventsWorld(p.getWorld())) plugin.returns().sendBack(p);
    }

    // ------------------------------------------------------------------ таймер

    private void tick() {
        GameEvent ev = current;
        if (ev != null && ev.running) {
            try {
                ev.tick();
                if (ev.running && ev.endsAt > 0 && System.currentTimeMillis() >= ev.endsAt) ev.finish(false);
            } catch (Throwable t) {
                plugin.getLogger().warning("[События] Ошибка в событии " + ev.type + ": " + t);
                t.printStackTrace();
                try { ev.finish(false); } catch (Throwable ignored) { current = null; }
            }
            return;
        }
        bloodMoonCheck();
        fixedSchedule();
        if (!plugin.getConfig().getBoolean("events.auto.enabled", true)) return;
        if (System.currentTimeMillis() < nextAuto) return;
        int h = plugin.periods().hour();
        List<Integer> quiet = plugin.getConfig().getIntegerList("events.auto.quiet-hours");
        if (quiet.size() == 2 && inQuiet(h, quiet.get(0), quiet.get(1))) { scheduleNext(); return; }
        if (activePlayers() < plugin.getConfig().getInt("events.auto.min-players", 2)) { nextAuto = System.currentTimeMillis() + 5 * 60_000L; return; }
        EventType t = pickWeighted();
        if (t == null || !start(t, "auto", null)) nextAuto = System.currentTimeMillis() + 10 * 60_000L;
    }

    private static boolean inQuiet(int h, int from, int to) {
        return from <= to ? h >= from && h < to : h >= from || h < to;
    }

    private int activePlayers() {
        int n = 0;
        for (Player p : Bukkit.getOnlinePlayers()) if (!plugin.activity().isAfk(p) && p.getGameMode() == GameMode.SURVIVAL) n++;
        return n;
    }

    private EventType pickWeighted() {
        List<EventType> pool = new ArrayList<>();
        List<Integer> w = new ArrayList<>();
        int total = 0;
        for (EventType t : EventType.values()) {
            if (t == EventType.BLOOD_MOON || !typeEnabled(t)) continue;
            int weight = plugin.getConfig().getInt("events.types." + t.key() + ".weight", 10);
            if (weight <= 0) continue;
            StringBuilder why = new StringBuilder();
            if (!create(t).canStart(why)) continue;
            pool.add(t);
            w.add(weight);
            total += weight;
        }
        if (total == 0) return null;
        int r = rnd.nextInt(total);
        for (int i = 0; i < pool.size(); i++) { r -= w.get(i); if (r < 0) return pool.get(i); }
        return pool.get(0);
    }

    private void fixedSchedule() {
        List<String> sched = plugin.getConfig().getStringList("events.schedule");
        if (sched.isEmpty()) return;
        int h = plugin.periods().hour(), m = plugin.periods().minute();
        String now = String.format(Locale.ROOT, "%02d:%02d", h, m);
        String key = plugin.periods().day() + " " + now;
        if (key.equals(lastFixedKey)) return;
        for (String line : sched) {
            String[] parts = line.trim().split("\\s+");
            if (parts.length != 2 || !parts[0].equals(now)) continue;
            EventType t = EventType.parse(parts[1]);
            if (t == null) continue;
            lastFixedKey = key;
            start(t, "schedule", null);
            return;
        }
    }

    private void bloodMoonCheck() {
        World w = Bukkit.getWorld(plugin.getConfig().getString("worlds.main", "world"));
        if (w == null || !typeEnabled(EventType.BLOOD_MOON)) return;
        long time = w.getTime();
        if (time < 13000 || time > 13600) return;
        long day = w.getFullTime() / 24000L;
        if (day == lastBloodMoonCheckDay) return;
        lastBloodMoonCheckDay = day;
        double chance = plugin.getConfig().getDouble("events.types.blood_moon.chance-per-night", 0.12);
        boolean go = pendingBloodMoon || (plugin.getConfig().getBoolean("events.auto.enabled", true) && rnd.nextDouble() < chance
                && activePlayers() >= plugin.getConfig().getInt("events.auto.min-players", 2));
        if (go) {
            pendingBloodMoon = false;
            start(EventType.BLOOD_MOON, "night", null);
        }
    }

    /** Запуск события зрителями стрима (KRYVANTA LIVE через консоль). Ограничено списком и перезарядкой. */
    public void streamStart(EventType t, String viewer, CommandSender sender) {
        List<String> allowed = plugin.getConfig().getStringList("stream.allowed-events");
        if (!allowed.contains(t.key())) { reply(sender, "Это событие нельзя запускать со стрима."); return; }
        long cd = plugin.getConfig().getLong("stream.cooldown-minutes", 30) * 60_000L;
        if (System.currentTimeMillis() - lastStreamStart < cd) {
            reply(sender, "Стрим-событие на перезарядке ещё " + Fmt.duration(cd - (System.currentTimeMillis() - lastStreamStart)));
            return;
        }
        if (start(t, "stream:" + viewer, sender)) {
            lastStreamStart = System.currentTimeMillis();
            String who = viewer == null || viewer.isBlank() ? "Зритель" : viewer.replaceAll("[^\\p{L}\\p{N}_. ]", "");
            if (who.length() > 24) who = who.substring(0, 24);
            Bukkit.broadcast(Fmt.msg(Fmt.AQUA + "📺 " + Fmt.esc(who) + Fmt.GRAY + " из эфира KRYVANTA LIVE запустил событие " + Fmt.GOLD + t.label + Fmt.GRAY + "!"));
        }
    }

    public void announceTitle(String title, String sub, List<Player> to) {
        Title tt = Title.title(Fmt.mm(title), Fmt.mm(sub), Title.Times.times(Duration.ofMillis(400), Duration.ofSeconds(3), Duration.ofMillis(800)));
        for (Player p : to) p.showTitle(tt);
    }

    public long lastRun(EventType t) { return lastRun.getOrDefault(t, 0L); }

    /** Выключение сервера: событие прерывается без наград, игроки возвращаются сразу. */
    public void shutdown() {
        GameEvent ev = current;
        if (ev == null) return;
        current = null;
        ev.running = false;
        try { ev.abort(); } catch (Throwable ignored) {}
        for (UUID id : ev.joined) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && isEventsWorld(p.getWorld())) plugin.returns().sendBackNow(p);
        }
        final long logId = ev.logId;
        plugin.db().run(c -> Db.update(c, "UPDATE event_log SET ended=?, result='ABORTED' WHERE id=?", System.currentTimeMillis(), logId));
    }
}

package net.kryvanta.survival.core;

import net.kryvanta.survival.KSPlugin;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/** Загрузка/сохранение данных игроков. Онлайн-игроки кешируются. */
public final class PlayerStore {
    private final KSPlugin plugin;
    private final Map<UUID, PlayerState> online = new ConcurrentHashMap<>();

    public PlayerStore(KSPlugin plugin) { this.plugin = plugin; }

    public PlayerState get(Player p) {
        PlayerState s = online.get(p.getUniqueId());
        if (s == null) {
            // Плагин мог быть перезагружен при игроках онлайн — грузим синхронно, это редкий случай.
            s = plugin.db().sync(c -> read(c, p.getUniqueId(), p.getName(), true), 10);
            online.put(p.getUniqueId(), s);
        }
        s.name = p.getName();
        return s;
    }

    public PlayerState cached(UUID id) { return online.get(id); }

    public Collection<PlayerState> all() { return online.values(); }

    /** Вызывается из AsyncPlayerPreLoginEvent (асинхронный поток). */
    public void preload(UUID id, String name) {
        PlayerState s = plugin.db().sync(c -> read(c, id, name, true), 10);
        online.put(id, s);
    }

    public CompletableFuture<PlayerState> loadOffline(UUID id, String name) {
        PlayerState cached = online.get(id);
        if (cached != null) return CompletableFuture.completedFuture(cached);
        return plugin.db().submit(c -> read(c, id, name, false));
    }

    /** Найти UUID по нику среди известных плагину игроков. */
    public CompletableFuture<UUID> findByName(String name) {
        return plugin.db().submit(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT uuid FROM players WHERE name_lc=? ORDER BY last_seen DESC LIMIT 1")) {
                ps.setString(1, name.toLowerCase());
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? UUID.fromString(rs.getString(1)) : null;
                }
            }
        });
    }

    private PlayerState read(Connection c, UUID id, String name, boolean create) throws SQLException {
        PlayerState s = new PlayerState(id, name);
        Periods per = plugin.periods();
        boolean found = false;
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM players WHERE uuid=?")) {
            ps.setString(1, id.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    found = true;
                    if (name == null) s.name = rs.getString("name");
                    s.firstSeen = rs.getLong("first_seen");
                    s.lastSeen = rs.getLong("last_seen");
                    s.questXp = rs.getLong("quest_xp");
                    s.questsDone = rs.getLong("quests_done");
                    s.dailyDone = rs.getLong("daily_done");
                    s.votes = rs.getLong("votes");
                    s.rep = rs.getLong("rep");
                    s.eventsJoined = rs.getLong("events_joined");
                    s.dungeonsDone = rs.getLong("dungeons_done");
                    s.bossKills = rs.getLong("boss_kills");
                    s.contractsDone = rs.getLong("contracts_done");
                    s.meteors = rs.getLong("meteors");
                    s.activeMinutes = rs.getLong("active_minutes");
                    s.newbieHelps = rs.getLong("newbie_helps");
                    s.title = rs.getString("title");
                    s.profession = rs.getString("profession");
                    s.profChanged = rs.getLong("prof_changed");
                }
            }
        }
        s.loadedFromDb = found;
        if (!found && create) {
            long now = System.currentTimeMillis();
            s.firstSeen = now;
            Db.update(c, "INSERT OR IGNORE INTO players(uuid,name,name_lc,first_seen,last_seen) VALUES(?,?,?,?,?)",
                    id.toString(), name, name == null ? null : name.toLowerCase(), now, now);
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT prof,xp,day,day_xp FROM prof_xp WHERE uuid=?")) {
            ps.setString(1, id.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    PlayerState.ProfXp px = s.profXp(rs.getString(1));
                    px.xp = rs.getLong(2);
                    px.day = rs.getString(3) == null ? "" : rs.getString(3);
                    px.dayXp = rs.getLong(4);
                }
            }
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT ach FROM achievements WHERE uuid=?")) {
            ps.setString(1, id.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) s.achievements.add(rs.getString(1));
            }
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT quest,period,progress,claimed FROM quest_progress WHERE uuid=? AND period IN (?,?,?)")) {
            ps.setString(1, id.toString());
            ps.setString(2, per.day());
            ps.setString(3, per.week());
            ps.setString(4, "once");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    PlayerState.QP q = s.qp(rs.getString(1), rs.getString(2));
                    q.progress = rs.getLong(3);
                    q.claimed = rs.getInt(4) == 1;
                    q.notified = true;
                }
            }
        }
        s.activityDay = per.day();
        try (PreparedStatement ps = c.prepareStatement("SELECT minutes FROM daily_activity WHERE uuid=? AND day=?")) {
            ps.setString(1, id.toString());
            ps.setString(2, s.activityDay);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) s.activityMinutes = rs.getLong(1);
            }
        }
        return s;
    }

    /** Сохранить (снимок делается в текущем потоке — вызывать из основного). */
    public void save(PlayerState s) {
        final String uuid = s.uuid.toString();
        final Object[] row = {s.name, s.name == null ? null : s.name.toLowerCase(), s.lastSeen, s.questXp, s.questsDone, s.dailyDone, s.votes, s.rep,
                s.eventsJoined, s.dungeonsDone, s.bossKills, s.contractsDone, s.meteors, s.activeMinutes, s.newbieHelps, s.title, s.profession, s.profChanged, uuid};
        final boolean main = s.dirty;
        s.dirty = false;
        final List<Object[]> qps = new ArrayList<>();
        for (PlayerState.QP q : s.quests.values()) {
            if (!q.dirty) continue;
            q.dirty = false;
            qps.add(new Object[]{uuid, q.quest, q.period, q.progress, q.claimed ? 1 : 0});
        }
        final List<Object[]> profs = new ArrayList<>();
        for (Map.Entry<String, PlayerState.ProfXp> e : s.prof.entrySet()) {
            PlayerState.ProfXp px = e.getValue();
            if (!px.dirty) continue;
            px.dirty = false;
            profs.add(new Object[]{uuid, e.getKey(), px.xp, px.day, px.dayXp});
        }
        final Object[] act = s.activityDirty ? new Object[]{uuid, s.activityDay, s.activityMinutes} : null;
        s.activityDirty = false;
        if (!main && qps.isEmpty() && profs.isEmpty() && act == null) return;
        plugin.db().run(c -> {
            if (main) {
                Db.update(c, "INSERT OR IGNORE INTO players(uuid,name,name_lc,first_seen,last_seen) VALUES(?,?,?,?,?)",
                        uuid, row[0], row[1], System.currentTimeMillis(), row[2]);
                Db.update(c, "UPDATE players SET name=?,name_lc=?,last_seen=?,quest_xp=?,quests_done=?,daily_done=?,votes=?,rep=?," +
                        "events_joined=?,dungeons_done=?,boss_kills=?,contracts_done=?,meteors=?,active_minutes=?,newbie_helps=?,title=?,profession=?,prof_changed=? WHERE uuid=?", row);
            }
            for (Object[] q : qps) {
                Db.update(c, "INSERT INTO quest_progress(uuid,quest,period,progress,claimed) VALUES(?,?,?,?,?) " +
                        "ON CONFLICT(uuid,quest,period) DO UPDATE SET progress=MAX(progress,excluded.progress), claimed=MAX(claimed,excluded.claimed)", q);
            }
            for (Object[] p : profs) {
                Db.update(c, "INSERT INTO prof_xp(uuid,prof,xp,day,day_xp) VALUES(?,?,?,?,?) ON CONFLICT(uuid,prof) DO UPDATE SET xp=excluded.xp, day=excluded.day, day_xp=excluded.day_xp", p);
            }
            if (act != null) {
                Db.update(c, "INSERT INTO daily_activity(uuid,day,minutes) VALUES(?,?,?) ON CONFLICT(uuid,day) DO UPDATE SET minutes=excluded.minutes", act);
            }
        });
    }

    public void saveAll() {
        for (PlayerState s : online.values()) save(s);
    }

    public void unload(UUID id) {
        PlayerState s = online.remove(id);
        if (s != null) {
            s.lastSeen = System.currentTimeMillis();
            s.dirty = true;
            save(s);
        }
    }

    public boolean isOnlineCached(UUID id) {
        return online.containsKey(id) && Bukkit.getPlayer(id) != null;
    }
}

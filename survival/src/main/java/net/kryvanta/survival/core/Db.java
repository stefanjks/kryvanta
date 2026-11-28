package net.kryvanta.survival.core;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * SQLite в одном потоке. Все запросы идут последовательно через один поток,
 * поэтому проверки «уже выдано / уже оплачено» внутри транзакции атомарны.
 */
public final class Db {
    @FunctionalInterface public interface Fn<T> { T apply(Connection c) throws SQLException; }
    @FunctionalInterface public interface Run { void run(Connection c) throws SQLException; }

    private final Logger log;
    private final ExecutorService exec;
    private Connection conn;

    public Db(File file, Logger log) throws SQLException {
        this.log = log;
        this.exec = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "KryvantaSurvival-DB");
            t.setDaemon(true);
            return t;
        });
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new SQLException("SQLite JDBC driver not found", e);
        }
        String url = "jdbc:sqlite:" + file.getAbsolutePath();
        try {
            exec.submit(() -> {
                conn = DriverManager.getConnection(url);
                try (Statement st = conn.createStatement()) {
                    st.execute("PRAGMA journal_mode=WAL");
                    st.execute("PRAGMA synchronous=NORMAL");
                    st.execute("PRAGMA busy_timeout=5000");
                    st.execute("PRAGMA foreign_keys=ON");
                }
                return null;
            }).get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new SQLException("Cannot open database", e);
        }
    }

    /** Для тестов: готовое соединение (например, in-memory). */
    public Db(Connection c, Logger log) {
        this.log = log;
        this.exec = Executors.newSingleThreadExecutor();
        this.conn = c;
    }

    public <T> CompletableFuture<T> submit(Fn<T> fn) {
        CompletableFuture<T> f = new CompletableFuture<>();
        exec.execute(() -> {
            try {
                f.complete(fn.apply(conn));
            } catch (Throwable t) {
                log.log(Level.WARNING, "[DB] Ошибка запроса", t);
                f.completeExceptionally(t);
            }
        });
        return f;
    }

    /** Транзакция: всё или ничего. */
    public <T> CompletableFuture<T> tx(Fn<T> fn) {
        return submit(c -> {
            boolean ac = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                T r = fn.apply(c);
                c.commit();
                return r;
            } catch (Throwable t) {
                try { c.rollback(); } catch (SQLException ignored) {}
                if (t instanceof SQLException se) throw se;
                if (t instanceof RuntimeException re) throw re;
                throw new SQLException(t);
            } finally {
                c.setAutoCommit(ac);
            }
        });
    }

    public void run(Run r) {
        submit(c -> { r.run(c); return null; });
    }

    /** Блокирующий вызов (вход игрока в асинхронном потоке, выключение сервера). */
    public <T> T sync(Fn<T> fn, long timeoutSec) {
        try {
            return submit(fn).get(timeoutSec, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static int update(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, args);
            return ps.executeUpdate();
        }
    }

    public static void bind(PreparedStatement ps, Object... args) throws SQLException {
        for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
    }

    public void close() {
        try {
            exec.submit(() -> {
                if (conn != null) conn.close();
                return null;
            }).get(15, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.log(Level.WARNING, "[DB] close", e);
        }
        exec.shutdown();
        try { exec.awaitTermination(15, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
    }

    public static void createSchema(Connection c) throws SQLException {
        String[] ddl = {
            "CREATE TABLE IF NOT EXISTS meta(k TEXT PRIMARY KEY, v TEXT)",
            "CREATE TABLE IF NOT EXISTS players(uuid TEXT PRIMARY KEY, name TEXT, name_lc TEXT, first_seen INTEGER DEFAULT 0, last_seen INTEGER DEFAULT 0," +
                " quest_xp INTEGER DEFAULT 0, quests_done INTEGER DEFAULT 0, daily_done INTEGER DEFAULT 0, votes INTEGER DEFAULT 0, rep INTEGER DEFAULT 0," +
                " events_joined INTEGER DEFAULT 0, dungeons_done INTEGER DEFAULT 0, boss_kills INTEGER DEFAULT 0, contracts_done INTEGER DEFAULT 0," +
                " meteors INTEGER DEFAULT 0, active_minutes INTEGER DEFAULT 0, newbie_helps INTEGER DEFAULT 0, title TEXT, profession TEXT, prof_changed INTEGER DEFAULT 0)",
            "CREATE INDEX IF NOT EXISTS idx_players_name ON players(name_lc)",
            "CREATE TABLE IF NOT EXISTS prof_xp(uuid TEXT, prof TEXT, xp INTEGER DEFAULT 0, day TEXT, day_xp INTEGER DEFAULT 0, PRIMARY KEY(uuid, prof))",
            "CREATE TABLE IF NOT EXISTS quest_progress(uuid TEXT, quest TEXT, period TEXT, progress INTEGER DEFAULT 0, claimed INTEGER DEFAULT 0, PRIMARY KEY(uuid, quest, period))",
            "CREATE TABLE IF NOT EXISTS community(quest TEXT, period TEXT, total INTEGER DEFAULT 0, PRIMARY KEY(quest, period))",
            "CREATE TABLE IF NOT EXISTS achievements(uuid TEXT, ach TEXT, at INTEGER, PRIMARY KEY(uuid, ach))",
            "CREATE TABLE IF NOT EXISTS ledger(id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT, name TEXT, amount INTEGER, kind TEXT, ref TEXT UNIQUE, status TEXT, created INTEGER, note TEXT)",
            "CREATE INDEX IF NOT EXISTS idx_ledger_uuid ON ledger(uuid)",
            "CREATE TABLE IF NOT EXISTS votes(id INTEGER PRIMARY KEY AUTOINCREMENT, nick_lc TEXT, nick TEXT, service TEXT, day TEXT, received INTEGER, source TEXT, address TEXT," +
                " claimed_by TEXT, claimed_at INTEGER, UNIQUE(nick_lc, service, day))",
            "CREATE TABLE IF NOT EXISTS vote_requests(id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT, nick TEXT, day TEXT, created INTEGER, status TEXT, decided_by TEXT, decided_at INTEGER, UNIQUE(uuid, day))",
            "CREATE TABLE IF NOT EXISTS rep_log(giver TEXT, target TEXT, day TEXT, at INTEGER, PRIMARY KEY(giver, target, day))",
            "CREATE TABLE IF NOT EXISTS daily_activity(uuid TEXT, day TEXT, minutes INTEGER DEFAULT 0, PRIMARY KEY(uuid, day))",
            "CREATE TABLE IF NOT EXISTS event_log(id INTEGER PRIMARY KEY AUTOINCREMENT, type TEXT, started INTEGER, ended INTEGER, result TEXT, participants INTEGER DEFAULT 0)",
            "CREATE TABLE IF NOT EXISTS event_part(event_id INTEGER, uuid TEXT, name TEXT, score INTEGER, reward INTEGER, PRIMARY KEY(event_id, uuid))",
            "CREATE TABLE IF NOT EXISTS settlements(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT UNIQUE COLLATE NOCASE, descr TEXT, owner TEXT, treasury INTEGER DEFAULT 0," +
                " created INTEGER, level INTEGER DEFAULT 1, xp INTEGER DEFAULT 0, quests_done INTEGER DEFAULT 0)",
            "CREATE TABLE IF NOT EXISTS settlement_members(uuid TEXT PRIMARY KEY, sid INTEGER, role TEXT, joined INTEGER, name TEXT)",
            "CREATE TABLE IF NOT EXISTS settlement_claims(world TEXT, cx INTEGER, cz INTEGER, sid INTEGER, claimed INTEGER, PRIMARY KEY(world, cx, cz))",
            "CREATE TABLE IF NOT EXISTS settlement_quests(sid INTEGER, quest TEXT, period TEXT, total INTEGER DEFAULT 0, done INTEGER DEFAULT 0, PRIMARY KEY(sid, quest, period))",
            "CREATE TABLE IF NOT EXISTS settlement_log(id INTEGER PRIMARY KEY AUTOINCREMENT, sid INTEGER, uuid TEXT, amount INTEGER, kind TEXT, at INTEGER)",
            "CREATE TABLE IF NOT EXISTS contracts(id INTEGER PRIMARY KEY AUTOINCREMENT, creator TEXT, creator_name TEXT, type TEXT, title TEXT, material TEXT, amount INTEGER," +
                " reward INTEGER, status TEXT, executor TEXT, executor_name TEXT, created INTEGER, accepted INTEGER DEFAULT 0, submitted INTEGER DEFAULT 0," +
                " finished INTEGER DEFAULT 0, expires INTEGER, collected INTEGER DEFAULT 0)",
            "CREATE TABLE IF NOT EXISTS dungeon_runs(id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT, started INTEGER, finished INTEGER DEFAULT 0, result TEXT, theme TEXT)",
            "CREATE INDEX IF NOT EXISTS idx_dungeon_uuid ON dungeon_runs(uuid)",
            "CREATE TABLE IF NOT EXISTS return_locs(uuid TEXT PRIMARY KEY, world TEXT, x REAL, y REAL, z REAL, yaw REAL, pitch REAL, reason TEXT)"
        };
        try (Statement st = c.createStatement()) {
            for (String s : ddl) st.execute(s);
        }
    }
}

package net.kryvanta.kcore.db;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Схема базы. Таблицы KryvantaCore 1.2.0 (punishments, reports, freezes) создаются с той же структурой,
 * если их нет, и получают недостающие колонки 2.0. Ничего не удаляется.
 */
final class Schema {
    private Schema() {}

    static final int VERSION = 2;

    static void apply(Connection c, Logger log) throws SQLException {
        try (Statement st = c.createStatement()) {
            // ---- таблицы 1.2.0 (структура как в старой базе)
            st.execute("CREATE TABLE IF NOT EXISTS punishments (id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER NOT NULL, uuid TEXT NOT NULL, "
                    + "name TEXT NOT NULL, type TEXT NOT NULL, reason TEXT, duration_ms INTEGER, actor TEXT NOT NULL, ip TEXT, active INTEGER NOT NULL DEFAULT 1)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_pun_uuid ON punishments(uuid)");
            st.execute("CREATE TABLE IF NOT EXISTS reports (id INTEGER PRIMARY KEY AUTOINCREMENT, created INTEGER NOT NULL, reporter_uuid TEXT NOT NULL, "
                    + "reporter_name TEXT NOT NULL, target_uuid TEXT NOT NULL, target_name TEXT NOT NULL, category TEXT NOT NULL, description TEXT, status TEXT NOT NULL)");
            st.execute("CREATE TABLE IF NOT EXISTS freezes (id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL, name TEXT NOT NULL, frozen_by TEXT NOT NULL, "
                    + "since INTEGER NOT NULL, ended INTEGER, ended_by TEXT, quit_count INTEGER NOT NULL DEFAULT 0)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_freeze_uuid ON freezes(uuid)");

            // ---- новые таблицы 2.0
            st.execute("CREATE TABLE IF NOT EXISTS staff_sessions (id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL, name TEXT NOT NULL, "
                    + "role TEXT NOT NULL, start_ms INTEGER NOT NULL, end_ms INTEGER, last_seen INTEGER NOT NULL, duration_ms INTEGER NOT NULL DEFAULT 0, "
                    + "end_reason TEXT, punishments INTEGER NOT NULL DEFAULT 0, actions INTEGER NOT NULL DEFAULT 0, reports INTEGER NOT NULL DEFAULT 0, "
                    + "closed INTEGER NOT NULL DEFAULT 0)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_ss_uuid ON staff_sessions(uuid)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_ss_start ON staff_sessions(start_ms)");
            st.execute("CREATE TABLE IF NOT EXISTS staff_actions (id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER NOT NULL, uuid TEXT, name TEXT NOT NULL, "
                    + "role TEXT, session_id INTEGER, kind TEXT NOT NULL, command TEXT, target TEXT, allowed INTEGER NOT NULL DEFAULT 1, details TEXT)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_sa_time ON staff_actions(time)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_sa_uuid ON staff_actions(uuid)");
            st.execute("CREATE TABLE IF NOT EXISTS staff_alerts (id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER NOT NULL, uuid TEXT, name TEXT NOT NULL, "
                    + "type TEXT NOT NULL, details TEXT)");
            st.execute("CREATE TABLE IF NOT EXISTS staff_blocks (uuid TEXT PRIMARY KEY, name TEXT NOT NULL, blocked_by TEXT NOT NULL, reason TEXT, since INTEGER NOT NULL)");
            st.execute("CREATE TABLE IF NOT EXISTS staff_ip (uuid TEXT NOT NULL, name TEXT NOT NULL, ip TEXT NOT NULL, added_by TEXT, since INTEGER NOT NULL, "
                    + "PRIMARY KEY (uuid, ip))");
            st.execute("CREATE TABLE IF NOT EXISTS stafftime_access (uuid TEXT PRIMARY KEY, name TEXT NOT NULL, granted_by TEXT NOT NULL, since INTEGER NOT NULL)");
            st.execute("CREATE TABLE IF NOT EXISTS daily_reports (day TEXT PRIMARY KEY, created INTEGER NOT NULL, text TEXT NOT NULL)");
            st.execute("CREATE TABLE IF NOT EXISTS staff_notes (id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER NOT NULL, target_uuid TEXT NOT NULL, "
                    + "target_name TEXT NOT NULL, author TEXT NOT NULL, text TEXT NOT NULL)");
            st.execute("CREATE TABLE IF NOT EXISTS login_history (id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL, name TEXT NOT NULL, ip TEXT, "
                    + "joined INTEGER NOT NULL, quit INTEGER)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_lh_uuid ON login_history(uuid)");
            st.execute("CREATE TABLE IF NOT EXISTS grim_flags (id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER NOT NULL, uuid TEXT, name TEXT NOT NULL, "
                    + "check_name TEXT NOT NULL, vl REAL, verbose TEXT)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_gf_uuid ON grim_flags(uuid)");
            st.execute("CREATE TABLE IF NOT EXISTS kcore_meta (key TEXT PRIMARY KEY, value TEXT)");
        }
        ensure(c, "punishments", "actor_uuid", "TEXT");
        ensure(c, "punishments", "source", "TEXT");
        ensure(c, "punishments", "revoked_by", "TEXT");
        ensure(c, "punishments", "revoked_at", "INTEGER");
        ensure(c, "reports", "handler_uuid", "TEXT");
        ensure(c, "reports", "handler_name", "TEXT");
        ensure(c, "reports", "handled_at", "INTEGER");
        ensure(c, "reports", "resolution", "TEXT");
        ensure(c, "freezes", "until_ms", "INTEGER");
        ensure(c, "freezes", "reason", "TEXT");
        Database.update(c, "INSERT OR REPLACE INTO kcore_meta(key, value) VALUES('schema', ?)", String.valueOf(VERSION));
        log.info("База kryvanta.db готова (схема " + VERSION + ").");
    }

    private static void ensure(Connection c, String table, String column, String type) throws SQLException {
        Set<String> cols = Database.columns(c, table);
        if (!cols.contains(column)) {
            try (Statement st = c.createStatement()) {
                st.execute("ALTER TABLE " + table + " ADD COLUMN " + column + " " + type);
            }
        }
    }
}

package net.kryvanta.kcore.db;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * SQLite: plugins/KryvantaCore/kryvanta.db — та же база, что у KryvantaCore 1.2.0.
 * Таблицы 1.2.0 (punishments, reports, freezes) используются дальше, новые колонки добавляются,
 * старые не удаляются. Все запросы идут в одном фоновом потоке по очереди.
 */
public final class Database {
    public interface SqlFn<T> { T apply(Connection c) throws SQLException; }
    public interface SqlRun { void run(Connection c) throws SQLException; }

    private final Logger log;
    private final File file;
    private final ExecutorService exec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "KryvantaCore-DB");
        t.setDaemon(true);
        return t;
    });
    private Connection conn;

    public Database(File file, Logger log) {
        this.file = file;
        this.log = log;
    }

    public void open() throws Exception {
        sync(c -> null); // поток прогрет
        exec.submit(() -> {
            try {
                Class.forName("org.sqlite.JDBC");
                conn = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
                try (Statement st = conn.createStatement()) {
                    st.execute("PRAGMA journal_mode=WAL");
                    st.execute("PRAGMA busy_timeout=5000");
                    st.execute("PRAGMA foreign_keys=OFF");
                }
                Schema.apply(conn, log);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            return null;
        }).get(30, TimeUnit.SECONDS);
    }

    public <T> CompletableFuture<T> async(SqlFn<T> fn) {
        CompletableFuture<T> f = new CompletableFuture<>();
        exec.submit(() -> {
            try {
                f.complete(fn.apply(conn));
            } catch (Throwable e) {
                log.log(Level.WARNING, "Ошибка базы: " + e.getMessage(), e);
                f.completeExceptionally(e);
            }
        });
        return f;
    }

    public void run(SqlRun r) {
        exec.submit(() -> {
            try {
                r.run(conn);
            } catch (Throwable e) {
                log.log(Level.WARNING, "Ошибка базы: " + e.getMessage(), e);
            }
        });
    }

    /** Выполнить и дождаться (только при выключении и в тестах). */
    public <T> T sync(SqlFn<T> fn) {
        try {
            return exec.submit(() -> fn.apply(conn)).get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.log(Level.WARNING, "Ошибка базы: " + e.getMessage(), e);
            return null;
        }
    }

    public void close() {
        exec.submit(() -> {
            try {
                if (conn != null) conn.close();
            } catch (SQLException ignored) {
            }
        });
        exec.shutdown();
        try {
            exec.awaitTermination(15, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        }
    }

    // ------------------------------------------------------------------ помощники

    public static long insert(Connection c, String sql, Object... p) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bind(ps, p);
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                return rs.next() ? rs.getLong(1) : -1;
            }
        }
    }

    public static int update(Connection c, String sql, Object... p) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, p);
            return ps.executeUpdate();
        }
    }

    public static List<Row> query(Connection c, String sql, Object... p) throws SQLException {
        List<Row> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, p);
            try (ResultSet rs = ps.executeQuery()) {
                ResultSetMetaData md = rs.getMetaData();
                int n = md.getColumnCount();
                while (rs.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    for (int i = 1; i <= n; i++) m.put(md.getColumnLabel(i).toLowerCase(), rs.getObject(i));
                    out.add(new Row(m));
                }
            }
        }
        return out;
    }

    public static Row one(Connection c, String sql, Object... p) throws SQLException {
        List<Row> r = query(c, sql, p);
        return r.isEmpty() ? null : r.get(0);
    }

    private static void bind(PreparedStatement ps, Object[] p) throws SQLException {
        for (int i = 0; i < p.length; i++) ps.setObject(i + 1, p[i]);
    }

    public static Set<String> columns(Connection c, String table) throws SQLException {
        Set<String> cols = new HashSet<>();
        for (Row r : query(c, "PRAGMA table_info(" + table + ")")) cols.add(r.str("name").toLowerCase());
        return cols;
    }

    /** Строка результата. */
    public record Row(Map<String, Object> m) {
        public String str(String k) {
            Object o = m.get(k);
            return o == null ? null : o.toString();
        }

        public String str(String k, String def) {
            String s = str(k);
            return s == null ? def : s;
        }

        public long lng(String k) {
            Object o = m.get(k);
            if (o instanceof Number n) return n.longValue();
            try {
                return o == null ? 0 : Long.parseLong(o.toString());
            } catch (NumberFormatException e) {
                return 0;
            }
        }

        public boolean isNull(String k) {
            return m.get(k) == null;
        }

        public int integer(String k) {
            return (int) lng(k);
        }

        public double dbl(String k) {
            Object o = m.get(k);
            if (o instanceof Number n) return n.doubleValue();
            try {
                return o == null ? 0 : Double.parseDouble(o.toString());
            } catch (NumberFormatException e) {
                return 0;
            }
        }
    }
}

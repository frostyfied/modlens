package com.modlens.desktop.storage;

import com.modlens.core.benchmark.BenchmarkResult;
import com.modlens.core.benchmark.BenchmarkScenario;
import com.modlens.core.model.DiagnosticFinding;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * SQLite-backed local persistence manager.
 * Stores historical gameplay sessions, diagnostic findings, and benchmark runs.
 */
public class DatabaseManager implements AutoCloseable {

    private final Path dbPath;
    private Connection connection;

    public DatabaseManager() {
        this(getDefaultDbPath());
    }

    public DatabaseManager(Path dbPath) {
        this.dbPath = dbPath;
        initialize();
    }

    public static Path getDefaultDbPath() {
        String userHome = System.getProperty("user.home", ".");
        Path dir = Paths.get(userHome, ".modlens");
        try {
            Files.createDirectories(dir);
        } catch (IOException ignored) {}
        return dir.resolve("modlens.db");
    }

    private synchronized void initialize() {
        try {
            if (dbPath.getParent() != null) {
                Files.createDirectories(dbPath.getParent());
            }
            String url = "jdbc:sqlite:" + dbPath.toAbsolutePath();
            connection = DriverManager.getConnection(url);

            try (Statement stmt = connection.createStatement()) {
                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS sessions (
                        session_id TEXT PRIMARY KEY,
                        started_at_ms INTEGER,
                        ended_at_ms INTEGER,
                        minecraft_version TEXT,
                        loader TEXT,
                        loader_version TEXT,
                        mod_count INTEGER,
                        avg_fps REAL,
                        avg_mspt REAL,
                        peak_heap_mb REAL,
                        total_boot_ms INTEGER
                    );
                """);

                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS diagnostic_findings (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        session_id TEXT,
                        category TEXT,
                        severity TEXT,
                        confidence TEXT,
                        title TEXT,
                        suspected_mod_id TEXT,
                        explanation TEXT,
                        action TEXT,
                        created_at_ms INTEGER
                    );
                """);

                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS benchmark_runs (
                        benchmark_id TEXT PRIMARY KEY,
                        session_id TEXT,
                        test_name TEXT,
                        scenario TEXT,
                        started_at_ms INTEGER,
                        duration_ms INTEGER,
                        avg_fps REAL,
                        p1_low_fps REAL,
                        avg_mspt REAL,
                        p95_mspt REAL,
                        world_seed TEXT,
                        dimension TEXT,
                        start_coordinates TEXT
                    );
                """);

                boolean hasPayload = false;
                try (ResultSet columns = stmt.executeQuery("PRAGMA table_info(benchmark_runs)")) {
                    while (columns.next()) {
                        hasPayload |= "result_json".equals(columns.getString("name"));
                    }
                }
                if (!hasPayload) stmt.execute("ALTER TABLE benchmark_runs ADD COLUMN result_json TEXT");

                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS mod_state_history (
                        instance_dir TEXT,
                        base_name TEXT,
                        file_name TEXT,
                        is_enabled INTEGER,
                        last_disabled_at_ms INTEGER,
                        last_enabled_at_ms INTEGER,
                        PRIMARY KEY (instance_dir, base_name)
                    );
                """);

                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS app_settings (
                        setting_key TEXT PRIMARY KEY,
                        setting_value TEXT
                    );
                """);
            }
        } catch (Exception e) {
            throw new RuntimeException("Failed to initialize SQLite storage at " + dbPath, e);
        }
    }

    public synchronized void saveOrUpdateSession(
            String sessionId,
            long startedAtMs,
            long endedAtMs,
            String mcVersion,
            String loader,
            String loaderVersion,
            int modCount,
            double avgFps,
            double avgMspt,
            double peakHeapMb,
            long totalBootMs
    ) {
        String sql = """
            INSERT INTO sessions(session_id, started_at_ms, ended_at_ms, minecraft_version, loader, loader_version, mod_count, avg_fps, avg_mspt, peak_heap_mb, total_boot_ms)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(session_id) DO UPDATE SET
                ended_at_ms = excluded.ended_at_ms,
                avg_fps = excluded.avg_fps,
                avg_mspt = excluded.avg_mspt,
                peak_heap_mb = excluded.peak_heap_mb,
                total_boot_ms = CASE WHEN excluded.total_boot_ms > 0 THEN excluded.total_boot_ms ELSE sessions.total_boot_ms END;
        """;
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, sessionId);
            ps.setLong(2, startedAtMs);
            ps.setLong(3, endedAtMs);
            ps.setString(4, mcVersion);
            ps.setString(5, loader);
            ps.setString(6, loaderVersion);
            ps.setInt(7, modCount);
            ps.setDouble(8, avgFps);
            ps.setDouble(9, avgMspt);
            ps.setDouble(10, peakHeapMb);
            ps.setLong(11, totalBootMs);
            ps.executeUpdate();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    public synchronized void saveOrUpdateSession(
            String sessionId,
            long startedAtMs,
            String mcVersion,
            String loader,
            int modCount,
            double avgFps,
            double avgMspt,
            long totalBootMs
    ) {
        saveOrUpdateSession(sessionId, startedAtMs, System.currentTimeMillis(), mcVersion, loader, "", modCount, avgFps, avgMspt, 0.0, totalBootMs);
    }

    public synchronized void saveFinding(String sessionId, DiagnosticFinding finding) {
        String sql = """
            INSERT INTO diagnostic_findings(session_id, category, severity, confidence, title, suspected_mod_id, explanation, action, created_at_ms)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?);
        """;
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, sessionId);
            ps.setString(2, finding.category().name());
            ps.setString(3, finding.severity().name());
            ps.setString(4, finding.confidence().name());
            ps.setString(5, finding.title());
            ps.setString(6, finding.suspectedModId());
            ps.setString(7, finding.explanation());
            ps.setString(8, finding.recommendation().action());
            ps.setLong(9, System.currentTimeMillis());
            ps.executeUpdate();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    public synchronized void saveBenchmarkRun(String sessionId, BenchmarkResult result) {
        String sql = """
            INSERT INTO benchmark_runs(benchmark_id, session_id, test_name, scenario, started_at_ms, duration_ms, avg_fps, p1_low_fps, avg_mspt, p95_mspt, world_seed, dimension, start_coordinates, result_json)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(benchmark_id) DO NOTHING;
        """;
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, result.benchmarkId());
            ps.setString(2, sessionId);
            ps.setString(3, result.testName());
            ps.setString(4, result.scenario().name());
            ps.setLong(5, result.startedEpochMs());
            ps.setLong(6, result.durationMs());
            ps.setDouble(7, result.avgFps());
            ps.setDouble(8, result.p1LowFps());
            ps.setDouble(9, result.avgMspt());
            ps.setDouble(10, result.p95Mspt());
            ps.setString(11, result.worldSeed());
            ps.setString(12, result.dimension());
            ps.setString(13, result.startCoordinates());
            ps.setString(14, com.modlens.core.protocol.JsonCodec.toJson(result));
            ps.executeUpdate();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    public synchronized List<StoredSession> getRecentSessions(int limit) {
        List<StoredSession> list = new ArrayList<>();
        String sql = "SELECT * FROM sessions ORDER BY started_at_ms DESC LIMIT ?;";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new StoredSession(
                            rs.getString("session_id"),
                            rs.getLong("started_at_ms"),
                            rs.getLong("ended_at_ms"),
                            rs.getString("minecraft_version"),
                            rs.getString("loader"),
                            rs.getString("loader_version"),
                            rs.getInt("mod_count"),
                            rs.getDouble("avg_fps"),
                            rs.getDouble("avg_mspt"),
                            rs.getDouble("peak_heap_mb"),
                            rs.getLong("total_boot_ms")
                    ));
                }
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return list;
    }

    public synchronized List<BenchmarkResult> getHistoricalBenchmarks() {
        List<BenchmarkResult> list = new ArrayList<>();
        String sql = "SELECT * FROM benchmark_runs ORDER BY started_at_ms DESC LIMIT 50;";
        try (Statement stmt = connection.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                String payload = rs.getString("result_json");
                if (payload != null) {
                    list.add(com.modlens.core.protocol.JsonCodec.fromJson(payload, BenchmarkResult.class));
                    continue;
                }
                BenchmarkScenario scenario;
                try {
                    scenario = BenchmarkScenario.valueOf(rs.getString("scenario"));
                } catch (Exception ignored) {
                    scenario = BenchmarkScenario.IDLE_STATIONARY;
                }

                list.add(new BenchmarkResult(
                        rs.getString("benchmark_id"),
                        rs.getString("test_name"),
                        scenario,
                        rs.getLong("started_at_ms"),
                        rs.getLong("duration_ms"),
                        0, 0,
                        rs.getDouble("avg_fps"),
                        0, 0, 0,
                        rs.getDouble("p1_low_fps"),
                        0,
                        rs.getDouble("avg_mspt"),
                        0,
                        rs.getDouble("p95_mspt"),
                        0, 0,
                        0, 0,
                        0, 0,
                        rs.getString("world_seed"),
                        rs.getString("dimension"),
                        rs.getString("start_coordinates"),
                        0,
                        Collections.emptyList()
                ));
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return list;
    }

    public synchronized void recordModState(String instanceDir, String baseName, String fileName, boolean isEnabled, long timestampMs) {
        String sql = """
            INSERT INTO mod_state_history (instance_dir, base_name, file_name, is_enabled, last_disabled_at_ms, last_enabled_at_ms)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT(instance_dir, base_name) DO UPDATE SET
                file_name = excluded.file_name,
                is_enabled = excluded.is_enabled,
                last_disabled_at_ms = CASE WHEN excluded.is_enabled = 0 THEN excluded.last_disabled_at_ms ELSE mod_state_history.last_disabled_at_ms END,
                last_enabled_at_ms = CASE WHEN excluded.is_enabled = 1 THEN excluded.last_enabled_at_ms ELSE mod_state_history.last_enabled_at_ms END;
        """;
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, instanceDir);
            ps.setString(2, baseName);
            ps.setString(3, fileName);
            ps.setInt(4, isEnabled ? 1 : 0);
            ps.setLong(5, isEnabled ? 0L : timestampMs);
            ps.setLong(6, isEnabled ? timestampMs : 0L);
            ps.executeUpdate();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    public synchronized Map<String, ModStateRecord> getModStateHistory(String instanceDir) {
        Map<String, ModStateRecord> map = new HashMap<>();
        String sql = "SELECT * FROM mod_state_history WHERE instance_dir = ?;";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, instanceDir);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String baseName = rs.getString("base_name");
                    map.put(baseName, new ModStateRecord(
                            rs.getString("instance_dir"),
                            baseName,
                            rs.getString("file_name"),
                            rs.getInt("is_enabled") == 1,
                            rs.getLong("last_disabled_at_ms"),
                            rs.getLong("last_enabled_at_ms")
                    ));
                }
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return map;
    }

    public synchronized void saveAppSetting(String key, String value) {
        String sql = """
            INSERT INTO app_settings (setting_key, setting_value)
            VALUES (?, ?)
            ON CONFLICT(setting_key) DO UPDATE SET setting_value = excluded.setting_value;
        """;
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, key);
            ps.setString(2, value);
            ps.executeUpdate();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    public synchronized String getAppSetting(String key, String defaultValue) {
        String sql = "SELECT setting_value FROM app_settings WHERE setting_key = ?;";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getString("setting_value");
                }
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return defaultValue;
    }

    public Path getDbPath() {
        return dbPath;
    }

    @Override
    public synchronized void close() {
        try {
            if (connection != null && !connection.isClosed()) {
                connection.close();
            }
        } catch (SQLException ignored) {}
    }
}

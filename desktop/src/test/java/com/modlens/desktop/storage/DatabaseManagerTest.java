package com.modlens.desktop.storage;

import com.modlens.core.benchmark.BenchmarkResult;
import com.modlens.core.benchmark.BenchmarkScenario;
import com.modlens.core.model.DiagnosticCategory;
import com.modlens.core.model.DiagnosticFinding;
import com.modlens.core.model.DiagnosticRecommendation;
import com.modlens.core.model.Severity;
import com.modlens.core.model.Confidence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseManagerTest {

    private Path tempDbPath;
    private DatabaseManager dbManager;

    @BeforeEach
    void setUp() throws IOException {
        tempDbPath = Files.createTempFile("modlens-test-", ".db");
        dbManager = new DatabaseManager(tempDbPath);
    }

    @AfterEach
    void tearDown() throws IOException {
        if (dbManager != null) {
            dbManager.close();
        }
        Files.deleteIfExists(tempDbPath);
    }

    @Test
    void testSaveAndRetrieveSession() {
        dbManager.saveOrUpdateSession(
                "session-1",
                1000L,
                40000L,
                "1.21.1",
                "NeoForge",
                "21.1.266",
                120,
                75.5,
                22.1,
                2048.0,
                32000L
        );

        List<StoredSession> sessions = dbManager.getRecentSessions(10);
        assertEquals(1, sessions.size());
        StoredSession session = sessions.get(0);
        assertEquals("session-1", session.sessionId());
        assertEquals("1.21.1", session.minecraftVersion());
        assertEquals(120, session.modCount());
        assertEquals(75.5, session.avgFps(), 0.1);
        assertEquals(22.1, session.avgMspt(), 0.1);
        assertEquals(32000L, session.totalBootDurationMs());
    }

    @Test
    void testSaveBenchmarkRun() {
        BenchmarkResult result = new BenchmarkResult(
                "bench-101",
                "Flight Test 1",
                BenchmarkScenario.FLIGHT_WAYPOINT,
                1000L, 30000L,
                600, 2200,
                75.0, 45.0, 90.0, 60.0, 50.0, 40.0,
                24.5, 23.0, 32.0, 40.0, 45.0,
                2000L * 1024 * 1024, 1500L * 1024 * 1024,
                0, 400,
                "12345", "minecraft:overworld", "0, 100, 0",
                50, Collections.emptyList(),
                new com.modlens.core.benchmark.RunEvidence(2, com.modlens.core.benchmark.BenchmarkConfig.createDefault(BenchmarkScenario.FLIGHT_WAYPOINT),
                        List.of(15.0), List.of(24.0), java.util.Map.of("side", "CLIENT"),
                        15, 15, 15, 0, 20, List.of(42.0), List.of(25.0))
        );

        dbManager.saveBenchmarkRun("session-1", result);

        List<BenchmarkResult> benchmarks = dbManager.getHistoricalBenchmarks();
        assertEquals(1, benchmarks.size());
        BenchmarkResult loaded = benchmarks.get(0);
        assertEquals(result, loaded);
        assertEquals("Flight Test 1", loaded.testName());
        assertEquals(BenchmarkScenario.FLIGHT_WAYPOINT, loaded.scenario());
        assertEquals(75.0, loaded.avgFps(), 0.1);
        assertEquals(24.5, loaded.avgMspt(), 0.1);
    }

    @Test
    void testSaveFinding() {
        DiagnosticFinding finding = new DiagnosticFinding(
                "finding-spike",
                DiagnosticCategory.SERVER_TICK,
                "Tick Lag Spike",
                "Excessive ticking",
                Severity.HIGH,
                Confidence.HIGH,
                "create",
                List.of(),
                new DiagnosticRecommendation("Optimize machinery", "Create mod machines", "Check MSPT", "None"),
                System.currentTimeMillis()
        );

        assertDoesNotThrow(() -> dbManager.saveFinding("session-1", finding));
    }

    @Test
    void testModStateHistoryTracking() {
        String instanceDir = "C:/test/instance";
        String baseName = "sodium-mc1.21-0.5.11";
        long disableTime = 1700000000000L;

        // 1. Initial disable
        dbManager.recordModState(instanceDir, baseName, baseName + ".jar.disabled", false, disableTime);

        var history = dbManager.getModStateHistory(instanceDir);
        assertTrue(history.containsKey(baseName));
        ModStateRecord record = history.get(baseName);
        assertFalse(record.isEnabled());
        assertEquals(disableTime, record.lastDisabledAtMs());
        assertEquals(0L, record.lastEnabledAtMs());

        // 2. Re-enable later
        long enableTime = 1700000500000L;
        dbManager.recordModState(instanceDir, baseName, baseName + ".jar", true, enableTime);

        var historyAfterEnable = dbManager.getModStateHistory(instanceDir);
        ModStateRecord updated = historyAfterEnable.get(baseName);
        assertTrue(updated.isEnabled());
        // lastDisabledAtMs should be preserved
        assertEquals(disableTime, updated.lastDisabledAtMs());
        assertEquals(enableTime, updated.lastEnabledAtMs());
    }

    @Test
    void testAppSettingsStorage() {
        assertEquals("default_path", dbManager.getAppSetting("selected_instance", "default_path"));

        dbManager.saveAppSetting("selected_instance", "C:/Prism/instances/test");
        assertEquals("C:/Prism/instances/test", dbManager.getAppSetting("selected_instance", "default_path"));

        // Overwrite
        dbManager.saveAppSetting("selected_instance", "C:/Curseforge/instances/better");
        assertEquals("C:/Curseforge/instances/better", dbManager.getAppSetting("selected_instance", "default_path"));
    }
}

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
                50, Collections.emptyList()
        );

        dbManager.saveBenchmarkRun("session-1", result);

        List<BenchmarkResult> benchmarks = dbManager.getHistoricalBenchmarks();
        assertEquals(1, benchmarks.size());
        BenchmarkResult loaded = benchmarks.get(0);
        assertEquals("bench-101", loaded.benchmarkId());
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
}

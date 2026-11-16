package com.modlens.core.profiler.parser;

import com.modlens.core.profiler.attribution.ModAttributor;
import com.modlens.core.profiler.model.ProfilingReport;
import jdk.jfr.Recording;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class JfrParserTest {

    @Test
    @DisplayName("Should parse live JFR recording into ProfilingReport")
    void shouldParseJfrRecording(@TempDir Path tempDir) throws IOException, InterruptedException {
        Path jfrFile = tempDir.resolve("test-recording.jfr");

        // 1. Generate a mini real JFR recording
        try (Recording recording = new Recording()) {
            recording.enable("jdk.ExecutionSample").withPeriod(Duration.ofMillis(10));
            recording.enable("jdk.GarbageCollection");
            recording.start();

            // Run some CPU work to trigger execution samples
            long sum = 0;
            for (int i = 0; i < 200_000; i++) {
                sum += Math.sin(i);
            }
            Thread.sleep(150);

            recording.stop();
            recording.dump(jfrFile);
        }

        assertTrue(jfrFile.toFile().length() > 0, "JFR file should not be empty");

        // 2. Parse using JfrParser
        ModAttributor attributor = new ModAttributor();
        JfrParser parser = new JfrParser(attributor);

        ProfilingReport report = parser.parse(jfrFile, "rec-test-1", "Test Recording");

        assertNotNull(report);
        assertEquals("rec-test-1", report.recordingId());
        assertEquals("Test Recording", report.recordingName());
        assertTrue(report.durationMs() >= 0, "Recording duration should be non-negative");
        assertNotNull(report.topHotspots());
        assertNotNull(report.gcPauses());
        assertNotNull(report.samplesByMod());
    }
}

package com.modlens.neoforge.profiler;

import com.modlens.core.model.EnvironmentInfo;
import com.modlens.core.profiler.attribution.ModAttributor;
import com.modlens.core.profiler.model.ProfilingReport;
import com.modlens.core.profiler.parser.JfrParser;
import com.modlens.core.protocol.JsonCodec;
import com.modlens.core.protocol.MessageType;
import com.modlens.core.protocol.ProtocolMessage;
import com.modlens.core.protocol.RecordingStatusPayload;
import com.modlens.neoforge.ipc.ModlensLocalServer;
import jdk.jfr.Configuration;
import jdk.jfr.Recording;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.ParseException;
import java.time.Duration;
import java.util.Objects;

/**
 * In-engine Java Flight Recorder (JFR) controller.
 * Starts, stops, dumps recordings, and triggers report generation.
 */
public class JfrController {

    private static final Logger LOGGER = LoggerFactory.getLogger(JfrController.class);

    private final Path profilesDir;
    private final ModlensLocalServer localServer;
    private final JfrParser parser;
    private final ModAttributor attributor;
    private boolean indexed;

    private java.util.function.Consumer<ModAttributor> indexer = ignored -> {};

    public void setIndexer(java.util.function.Consumer<ModAttributor> indexer) {
        this.indexer = indexer;
    }

    private Recording activeRecording = null;
    private String currentRecordingId = null;
    private String currentRecordingName = null;
    private long recordingStartEpoch = 0;
    private Path currentOutputPath = null;

    public JfrController(Path gameDir, ModlensLocalServer localServer, EnvironmentInfo environmentInfo) {
        this.profilesDir = gameDir.resolve("modlens-profiles");
        this.localServer = Objects.requireNonNull(localServer, "localServer cannot be null");

        attributor = new ModAttributor(environmentInfo.installedMods());
        this.parser = new JfrParser(attributor);

        try {
            if (!Files.exists(profilesDir)) {
                Files.createDirectories(profilesDir);
            }
        } catch (IOException e) {
            LOGGER.error("[Modlens-Profiler] Failed to create profiles directory {}", profilesDir, e);
        }
    }

    public synchronized RecordingStatusPayload startRecording(String recordingId, String recordingName, int samplePeriodMs) {
        if (activeRecording != null) {
            LOGGER.warn("[Modlens-Profiler] Recording session '{}' is already in progress", currentRecordingId);
            return getStatus();
        }

        this.currentRecordingId = recordingId != null && !recordingId.isBlank() ? recordingId : "rec-" + System.currentTimeMillis();
        this.currentRecordingName = recordingName != null && !recordingName.isBlank() ? recordingName : "Profiling Session";
        this.recordingStartEpoch = System.currentTimeMillis();
        this.currentOutputPath = profilesDir.resolve("recording-" + currentRecordingId + ".jfr");

        try {
            Recording recording;
            try {
                Configuration profileConfig = Configuration.getConfiguration("profile");
                recording = new Recording(profileConfig);
            } catch (IOException | ParseException ignored) {
                recording = new Recording();
            }

            recording.setName(currentRecordingName);
            recording.enable("jdk.ExecutionSample").withPeriod(Duration.ofMillis(samplePeriodMs > 0 ? samplePeriodMs : 20));
            recording.enable("jdk.GCPhasePause");
            recording.setToDisk(true);

            recording.start();
            this.activeRecording = recording;

            LOGGER.info("[Modlens-Profiler] Started JFR recording '{}' (Sampling: {}ms)", currentRecordingName, samplePeriodMs);

            RecordingStatusPayload status = getStatus();
            broadcastStatus(status);
            return status;
        } catch (Exception e) {
            LOGGER.error("[Modlens-Profiler] Failed to start JFR recording", e);
            this.activeRecording = null;
            return RecordingStatusPayload.idle();
        }
    }

    public synchronized ProfilingReport stopRecording() {
        if (activeRecording == null) {
            LOGGER.warn("[Modlens-Profiler] No active recording to stop");
            return null;
        }

        try {
            activeRecording.stop();
            activeRecording.dump(currentOutputPath);
            activeRecording.close();

            LOGGER.info("[Modlens-Profiler] JFR recording dumped to {}", currentOutputPath);

            // Parse recording using core parser
            if (!indexed) { indexer.accept(attributor); indexed = true; }
            ProfilingReport report = parser.parse(currentOutputPath, currentRecordingId, currentRecordingName);

            LOGGER.info("[Modlens-Profiler] Report generated: {} CPU samples, {} hotspots, {} GC pauses",
                    report.totalExecutionSamples(), report.topHotspots().size(), report.gcPauses().size());

            // Broadcast report to connected desktop clients
            ProtocolMessage reportMessage = ProtocolMessage.create(
                    MessageType.PROFILING_REPORT,
                    localServer.getSessionId(),
                    JsonCodec.toJson(report)
            );
            localServer.broadcastTelemetry(reportMessage);

            return report;
        } catch (Exception e) {
            LOGGER.error("[Modlens-Profiler] Failed to stop and parse JFR recording", e);
            return null;
        } finally {
            this.activeRecording = null;
            this.currentRecordingId = null;
            this.currentRecordingName = null;
            broadcastStatus(RecordingStatusPayload.idle());
        }
    }

    public synchronized RecordingStatusPayload getStatus() {
        if (activeRecording == null) {
            return RecordingStatusPayload.idle();
        }
        long elapsed = System.currentTimeMillis() - recordingStartEpoch;
        return new RecordingStatusPayload(currentRecordingId, true, elapsed);
    }

    private void broadcastStatus(RecordingStatusPayload status) {
        ProtocolMessage msg = ProtocolMessage.create(
                MessageType.RECORDING_STATUS,
                localServer.getSessionId(),
                JsonCodec.toJson(status)
        );
        localServer.broadcastTelemetry(msg);
    }

    public boolean isRecording() {
        return activeRecording != null;
    }

    public void shutdown() {
        if (activeRecording != null) {
            try {
                activeRecording.stop();
                activeRecording.close();
            } catch (Exception ignored) {}
            activeRecording = null;
        }
    }
}

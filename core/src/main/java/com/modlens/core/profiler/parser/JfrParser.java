package com.modlens.core.profiler.parser;

import com.modlens.core.profiler.attribution.ModAttributor;
import com.modlens.core.profiler.model.*;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedFrame;
import jdk.jfr.consumer.RecordedMethod;
import jdk.jfr.consumer.RecordedStackTrace;
import jdk.jfr.consumer.RecordingFile;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Standard Java 21 JFR parser extracting CPU execution hotspots,
 * GC pauses, and mod attribution without external dependencies.
 */
public class JfrParser {

    private final ModAttributor attributor;

    public JfrParser(ModAttributor attributor) {
        this.attributor = Objects.requireNonNull(attributor, "attributor cannot be null");
    }

    public ProfilingReport parse(Path jfrPath, String recordingId, String recordingName) throws IOException {
        Objects.requireNonNull(jfrPath, "jfrPath cannot be null");

        Map<MethodRef, Long> methodCounts = new HashMap<>();
        Map<String, Long> modCounts = new HashMap<>();
        List<GcPauseEvent> gcPauses = new ArrayList<>();

        record StackKey(long second, String thread, String leaf, String caller) {}
        Map<StackKey, Long> buckets = new LinkedHashMap<>();
        long totalSamples = 0;
        Instant minTime = null;
        Instant maxTime = null;

        try (RecordingFile recordingFile = new RecordingFile(jfrPath)) {
            while (recordingFile.hasMoreEvents()) {
                RecordedEvent event = recordingFile.readEvent();
                Instant eventTime = event.getStartTime();

                if (minTime == null || eventTime.isBefore(minTime)) minTime = eventTime;
                if (maxTime == null || eventTime.isAfter(maxTime)) maxTime = eventTime;

                String eventName = event.getEventType().getName();

                if ("jdk.ExecutionSample".equals(eventName)) {
                    RecordedStackTrace stackTrace = event.getStackTrace();
                    if (stackTrace != null && !stackTrace.getFrames().isEmpty()) {
                        // Top frame represents the actively executing method at sample time
                        RecordedFrame topFrame = stackTrace.getFrames().get(0);
                        RecordedMethod recordedMethod = topFrame.getMethod();
                        if (recordedMethod != null) {
                            String className = recordedMethod.getType().getName();
                            String methodName = recordedMethod.getName();
                            String descriptor = recordedMethod.getDescriptor();
                            int line = topFrame.getLineNumber();

                            MethodRef methodRef = new MethodRef(className, methodName, descriptor, line);
                            methodCounts.merge(methodRef, 1L, Long::sum);

                            String modId = attributor.attributeClass(className);
                            modCounts.merge(modId, 1L, Long::sum);

                            String caller = "unknown";
                            for (var frame : stackTrace.getFrames()) {
                                var method = frame.getMethod();
                                if (method == null) continue;
                                String owner = attributor.attributeClass(method.getType().getName());
                                if (attributor.isThirdPartyMod(owner)) { caller = owner; break; }
                            }
                            var thread = event.getThread("sampledThread");
                            String name = thread == null ? "unknown" : thread.getJavaName();
                            buckets.merge(new StackKey(eventTime.getEpochSecond(), name, modId, caller), 1L, Long::sum);
                            totalSamples++;
                        }
                    }
                } else if ("jdk.GCPhasePause".equals(eventName)) {
                    Duration duration = event.getDuration();
                    double durationMs = duration != null ? duration.toNanos() / 1_000_000.0 : 0.0;
                    String name = event.hasField("name") ? event.getString("name") : "GC";
                    String cause = event.hasField("cause") ? event.getString("cause") : "Unknown";

                    gcPauses.add(new GcPauseEvent(
                            eventTime.toEpochMilli(),
                            durationMs,
                            name != null ? name : "GC",
                            cause != null ? cause : "Unknown"
                    ));
                }
            }
        }

        long startEpoch = minTime != null ? minTime.toEpochMilli() : System.currentTimeMillis();
        long stopEpoch = maxTime != null ? maxTime.toEpochMilli() : System.currentTimeMillis();
        long durationMs = Math.max(0, stopEpoch - startEpoch);

        // Compute top hotspots
        List<ExecutionHotspot> hotspots = new ArrayList<>();
        final long finalTotalSamples = totalSamples;

        methodCounts.entrySet().stream()
                .sorted(Map.Entry.<MethodRef, Long>comparingByValue().reversed())
                .limit(50)
                .forEach(entry -> {
                    MethodRef method = entry.getKey();
                    long count = entry.getValue();
                    double percent = finalTotalSamples > 0 ? (count * 100.0) / finalTotalSamples : 0.0;
                    String modId = attributor.attributeClass(method.className());
                    boolean isMod = attributor.isThirdPartyMod(modId);

                    hotspots.add(new ExecutionHotspot(method, count, percent, modId, isMod));
                });

        double totalGcPauseMs = gcPauses.stream().mapToDouble(GcPauseEvent::durationMs).sum();

        return new ProfilingReport(
                recordingId,
                recordingName != null ? recordingName : "Profiling Session",
                startEpoch,
                stopEpoch,
                durationMs,
                totalSamples,
                hotspots,
                gcPauses,
                totalGcPauseMs,
                modCounts,
                buckets.entrySet().stream().map(entry -> new ProfilingReport.StackBucket(entry.getKey().second(),
                        entry.getKey().thread(), entry.getKey().leaf(), entry.getKey().caller(), entry.getValue())).toList()
        );
    }
}

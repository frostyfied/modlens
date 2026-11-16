package com.modlens.core.protocol;

/**
 * Payload to command starting or stopping a JFR profiling session.
 *
 * @param recordingId    unique recording ID
 * @param recordingName  descriptive title
 * @param samplePeriodMs CPU sampling interval in milliseconds (e.g. 10ms or 20ms)
 */
public record RecordingControlPayload(
        String recordingId,
        String recordingName,
        int samplePeriodMs
) {
    public RecordingControlPayload {
        if (recordingId == null || recordingId.isBlank()) {
            recordingId = "rec-" + System.currentTimeMillis();
        }
        if (recordingName == null || recordingName.isBlank()) {
            recordingName = "Profiling Session";
        }
        if (samplePeriodMs <= 0) {
            samplePeriodMs = 20; // Default 20ms JFR sample interval (~50 Hz)
        }
    }
}

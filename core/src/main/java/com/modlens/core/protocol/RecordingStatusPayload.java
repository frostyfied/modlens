package com.modlens.core.protocol;

/**
 * Status payload indicating live JFR recording progress.
 *
 * @param recordingId   current active recording ID (or null/blank if idle)
 * @param isRecording   true if JFR is actively recording
 * @param elapsedMs     milliseconds elapsed since recording began
 */
public record RecordingStatusPayload(
        String recordingId,
        boolean isRecording,
        long elapsedMs
) {
    public static RecordingStatusPayload idle() {
        return new RecordingStatusPayload("", false, 0);
    }
}

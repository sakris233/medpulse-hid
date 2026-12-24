package com.bletyper.app.ai;

/**
 * Parsed ASR transcription result.
 * Pure Java with zero Android dependencies.
 */
public final class AsrResult {
    public final String text;
    /** Duration in milliseconds, or -1 if the provider did not report duration. */
    public final long durationMs;
    public final String rawResponse;

    public AsrResult(String text, long durationMs, String rawResponse) {
        this.text = text != null ? text : "";
        this.durationMs = durationMs;
        this.rawResponse = rawResponse != null ? rawResponse : "";
    }
}

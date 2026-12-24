package com.bletyper.app.ai;

/**
 * Parsed OCR extraction result.
 * Pure Java with zero Android dependencies.
 */
public final class OcrResult {
    public final String text;
    public final int pageCount;
    public final String rawResponse;

    public OcrResult(String text, int pageCount, String rawResponse) {
        this.text = text != null ? text : "";
        this.pageCount = Math.max(0, pageCount);
        this.rawResponse = rawResponse != null ? rawResponse : "";
    }
}

package com.bletyper.app.ai;

/**
 * Result model for one-click AI provider connectivity test.
 * Pure Java with zero Android dependencies.
 */
public final class ConnectionTestResult {
    public final boolean success;
    public final long latencyMs;
    public final int httpCode;
    public final String message;
    public final String endpoint;

    public ConnectionTestResult(boolean success, long latencyMs, int httpCode, String message, String endpoint) {
        this.success = success;
        this.latencyMs = Math.max(0L, latencyMs);
        this.httpCode = httpCode;
        this.message = message != null ? message : "";
        this.endpoint = endpoint != null ? endpoint : "";
    }

    public static ConnectionTestResult ok(long latencyMs, int httpCode, String endpoint, String message) {
        return new ConnectionTestResult(true, latencyMs, httpCode, message, endpoint);
    }

    public static ConnectionTestResult fail(long latencyMs, int httpCode, String endpoint, String message) {
        return new ConnectionTestResult(false, latencyMs, httpCode, message, endpoint);
    }

    @Override
    public String toString() {
        return "ConnectionTestResult{success=" + success
                + ", latencyMs=" + latencyMs
                + ", httpCode=" + httpCode
                + ", endpoint='" + endpoint + '\''
                + ", message='" + message + "'}";
    }
}

package com.bletyper.app.ble;

import java.util.List;
import java.util.Locale;

/**
 * Pure Java BLE device discovery and service-UUID matching helper (zero Android dependencies).
 * Supports multi-board medpulse～HID hardware typers (ESP32-S3, Pico W, nRF52840, etc.) via:
 * 1. Shared primary service UUID (v0.6 multi-board or v0.5 legacy NUS UUID) — highest priority.
 * 2. Case-insensitive broadcast device name fallback containing medpulse / ble-typer / ble_typer.
 */
public final class BleDeviceMatcher {

    public static final String APP_BRAND_NAME = "medpulse～HID";

    /** v0.6 shared multi-board HID typer primary GATT service UUID. */
    public static final String SHARED_SERVICE_UUID = "4fafc201-1fb5-459e-8fcc-c5c9c331914b";
    /** Optional v0.6 shared RX/TX characteristic UUIDs if firmware derives from shared base. */
    public static final String SHARED_RX_CHAR_UUID = "4fafc202-1fb5-459e-8fcc-c5c9c331914b";
    public static final String SHARED_TX_CHAR_UUID = "4fafc203-1fb5-459e-8fcc-c5c9c331914b";

    /** v0.5 legacy Nordic UART Service (NUS) GATT UUIDs. */
    public static final String LEGACY_NUS_SERVICE_UUID = "6e400001-b5a3-f393-e0a9-e50e24dcca9e";
    public static final String LEGACY_NUS_RX_CHAR_UUID = "6e400002-b5a3-f393-e0a9-e50e24dcca9e";
    public static final String LEGACY_NUS_TX_CHAR_UUID = "6e400003-b5a3-f393-e0a9-e50e24dcca9e";

    private static final String[] NAME_TOKENS = {
            "medpulse",
            "ble-typer",
            "ble_typer"
    };

    private BleDeviceMatcher() {
    }

    /**
     * Returns true if {@code uuid} matches either the v0.6 shared multi-board service UUID
     * or the v0.5 legacy NUS service UUID (case-insensitive, surrounding whitespace ignored).
     */
    public static boolean isSupportedServiceUuid(String uuid) {
        if (uuid == null) return false;
        String normalized = uuid.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) return false;
        return SHARED_SERVICE_UUID.equals(normalized) || LEGACY_NUS_SERVICE_UUID.equals(normalized);
    }

    /**
     * Returns true if any advertised service UUID in {@code serviceUuids} is supported.
     */
    public static boolean hasSupportedServiceUuid(List<String> serviceUuids) {
        if (serviceUuids == null || serviceUuids.isEmpty()) return false;
        for (int i = 0; i < serviceUuids.size(); i++) {
            if (isSupportedServiceUuid(serviceUuids.get(i))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Case-insensitive device-name fallback for boards that omit 128-bit UUIDs from primary ADV.
     */
    public static boolean matchesDeviceName(String deviceName) {
        if (deviceName == null) return false;
        String normalized = deviceName.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) return false;
        for (String token : NAME_TOKENS) {
            if (normalized.contains(token)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Matches a scanned BLE peripheral as a supported medpulse～HID hardware typer.
     * Advertised primary service UUID takes precedence; device name serves as fallback.
     */
    public static boolean matches(String deviceName, List<String> serviceUuids) {
        if (hasSupportedServiceUuid(serviceUuids)) {
            return true;
        }
        return matchesDeviceName(deviceName);
    }

    /**
     * Formats a clean display label preserving the board's advertised broadcast name when present.
     */
    public static String formatDisplayName(String deviceName, String deviceAddress) {
        if (deviceName != null && !deviceName.trim().isEmpty()) {
            return deviceName.trim();
        }
        if (deviceAddress != null && !deviceAddress.trim().isEmpty()) {
            return APP_BRAND_NAME + " (" + deviceAddress.trim() + ")";
        }
        return APP_BRAND_NAME + " 硬件打字机";
    }
}

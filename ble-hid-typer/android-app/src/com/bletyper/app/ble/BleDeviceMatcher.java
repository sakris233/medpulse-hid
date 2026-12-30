package com.bletyper.app.ble;

import java.util.List;
import java.util.Locale;

/**
 * Pure Java BLE discovery, service matching, and GATT binding priority helper (zero Android dependencies).
 * Discovery recognizes the compile-verified ESP32-S3 MedPulse-HID hardware families
 * (color TFT, headless mini, XIAO ESP32S3, and OLED) via:
 * 1. Advertised v0.6 shared service UUID or v0.5 legacy NUS service UUID.
 * 2. Case-insensitive broadcast name fallback containing medpulse / ble-typer / ble_typer,
 *    which keeps legacy {@code BLE-Typer-*}, {@code medpulse-HID}, and full-width-tilde
 *    broadcasts discoverable alongside {@code MedPulse-HID}.
 *
 * <p>Discovery is deliberately inclusive. Binding is not: the Android controller currently
 * emits only legacy NUS opcodes, so {@link #selectGattBinding} must prefer NUS whenever its
 * service and RX/TX characteristics are available.
 */
public final class BleDeviceMatcher {

    public static final String APP_BRAND_NAME = "MedPulse-HID";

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

    /** Binding decision for the Android controller's legacy NUS opcode encoder. */
    public enum GattBindingDecision {
        /** Legacy NUS service and both RX/TX characteristics are available. */
        LEGACY_NUS_READY,
        /** Only the v0.6 shared service is available; NUS opcodes must not be sent. */
        INCOMPATIBLE_SHARED_ONLY,
        /** No usable NUS or supported shared service was discovered. */
        NO_SUPPORTED_SERVICE;

        /** Returns true only when legacy NUS opcodes may be written to the bound RX characteristic. */
        public boolean allowsLegacyOpcodeWrites() {
            return this == LEGACY_NUS_READY;
        }
    }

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
     * Selects the GATT binding for the current Android controller.
     *
     * <p>When both the v0.6 shared service and the legacy NUS service are present, NUS wins
     * because the controller encodes NUS opcodes 0x01..0x07. A shared-only device is reported
     * as incompatible rather than binding the v0.6 service with the wrong opcode map.
     */
    public static GattBindingDecision selectGattBinding(
            boolean hasLegacyNusService,
            boolean hasLegacyNusRxCharacteristic,
            boolean hasLegacyNusTxCharacteristic,
            boolean hasSharedService) {
        if (hasLegacyNusService && hasLegacyNusRxCharacteristic && hasLegacyNusTxCharacteristic) {
            return GattBindingDecision.LEGACY_NUS_READY;
        }
        if (hasSharedService) {
            return GattBindingDecision.INCOMPATIBLE_SHARED_ONLY;
        }
        return GattBindingDecision.NO_SUPPORTED_SERVICE;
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
     * Matches a scanned BLE peripheral as a supported MedPulse-HID hardware typer.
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

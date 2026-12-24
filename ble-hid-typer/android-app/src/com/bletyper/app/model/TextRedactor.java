package com.bletyper.app.model;

import java.util.regex.Pattern;

/**
 * Privacy redaction contract.
 * Preserves patient name, bed number, and admission number verbatim.
 * Optionally masks 11-digit mainland China mobile phone numbers and 18-digit resident ID numbers.
 * Pure Java contract with zero Android framework dependencies.
 */
public final class TextRedactor {
    private static final Pattern ID_CARD_18_PATTERN =
            Pattern.compile("(?<!\\d)([1-9]\\d{5})(\\d{8})(\\d{3}[0-9Xx])(?![0-9A-Za-z])");

    private static final Pattern CN_MOBILE_11_PATTERN =
            Pattern.compile("(?<!\\d)(1[3-9]\\d)(\\d{4})(\\d{4})(?!\\d)");

    private TextRedactor() {
    }

    /**
     * Redacts 18-digit Chinese ID card numbers and 11-digit mainland China phone numbers
     * only when {@code maskPhoneAndId} is {@code true}.
     * Patient name, admission number, and bed number are always preserved verbatim.
     */
    public static String redact(String text, boolean maskPhoneAndId) {
        if (!maskPhoneAndId || text == null || text.isEmpty()) {
            return text;
        }
        String masked = ID_CARD_18_PATTERN.matcher(text).replaceAll("$1********$3");
        masked = CN_MOBILE_11_PATTERN.matcher(masked).replaceAll("$1****$3");
        return masked;
    }
}

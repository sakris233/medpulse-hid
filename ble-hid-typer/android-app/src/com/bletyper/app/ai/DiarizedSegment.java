package com.bletyper.app.ai;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Speaker-attributed dialogue segment produced by LLM diarization of raw ASR text.
 * Pure Java with zero Android dependencies.
 */
public final class DiarizedSegment {

    public enum Role {
        DOCTOR("doctor", "医生"),
        PATIENT_OR_OTHER("patient_or_other", "患者/其他"),
        UNCERTAIN("uncertain", "不确定");

        public final String wireValue;
        public final String displayLabel;

        Role(String wireValue, String displayLabel) {
            this.wireValue = wireValue;
            this.displayLabel = displayLabel;
        }

        public static Role fromString(String raw) {
            if (raw == null || raw.trim().isEmpty()) {
                return UNCERTAIN;
            }
            String s = raw.trim().toLowerCase(Locale.ROOT);
            if ("doctor".equals(s) || "doc".equals(s) || "clinician".equals(s) || "physician".equals(s)
                    || "医生".equals(s) || "医师".equals(s) || "大夫".equals(s)) {
                return DOCTOR;
            }
            if ("patient_or_other".equals(s) || "patient".equals(s) || "other".equals(s) || "family".equals(s)
                    || "患者".equals(s) || "病人".equals(s) || "家属".equals(s) || "其他人".equals(s)
                    || "患者或其他人".equals(s) || "患者/其他".equals(s) || "患者/其他人".equals(s)) {
                return PATIENT_OR_OTHER;
            }
            return UNCERTAIN;
        }
    }

    public final Role role;
    public final String text;

    public DiarizedSegment(Role role, String text) {
        this.role = role != null ? role : Role.UNCERTAIN;
        this.text = text != null ? text.trim() : "";
    }

    public Role getRole() {
        return role;
    }

    public String getText() {
        return text;
    }

    public String formatLine() {
        return "[" + role.displayLabel + "] " + text;
    }

    public static String formatTranscript(List<DiarizedSegment> segments) {
        if (segments == null || segments.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (DiarizedSegment seg : segments) {
            if (seg == null || seg.text.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(seg.formatLine());
        }
        return sb.toString();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof DiarizedSegment)) return false;
        DiarizedSegment that = (DiarizedSegment) o;
        return role == that.role && Objects.equals(text, that.text);
    }

    @Override
    public int hashCode() {
        return Objects.hash(role, text);
    }

    @Override
    public String toString() {
        return "DiarizedSegment{role=" + role + ", text='" + text + "'}";
    }
}

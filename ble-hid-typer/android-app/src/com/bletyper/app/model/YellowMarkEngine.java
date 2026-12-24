package com.bletyper.app.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Unified yellow pending-verification mark engine for syntax {@code {{待核:内容}}}.
 * Pure Java contract with zero Android framework dependencies.
 */
public final class YellowMarkEngine {
    public static final String MARKER_PREFIX = "{{待核:";
    public static final String MARKER_SUFFIX = "}}";

    private YellowMarkEngine() {
    }

    /**
     * Immutable text segment produced by {@link #parseSegments(String)}.
     */
    public static final class Segment {
        private final String text;
        private final boolean pending;
        private final int pendingIndex;

        public Segment(String text, boolean pending, int pendingIndex) {
            this.text = text != null ? text : "";
            this.pending = pending;
            this.pendingIndex = pending ? pendingIndex : -1;
        }

        public String getText() {
            return text;
        }

        public boolean isPending() {
            return pending;
        }

        /**
         * Zero-based index among pending segments, or {@code -1} for normal text segments.
         */
        public int getPendingIndex() {
            return pendingIndex;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Segment)) return false;
            Segment other = (Segment) o;
            return pending == other.pending
                    && pendingIndex == other.pendingIndex
                    && Objects.equals(text, other.text);
        }

        @Override
        public int hashCode() {
            return Objects.hash(text, pending, pendingIndex);
        }

        @Override
        public String toString() {
            return "Segment{text='" + text + "', pending=" + pending + ", pendingIndex=" + pendingIndex + '}';
        }
    }

    /**
     * Parses text into plain and pending segments.
     * Unclosed or nested {@code {{待核:} prefixes are kept verbatim as plain text without throwing.
     */
    public static List<Segment> parseSegments(String text) {
        if (text == null || text.isEmpty()) {
            return Collections.emptyList();
        }
        List<Segment> segments = new ArrayList<>();
        StringBuilder plainBuf = new StringBuilder();
        int len = text.length();
        int pos = 0;
        int pendingIndex = 0;

        while (pos < len) {
            int open = text.indexOf(MARKER_PREFIX, pos);
            if (open < 0) {
                plainBuf.append(text, pos, len);
                break;
            }
            if (open > pos) {
                plainBuf.append(text, pos, open);
            }
            int contentStart = open + MARKER_PREFIX.length();
            int close = text.indexOf(MARKER_SUFFIX, contentStart);
            if (close < 0) {
                // Unclosed marker: preserve remainder verbatim as plain text.
                plainBuf.append(text, open, len);
                break;
            }
            int nestedOpen = text.indexOf(MARKER_PREFIX, contentStart);
            if (nestedOpen >= 0 && nestedOpen < close) {
                // Outer prefix was never closed before another prefix opened; keep outer prefix verbatim.
                plainBuf.append(text, open, nestedOpen);
                pos = nestedOpen;
                continue;
            }

            if (plainBuf.length() > 0) {
                segments.add(new Segment(plainBuf.toString(), false, -1));
                plainBuf.setLength(0);
            }
            String inner = text.substring(contentStart, close);
            segments.add(new Segment(inner, true, pendingIndex++));
            pos = close + MARKER_SUFFIX.length();
        }

        if (plainBuf.length() > 0) {
            segments.add(new Segment(plainBuf.toString(), false, -1));
        }
        return Collections.unmodifiableList(segments);
    }

    public static int countPending(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (Segment seg : parseSegments(text)) {
            if (seg.isPending()) {
                count++;
            }
        }
        return count;
    }

    public static boolean hasPending(String text) {
        return countPending(text) > 0;
    }

    /**
     * Confirms only the 0-based {@code index}-th pending marker, removing its wrapper and keeping its inner text.
     * Out-of-range indices return {@code text} unchanged (or {@code ""} if {@code text} is {@code null}).
     */
    public static String confirmOne(String text, int index) {
        if (text == null) {
            return "";
        }
        if (text.isEmpty() || index < 0) {
            return text;
        }
        List<Segment> segments = parseSegments(text);
        boolean matched = false;
        StringBuilder out = new StringBuilder(text.length());
        for (Segment seg : segments) {
            if (!seg.isPending()) {
                out.append(seg.getText());
            } else if (seg.getPendingIndex() == index) {
                out.append(seg.getText());
                matched = true;
            } else {
                out.append(MARKER_PREFIX).append(seg.getText()).append(MARKER_SUFFIX);
            }
        }
        return matched ? out.toString() : text;
    }

    /**
     * Confirms all pending markers, replacing every {@code {{待核:内容}}} with {@code 内容}.
     * Returns {@code ""} when {@code text} is {@code null}.
     */
    public static String confirmAll(String text) {
        if (text == null) {
            return "";
        }
        if (text.isEmpty()) {
            return text;
        }
        List<Segment> segments = parseSegments(text);
        StringBuilder out = new StringBuilder(text.length());
        for (Segment seg : segments) {
            out.append(seg.getText());
        }
        return out.toString();
    }

    /**
     * Strips all pending marker wrappers before sending plain clinical text to BLE HID typing.
     */
    public static String stripMarkersForTyping(String text) {
        return confirmAll(text);
    }
}

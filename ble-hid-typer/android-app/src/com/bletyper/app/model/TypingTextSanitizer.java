package com.bletyper.app.model;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Converts model-generated Markdown-like output into plain clinical text suitable for typing into
 * HIS/Word. The implementation is pure Java and protects both Chinese and English pending-mark
 * spans verbatim, including their original prefix spelling.
 */
public final class TypingTextSanitizer {
    private static final Pattern HEADING = Pattern.compile("^[ \\t]{0,3}#{1,6}[ \\t]+(.*)$");
    private static final Pattern HEADING_WITHOUT_SPACE =
            Pattern.compile("^[ \\t]{0,3}#{1,6}(?=[^#\\s])(.*)$");
    private static final Pattern FENCED_CODE_DELIMITER =
            Pattern.compile("^[ \\t]{0,3}(?:```|~~~).*$");
    private static final Pattern BLOCKQUOTE_PREFIX = Pattern.compile("^[ \\t]{0,3}>(?:[ \\t]+|$)");
    private static final Pattern INLINE_CODE = Pattern.compile("`([^`\\n]+)`");
    private static final Pattern HORIZONTAL_RULE =
            Pattern.compile("^[ \\t]*(?:-{3,}|\\*{3,}|_{3,})[ \\t]*$");
    private static final Pattern UNORDERED_LIST = Pattern.compile("^([ \\t]*)[-*][ \\t]+(.*)$");
    private static final Pattern STRONG_ASTERISK =
            Pattern.compile("\\*\\*(?=\\S)(.+?)(?<=\\S)\\*\\*");
    private static final Pattern STRONG_UNDERSCORE =
            Pattern.compile("__(?=\\S)(.+?)(?<=\\S)__");
    private static final Pattern ITALIC_ASTERISK = Pattern.compile(
            "(?<![0-9A-Za-z*])\\*(?=\\S)([^*\\n]+?)(?<=\\S)\\*(?![0-9A-Za-z*])");
    private static final Pattern ITALIC_UNDERSCORE = Pattern.compile(
            "(?<![0-9A-Za-z_])_(?=\\S)([^_\\n]+?)(?<=\\S)_(?![0-9A-Za-z_])");
    private static final Pattern EXCESSIVE_LINE_BREAKS = Pattern.compile("\\n{3,}");

    private TypingTextSanitizer() {
    }

    /**
     * Removes rich Markdown decoration while retaining clinical text and every closed
     * {@code {{待核:...}}} and {@code {{VERIFY:...}}} markers byte-for-byte. Null input returns
     * an empty string.
     */
    public static String sanitizeForTyping(String rawText) {
        if (rawText == null || rawText.isEmpty()) {
            return "";
        }

        ProtectedText protectedText = protectYellowMarks(rawText);
        String text = protectedText.text.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = text.split("\n", -1);
        StringBuilder cleaned = new StringBuilder(text.length());
        boolean wroteLine = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (FENCED_CODE_DELIMITER.matcher(line).matches()) {
                continue;
            }
            while (BLOCKQUOTE_PREFIX.matcher(line).find()) {
                line = BLOCKQUOTE_PREFIX.matcher(line).replaceFirst("");
            }
            if (FENCED_CODE_DELIMITER.matcher(line).matches()) {
                continue;
            }
            if (HORIZONTAL_RULE.matcher(line).matches()) {
                line = "";
            } else {
                Matcher heading = HEADING.matcher(line);
                if (heading.matches()) {
                    line = heading.group(1);
                } else {
                    Matcher compactHeading = HEADING_WITHOUT_SPACE.matcher(line);
                    if (compactHeading.matches()) {
                        line = compactHeading.group(1);
                    }
                }

                Matcher list = UNORDERED_LIST.matcher(line);
                if (list.matches()) {
                    line = list.group(1) + "· " + list.group(2);
                }
            }
            line = INLINE_CODE.matcher(line).replaceAll("$1");
            line = stripEmphasis(line);
            line = stripEmphasis(line);
            if (wroteLine) {
                cleaned.append('\n');
            }
            cleaned.append(line);
            wroteLine = true;
        }

        String normalized = EXCESSIVE_LINE_BREAKS.matcher(cleaned).replaceAll("\n\n");
        return restoreYellowMarks(normalized, protectedText.markers);
    }

    private static String stripEmphasis(String line) {
        String result = STRONG_ASTERISK.matcher(line).replaceAll("$1");
        result = STRONG_UNDERSCORE.matcher(result).replaceAll("$1");
        result = ITALIC_ASTERISK.matcher(result).replaceAll("$1");
        result = ITALIC_UNDERSCORE.matcher(result).replaceAll("$1");
        return result;
    }

    private static ProtectedText protectYellowMarks(String input) {
        List<String> markers = new ArrayList<>();
        StringBuilder out = new StringBuilder(input.length());
        int pos = 0;
        while (pos < input.length()) {
            int zhStart = input.indexOf(YellowMarkEngine.MARKER_PREFIX, pos);
            int enStart = input.indexOf(YellowMarkEngine.MARKER_PREFIX_EN, pos);
            int start = zhStart < 0 ? enStart
                    : (enStart < 0 ? zhStart : Math.min(zhStart, enStart));
            if (start < 0) {
                out.append(input, pos, input.length());
                break;
            }
            out.append(input, pos, start);
            int markerStartEnd = start + (start == zhStart
                    ? YellowMarkEngine.MARKER_PREFIX.length()
                    : YellowMarkEngine.MARKER_PREFIX_EN.length());
            int close = input.indexOf(YellowMarkEngine.MARKER_SUFFIX, markerStartEnd);
            if (close < 0) {
                out.append(input, start, input.length());
                break;
            }
            int end = close + YellowMarkEngine.MARKER_SUFFIX.length();
            int index = markers.size();
            markers.add(input.substring(start, end));
            out.append('\uE000').append(index).append('\uE001');
            pos = end;
        }
        return new ProtectedText(out.toString(), markers);
    }

    private static String restoreYellowMarks(String text, List<String> markers) {
        String result = text;
        for (int i = 0; i < markers.size(); i++) {
            String token = "\uE000" + i + "\uE001";
            result = result.replace(token, markers.get(i));
        }
        return result;
    }

    private static final class ProtectedText {
        final String text;
        final List<String> markers;

        ProtectedText(String text, List<String> markers) {
            this.text = text;
            this.markers = markers;
        }
    }
}

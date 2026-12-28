package com.bletyper.app.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses Chinese clinical documents into headingless sections and supports exact in-place
 * replacement of one section body. Pure Java with zero Android framework dependencies.
 */
public final class HisSectionEngine {
    private static final Pattern BRACKET_HEADER = Pattern.compile(
            "^([ \\t]*(?:#{1,6}[ \\t]*)?)(?:(\\*\\*|__)[ \\t]*)?([【\\[])[ \\t]*"
                    + "([^】\\]:：\\r\\n]+?)[ \\t]*([】\\]])"
                    + "(?:[ \\t]*(\\*\\*|__))?[ \\t]*([:：])?[ \\t]*");
    private static final Pattern COLON_HEADER = Pattern.compile(
            "^([ \\t]*(?:#{1,6}[ \\t]*)?)(?:(\\*\\*|__)[ \\t]*)?"
                    + "([^:：\\r\\n*_]+?)[ \\t]*(?:(\\*\\*|__)[ \\t]*)?([:：])[ \\t]*");
    private static final Pattern BOLD_COLON_HEADER = Pattern.compile(
            "^([ \\t]*(?:#{1,6}[ \\t]*)?)(\\*\\*|__)[ \\t]*"
                    + "([^:：\\r\\n*_]+?)[ \\t]*[:：][ \\t]*(\\2)[ \\t]*");
    private static final Pattern MARKDOWN_ONLY_HEADER = Pattern.compile(
            "^([ \\t]*#{1,6}[ \\t]*)([^:：【】\\[\\]\\r\\n]+?)[ \\t]*$");

    private static final Map<String, String> TITLE_ALIASES;

    static {
        Map<String, String> aliases = new HashMap<>();
        addAlias(aliases, "主诉", "chiefcomplaint", "chiefcomplaints");
        addAlias(aliases, "现病史", "historyofpresentillness", "presentillness");
        addAlias(aliases, "既往史", "pasthistory", "pastmedicalhistory", "过去史", "既往病史");
        addAlias(aliases, "个人史", "personalhistory");
        addAlias(aliases, "婚育史", "maritalandchildbearinghistory", "婚姻生育史", "月经婚育史");
        addAlias(aliases, "家族史", "familyhistory");
        addAlias(aliases, "体格检查", "physicalexamination", "查体", "体格检查结果");
        addAlias(aliases, "专科检查", "specialistexamination", "specializedexamination", "专科情况", "专科查体");
        addAlias(aliases, "辅助检查", "auxiliaryexamination", "auxiliaryexaminations", "辅助检查结果");
        addAlias(aliases, "病例特点", "casesummary", "病例摘要");
        addAlias(aliases, "初步诊断", "preliminarydiagnosis", "initialdiagnosis", "入院诊断");
        addAlias(aliases, "鉴别诊断", "differentialdiagnosis");
        addAlias(aliases, "拟诊讨论", "diagnosticdiscussion", "诊断讨论");
        addAlias(aliases, "诊疗计划", "treatmentplan", "treatmentplanning", "诊治计划", "处理计划");
        addAlias(aliases, "入院情况", "admissionstatus", "admissioncondition");
        addAlias(aliases, "诊疗经过", "treatmentcourse", "诊治经过", "治疗经过", "住院经过");
        addAlias(aliases, "出院情况", "dischargestatus", "dischargecondition");
        addAlias(aliases, "出院诊断", "dischargediagnosis", "最后诊断", "finaldiagnosis");
        addAlias(aliases, "出院医嘱", "dischargeinstructions", "dischargeadvice", "出院指导", "出院带药");
        TITLE_ALIASES = Collections.unmodifiableMap(aliases);
    }

    private HisSectionEngine() {
    }

    /** Immutable parsed section with exact original-text offsets. */
    public static final class HisSection {
        /** Zero-based section index among recognized headings, or 0 for the untitled fallback. */
        public final int index;
        /** Clean clinical heading without brackets, emphasis, hash marks, or colon. */
        public final String title;
        /** Exact raw heading prefix, including any newline/indent before the body. */
        public final String rawHeader;
        /** Original body bytes/text, including pending markers, without heading text. */
        public final String rawBody;
        /** Plain body suitable for typing: pending wrappers and Markdown decoration removed. */
        public final String cleanBody;
        /** Inclusive start offset of {@link #rawHeader} in the parsed document. */
        public final int startOffset;
        /** Exclusive end offset of {@link #rawBody} in the parsed document. */
        public final int endOffset;

        private static final int NO_SOURCE = -1;
        private final int sourceDocumentLength;
        private final int sourceDocumentHash;

        public HisSection(
                int index,
                String title,
                String rawHeader,
                String rawBody,
                String cleanBody,
                int startOffset,
                int endOffset) {
            this(index, title, rawHeader, rawBody, cleanBody, startOffset, endOffset,
                    NO_SOURCE, 0);
        }

        private HisSection(
                int index,
                String title,
                String rawHeader,
                String rawBody,
                String cleanBody,
                int startOffset,
                int endOffset,
                int sourceDocumentLength,
                int sourceDocumentHash) {
            this.index = index;
            this.title = title != null ? title : "";
            this.rawHeader = rawHeader != null ? rawHeader : "";
            this.rawBody = rawBody != null ? rawBody : "";
            this.cleanBody = cleanBody != null ? cleanBody : "";
            this.startOffset = startOffset;
            this.endOffset = endOffset;
            this.sourceDocumentLength = sourceDocumentLength;
            this.sourceDocumentHash = sourceDocumentHash;
        }

        public int getIndex() {
            return index;
        }

        public String getTitle() {
            return title;
        }

        public String getRawHeader() {
            return rawHeader;
        }

        public String getRawBody() {
            return rawBody;
        }

        public String getCleanBody() {
            return cleanBody;
        }

        public int getStartOffset() {
            return startOffset;
        }

        public int getEndOffset() {
            return endOffset;
        }

        /** Offset immediately after {@link #rawHeader}; this is also the raw-body start. */
        public int getBodyStartOffset() {
            return startOffset + rawHeader.length();
        }

        public boolean hasPendingMarkers() {
            return YellowMarkEngine.hasPending(rawBody);
        }

        public int getPendingMarkerCount() {
            return YellowMarkEngine.countPending(rawBody);
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof HisSection)) return false;
            HisSection that = (HisSection) other;
            return index == that.index
                    && startOffset == that.startOffset
                    && endOffset == that.endOffset
                    && Objects.equals(title, that.title)
                    && Objects.equals(rawHeader, that.rawHeader)
                    && Objects.equals(rawBody, that.rawBody)
                    && Objects.equals(cleanBody, that.cleanBody);
        }

        @Override
        public int hashCode() {
            return Objects.hash(index, title, rawHeader, rawBody, cleanBody, startOffset, endOffset);
        }

        @Override
        public String toString() {
            return "HisSection{index=" + index + ", title='" + title + "', startOffset=" + startOffset
                    + ", endOffset=" + endOffset + '}';
        }
    }

    /**
     * Parses recognized line-leading clinical headings. Null or blank input returns an empty list;
     * non-blank input without a recognized heading returns one safe full-document "正文" section.
     */
    public static List<HisSection> parseSections(String documentText) {
        if (documentText == null || documentText.trim().isEmpty()) {
            return Collections.emptyList();
        }

        int length = documentText.length();
        int sourceDocumentHash = documentText.hashCode();
        List<DetectedHeader> headers = new ArrayList<>();
        int lineStart = 0;
        while (lineStart < length) {
            int contentEnd = lineStart;
            while (contentEnd < length) {
                char ch = documentText.charAt(contentEnd);
                if (ch == '\r' || ch == '\n') break;
                contentEnd++;
            }
            int lineEnd = contentEnd;
            if (lineEnd < length) {
                if (documentText.charAt(lineEnd) == '\r' && lineEnd + 1 < length
                        && documentText.charAt(lineEnd + 1) == '\n') {
                    lineEnd += 2;
                } else {
                    lineEnd++;
                }
            }

            String line = documentText.substring(lineStart, contentEnd);
            HeaderMatch match = matchHeader(line);
            if (match != null) {
                String canonicalTitle = canonicalTitle(match.rawTitle);
                if (canonicalTitle != null) {
                    headers.add(new DetectedHeader(
                            lineStart, lineStart + match.matchedLength, canonicalTitle));
                }
            }
            lineStart = lineEnd;
        }

        if (headers.isEmpty()) {
            return Collections.singletonList(new HisSection(
                    0,
                    "正文",
                    "",
                    documentText,
                    cleanForTyping(documentText),
                    0,
                    length,
                    length,
                    sourceDocumentHash));
        }

        List<HisSection> sections = new ArrayList<>(headers.size());
        for (int i = 0; i < headers.size(); i++) {
            DetectedHeader header = headers.get(i);
            int nextStart = i + 1 < headers.size() ? headers.get(i + 1).lineStart : length;
            int candidateBodyStart = header.matchedPrefixEnd;
            int bodyStart = candidateBodyStart;
            while (bodyStart < nextStart && Character.isWhitespace(documentText.charAt(bodyStart))) {
                bodyStart++;
            }

            String rawHeader;
            String rawBody;
            int bodyEnd;
            if (bodyStart >= nextStart) {
                // A heading with no body: keep its line terminator outside the section so a later
                // insertion cannot consume or fuse with the following heading's separator.
                bodyStart = candidateBodyStart;
                bodyEnd = candidateBodyStart;
                rawHeader = documentText.substring(header.lineStart, bodyStart);
                rawBody = "";
            } else {
                bodyEnd = nextStart;
                while (bodyEnd > bodyStart && Character.isWhitespace(documentText.charAt(bodyEnd - 1))) {
                    bodyEnd--;
                }
                rawHeader = documentText.substring(header.lineStart, bodyStart);
                rawBody = documentText.substring(bodyStart, bodyEnd);
            }

            sections.add(new HisSection(
                    i,
                    header.canonicalTitle,
                    rawHeader,
                    rawBody,
                    cleanForTyping(rawBody),
                    header.lineStart,
                    bodyEnd,
                    length,
                    sourceDocumentHash));
        }
        return Collections.unmodifiableList(sections);
    }

    /**
     * Replaces only the selected section's body bytes. The exact header, preamble, separators,
     * other sections, and trailing bytes remain untouched.
     *
     * @throws IllegalArgumentException for null input, invalid offsets, or a section that no longer
     *         belongs to {@code originalDoc}
     */
    public static String replaceSectionBody(String originalDoc, HisSection section, String newRawBody) {
        if (originalDoc == null) {
            throw new IllegalArgumentException("originalDoc must not be null");
        }
        if (section == null) {
            throw new IllegalArgumentException("section must not be null");
        }
        if (newRawBody == null) {
            throw new IllegalArgumentException("newRawBody must not be null");
        }

        if (section.sourceDocumentLength != HisSection.NO_SOURCE
                && (section.sourceDocumentLength != originalDoc.length()
                        || section.sourceDocumentHash != originalDoc.hashCode())) {
            throw new IllegalArgumentException("Section is stale or does not belong to this document");
        }

        long bodyStartLong = (long) section.startOffset + section.rawHeader.length();
        if (section.startOffset < 0
                || bodyStartLong < section.startOffset
                || bodyStartLong > section.endOffset
                || section.endOffset > originalDoc.length()) {
            throw new IllegalArgumentException("Section offsets are outside the original document");
        }
        int bodyStart = (int) bodyStartLong;
        if (!originalDoc.startsWith(section.rawHeader, section.startOffset)
                || !originalDoc.substring(bodyStart, section.endOffset).equals(section.rawBody)) {
            throw new IllegalArgumentException("Section is stale or does not belong to this document");
        }

        return originalDoc.substring(0, bodyStart) + newRawBody
                + originalDoc.substring(section.endOffset);
    }

    private static String cleanForTyping(String rawBody) {
        return TypingTextSanitizer.sanitizeForTyping(
                YellowMarkEngine.stripMarkersForTyping(rawBody));
    }

    private static void addAlias(Map<String, String> aliases, String canonical, String... aliasesForTitle) {
        aliases.put(normalizeKey(canonical), canonical);
        for (String alias : aliasesForTitle) {
            aliases.put(normalizeKey(alias), canonical);
        }
    }

    private static String canonicalTitle(String rawTitle) {
        if (rawTitle == null) {
            return null;
        }
        return TITLE_ALIASES.get(normalizeKey(rawTitle));
    }

    private static String normalizeKey(String value) {
        String collapsed = value.trim().replaceAll("[\\s\\u3000]+", "");
        return collapsed.toLowerCase(Locale.ROOT);
    }

    private static HeaderMatch matchHeader(String line) {
        Matcher bracket = BRACKET_HEADER.matcher(line);
        if (bracket.find()) {
            String openBold = bracket.group(2);
            String closeBold = bracket.group(6);
            String openBracket = bracket.group(3);
            String closeBracket = bracket.group(5);
            boolean matchingBrackets = ("【".equals(openBracket) && "】".equals(closeBracket))
                    || ("[".equals(openBracket) && "]".equals(closeBracket));
            boolean matchingBold = (openBold == null && closeBold == null)
                    || (openBold != null && openBold.equals(closeBold));
            if (matchingBrackets && matchingBold) {
                return new HeaderMatch(bracket.group(4), bracket.end());
            }
        }

        Matcher boldColon = BOLD_COLON_HEADER.matcher(line);
        if (boldColon.find()) {
            return new HeaderMatch(boldColon.group(3), boldColon.end());
        }

        Matcher colon = COLON_HEADER.matcher(line);
        if (colon.find()) {
            String openBold = colon.group(2);
            String closeBold = colon.group(4);
            boolean matchingBold = (openBold == null && closeBold == null)
                    || (openBold != null && openBold.equals(closeBold));
            if (matchingBold) {
                return new HeaderMatch(colon.group(3), colon.end());
            }
        }

        Matcher markdown = MARKDOWN_ONLY_HEADER.matcher(line);
        if (markdown.matches()) {
            return new HeaderMatch(markdown.group(2), markdown.end());
        }
        return null;
    }

    private static final class HeaderMatch {
        final String rawTitle;
        final int matchedLength;

        HeaderMatch(String rawTitle, int matchedLength) {
            this.rawTitle = rawTitle;
            this.matchedLength = matchedLength;
        }
    }

    private static final class DetectedHeader {
        final int lineStart;
        final int matchedPrefixEnd;
        final String canonicalTitle;

        DetectedHeader(int lineStart, int matchedPrefixEnd, String canonicalTitle) {
            this.lineStart = lineStart;
            this.matchedPrefixEnd = matchedPrefixEnd;
            this.canonicalTitle = canonicalTitle;
        }
    }
}

package com.bletyper.app.ai;

import com.bletyper.app.model.PatientRecord;
import com.bletyper.app.model.TypingTextSanitizer;
import com.bletyper.app.model.YellowMarkEngine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Prompt, parser, and anti-misattribution validator for unified multi-patient ward-round notes.
 * A segment is bound by an exact active patient ID or, only when that ID is absent/invalid, by a
 * unique bed or name match. Conflicts and ambiguous matches are always quarantined as unmatched.
 */
public final class BatchRoundSplitter {
    public static final String CONFIDENCE_HIGH = "high";
    public static final String CONFIDENCE_MEDIUM = "medium";
    public static final String CONFIDENCE_LOW = "low";

    private BatchRoundSplitter() {
    }

    /** Immutable prompt pair, with toString suitable for logging or debugging. */
    public static final class BatchPrompt {
        public final String systemPrompt;
        public final String userPrompt;

        private BatchPrompt(String systemPrompt, String userPrompt) {
            this.systemPrompt = systemPrompt != null ? systemPrompt : "";
            this.userPrompt = userPrompt != null ? userPrompt : "";
        }

        public String getSystemPrompt() { return systemPrompt; }
        public String getUserPrompt() { return userPrompt; }

        @Override
        public String toString() {
            return "BatchPrompt{systemPrompt='" + systemPrompt + "', userPrompt='" + userPrompt + "'}";
        }
    }

    /** Validated, safely attributed daily-progress entry. */
    public static final class BatchEntry {
        public final String patientId;
        public final String mentionedBed;
        public final String mentionedName;
        public final String confidence;
        public final String excerpt;
        public final String noteText;
        public final int pendingCount;

        private BatchEntry(String patientId, String mentionedBed, String mentionedName,
                           String confidence, String excerpt, String noteText, int pendingCount) {
            this.patientId = patientId;
            this.mentionedBed = mentionedBed;
            this.mentionedName = mentionedName;
            this.confidence = confidence;
            this.excerpt = excerpt;
            this.noteText = noteText;
            this.pendingCount = pendingCount;
        }

        public String getPatientId() { return patientId; }
        public String getMentionedBed() { return mentionedBed; }
        public String getMentionedName() { return mentionedName; }
        public String getConfidence() { return confidence; }
        public String getExcerpt() { return excerpt; }
        public String getNoteText() { return noteText; }
        public int getPendingCount() { return pendingCount; }
    }

    /** Segment that could not be attributed safely. */
    public static final class UnmatchedSegment {
        public final String excerpt;
        public final String reason;

        private UnmatchedSegment(String excerpt, String reason) {
            this.excerpt = excerpt != null ? excerpt : "";
            this.reason = reason != null ? reason : "";
        }

        public String getExcerpt() { return excerpt; }
        public String getReason() { return reason; }
    }

    /** Immutable validated result. List order follows model output; rejected entries follow supplied unmatched items. */
    public static final class BatchResult {
        public final List<BatchEntry> entries;
        /** Descriptive alias for {@link #entries}. */
        public final List<BatchEntry> validatedEntries;
        public final List<UnmatchedSegment> unmatchedSegments;
        public final int entryCount;
        public final int acceptedCount;
        public final int unmatchedCount;

        private BatchResult(List<BatchEntry> entries, List<UnmatchedSegment> unmatchedSegments) {
            this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
            this.validatedEntries = this.entries;
            this.unmatchedSegments = Collections.unmodifiableList(new ArrayList<>(unmatchedSegments));
            this.entryCount = this.entries.size();
            this.acceptedCount = this.entryCount;
            this.unmatchedCount = this.unmatchedSegments.size();
        }

        public List<BatchEntry> getEntries() { return entries; }
        public List<BatchEntry> getValidatedEntries() { return entries; }
        public List<UnmatchedSegment> getUnmatchedSegments() { return unmatchedSegments; }
        public int getEntryCount() { return entryCount; }
        public int getValidatedEntryCount() { return entryCount; }
        public int getUnmatchedCount() { return unmatchedCount; }
        public int getUnmatchedSegmentCount() { return unmatchedCount; }
    }

    public static class BatchRoundParseException extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        public BatchRoundParseException(String message) { super(message); }
        public BatchRoundParseException(String message, Throwable cause) { super(message, cause); }
    }

    /** Builds the bilingual batch-round prompt with an explicit active-patient roster. */
    public static BatchPrompt buildPrompt(String fullTranscript,
                                          List<PatientRecord> activePatients,
                                          String lang) {
        boolean english = isEnglish(lang);
        List<PatientRecord> rosters = activePatients(activePatients);
        List<Object> rosterJson = new ArrayList<>();
        for (PatientRecord patient : rosters) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", safe(patient.id));
            row.put("bedNo", safe(patient.bedNo));
            row.put("name", safe(patient.name));
            row.put("diagnosis", safe(patient.diagnosis));
            row.put("severityLevel", patient.getSeverityLevel());
            rosterJson.add(row);
        }
        String roster = SimpleJson.toJson(rosterJson);
        String transcript = fullTranscript != null ? fullTranscript : "";

        StringBuilder system = new StringBuilder();
        if (english) {
            system.append("You split a multi-patient ward-round transcript into attributable daily-progress notes. ");
            system.append("Use only the supplied active-patient roster and the transcript. Never guess an attribution.\n");
            system.append("Return ONLY one strict JSON object, with no Markdown, code fence, or prose, in exactly this durable schema:\n");
        } else {
            system.append("你是多患者查房转写拆分助手。只能依据提供的在院患者名单和原始转写进行归属，禁止猜测。\n");
            system.append("仅返回一个严格 JSON 对象，不得包含 Markdown、代码围栏或额外说明，结构必须严格为：\n");
        }
        system.append("{\"entries\":[{\"patientId\":\"...\",\"mentionedBed\":\"...\",\"mentionedName\":\"...\",")
                .append("\"confidence\":\"high|medium|low\",\"excerpt\":\"...\",\"noteText\":\"...\"}],")
                .append("\"unmatchedSegments\":[{\"excerpt\":\"...\",\"reason\":\"...\"}]}\n");
        if (english) {
            system.append("Rules: patientId may only use an exact ID from the active roster. If patientId is missing or invalid, a bed or name may be used only when it uniquely matches one active patient; then confidence must be medium or low. ");
            system.append("If bed and name uniquely match different patients, or no unique match exists, put the segment in unmatchedSegments. ");
            system.append("Every unmatchedSegments item must use exactly excerpt and reason; every entry must use exactly the six schema fields. ");
            system.append("Preserve all clinical numbers, inequalities, units, and both {{待核:...}} and {{VERIFY:...}} markers in noteText. Do not invent facts.\n");
            system.append("Active-patient roster (JSON):\n").append(roster);
        } else {
            system.append("规则：patientId 只能使用在院名单中的精确 ID；缺失或无效时，仅当床号或姓名在在院名单中唯一匹配一人方可归属，且 confidence 必须为 medium 或 low。 ");
            system.append("床号与姓名各自唯一指向不同患者、存在多个匹配或无可靠匹配时，必须放入 unmatchedSegments，禁止猜测。 ");
            system.append("unmatchedSegments 每项只能含 excerpt 和 reason；entries 每项只能含 schema 中六个字段。 ");
            system.append("noteText 必须保留临床数值、不等式、单位以及 {{待核:...}}、{{VERIFY:...}} 标记，不得虚构事实。\n");
            system.append("在院患者名单（JSON）：\n").append(roster);
        }

        String user = english
                ? "Split the following ward-round transcript according to the active-patient roster and return only the strict JSON object:\n\n" + transcript
                : "请按在院患者名单拆分以下查房转写，并且只返回严格 JSON 对象：\n\n" + transcript;
        return new BatchPrompt(system.toString(), user);
    }

    /**
     * Parses model output, tolerates JSON fences/surrounding prose, and applies attribution safety.
     * Direct active ID matches keep normalized confidence (invalid/blank defaults to medium).
     * Unique bed/name fallback is capped at medium. Every rejected or ambiguous segment is added
     * to {@link BatchResult#unmatchedSegments}. Malformed output throws
     * {@link BatchRoundParseException}.
     */
    public static BatchResult parseAndValidate(String llmRawOutput,
                                               List<PatientRecord> activePatients,
                                               String lang) {
        boolean english = isEnglish(lang);
        Map<String, Object> root = parseRoot(llmRawOutput, english);
        List<Object> rawEntries = requireArray(root, "entries", english);
        List<Object> rawUnmatched = requireArray(root, "unmatchedSegments", english);

        List<PatientRecord> active = activePatients(activePatients);
        RosterIndex index = new RosterIndex(active);
        List<BatchEntry> accepted = new ArrayList<>();
        List<UnmatchedSegment> unmatched = new ArrayList<>();

        for (Object raw : rawUnmatched) {
            Map<String, Object> object = requireObject(raw, "unmatchedSegments item", english);
            rejectUnknownKeys(object, english, "excerpt", "reason");
            String excerpt = optionalString(object, "excerpt", english).trim();
            String reason = optionalString(object, "reason", english).trim();
            if (reason.isEmpty()) {
                reason = english ? "Model marked this segment as unmatched." : "模型已将该片段标记为未匹配。";
            }
            unmatched.add(new UnmatchedSegment(excerpt, reason));
        }

        for (Object raw : rawEntries) {
            Map<String, Object> object = requireObject(raw, "entries item", english);
            rejectUnknownKeys(object, english, "patientId", "mentionedBed", "mentionedName",
                    "confidence", "excerpt", "noteText");
            String patientId = optionalString(object, "patientId", english).trim();
            String mentionedBed = optionalString(object, "mentionedBed", english).trim();
            String mentionedName = optionalString(object, "mentionedName", english).trim();
            String confidence = normalizeConfidence(optionalString(object, "confidence", english));
            String excerpt = optionalString(object, "excerpt", english).trim();
            String rawNote = optionalString(object, "noteText", english);

            Attribution attribution = attribute(patientId, mentionedBed, mentionedName,
                    confidence, index, english);
            if (!attribution.accepted) {
                String quarantineExcerpt = !excerpt.isEmpty() ? excerpt : rawNote.trim();
                unmatched.add(new UnmatchedSegment(quarantineExcerpt, attribution.reason));
                continue;
            }
            String safeNote = TypingTextSanitizer.sanitizeForTyping(rawNote);
            int pendingCount = YellowMarkEngine.countPending(safeNote);
            accepted.add(new BatchEntry(attribution.patient.id, mentionedBed, mentionedName,
                    attribution.confidence, excerpt, safeNote, pendingCount));
        }
        return new BatchResult(accepted, unmatched);
    }

    private static final class Attribution {
        final boolean accepted;
        final PatientRecord patient;
        final String confidence;
        final String reason;

        private Attribution(boolean accepted, PatientRecord patient, String confidence, String reason) {
            this.accepted = accepted;
            this.patient = patient;
            this.confidence = confidence;
            this.reason = reason;
        }
    }

    private static Attribution attribute(String patientId, String mentionedBed, String mentionedName,
                                         String normalizedConfidence, RosterIndex index, boolean english) {
        if (!patientId.isEmpty()) {
            PatientRecord exact = index.byUniqueId.get(patientId);
            if (exact != null) {
                return new Attribution(true, exact, normalizedConfidence, "");
            }
        }

        PatientRecord byBed = index.uniqueMatch(index.byBed, mentionedBed);
        boolean bedMatched = byBed != null;
        if (!mentionedBed.isEmpty() && !bedMatched && index.bedAmbiguous(mentionedBed)) {
            bedMatched = false;
        }
        PatientRecord byName = index.uniqueMatch(index.byName, mentionedName);
        boolean nameMatched = byName != null;

        if (bedMatched && nameMatched && !samePatient(byBed, byName)) {
            return new Attribution(false, null, CONFIDENCE_MEDIUM,
                    english ? "Bed and name uniquely match different active patients; attribution refused."
                            : "床号与姓名分别唯一匹配不同在院患者，拒绝归属。");
        }
        PatientRecord fallback = bedMatched ? byBed : (nameMatched ? byName : null);
        if (fallback != null) {
            String capped = CONFIDENCE_LOW.equals(normalizedConfidence) ? CONFIDENCE_LOW : CONFIDENCE_MEDIUM;
            return new Attribution(true, fallback, capped, "");
        }
        String reason;
        if (!patientId.isEmpty()) {
            reason = english
                    ? "patientId is invalid or not active, and bed/name has no unique active match."
                    : "patientId 无效或非在院患者，且床号/姓名无唯一在院匹配。";
        } else if (index.bedAmbiguous(mentionedBed) || index.nameAmbiguous(mentionedName)) {
            reason = english ? "Bed or name matches multiple active patients."
                    : "床号或姓名匹配到多名在院患者。";
        } else {
            reason = english ? "No reliable unique active-patient match; attribution refused."
                    : "无可靠唯一在院患者匹配，拒绝归属。";
        }
        return new Attribution(false, null, CONFIDENCE_MEDIUM, reason);
    }

    private static final class RosterIndex {
        final Map<String, Integer> idCounts = new HashMap<>();
        final Map<String, PatientRecord> byUniqueId = new HashMap<>();
        final Map<String, List<PatientRecord>> byBed = new HashMap<>();
        final Map<String, List<PatientRecord>> byName = new HashMap<>();

        RosterIndex(List<PatientRecord> patients) {
            for (PatientRecord patient : patients) {
                String id = safe(patient.id).trim();
                if (!id.isEmpty()) {
                    idCounts.put(id, idCounts.getOrDefault(id, 0) + 1);
                    byUniqueId.put(id, patient);
                }
                add(byBed, normalizeMatch(patient.bedNo), patient);
                add(byName, normalizeMatch(patient.name), patient);
            }
            for (Map.Entry<String, Integer> entry : idCounts.entrySet()) {
                if (entry.getValue() != 1) byUniqueId.remove(entry.getKey());
            }
        }

        private static void add(Map<String, List<PatientRecord>> map, String key, PatientRecord patient) {
            if (key.isEmpty()) return;
            List<PatientRecord> values = map.get(key);
            if (values == null) {
                values = new ArrayList<>();
                map.put(key, values);
            }
            values.add(patient);
        }

        PatientRecord uniqueMatch(Map<String, List<PatientRecord>> map, String value) {
            String key = normalizeMatch(value);
            if (key.isEmpty()) return null;
            List<PatientRecord> matches = map.get(key);
            return matches != null && matches.size() == 1 ? matches.get(0) : null;
        }

        boolean bedAmbiguous(String value) {
            List<PatientRecord> matches = byBed.get(normalizeMatch(value));
            return matches != null && matches.size() > 1;
        }

        boolean nameAmbiguous(String value) {
            List<PatientRecord> matches = byName.get(normalizeMatch(value));
            return matches != null && matches.size() > 1;
        }
    }

    private static Map<String, Object> parseRoot(String raw, boolean english) {
        if (raw == null || raw.trim().isEmpty()) {
            throw parseError(english, "Model output is empty.", "模型返回为空。");
        }
        String candidate = SimpleJson.extractJsonBlock(raw);
        if (candidate == null) {
            throw parseError(english, "No balanced JSON object was found.", "未找到成对的 JSON 对象。");
        }
        try {
            Map<String, Object> root = SimpleJson.asMap(SimpleJson.parse(candidate));
            if (root == null) {
                throw parseError(english, "Batch-round output must be a JSON object.", "批量查房结果必须是 JSON 对象。");
            }
            rejectUnknownKeys(root, english, "entries", "unmatchedSegments");
            return root;
        } catch (BatchRoundParseException e) {
            throw e;
        } catch (RuntimeException firstFailure) {
            Map<String, Object> recovered = recoverObjectFromProse(raw, english);
            if (recovered != null) return recovered;
            throw new BatchRoundParseException(
                    english ? "Malformed batch-round JSON: " + firstFailure.getMessage()
                            : "批量查房 JSON 格式错误：" + firstFailure.getMessage(), firstFailure);
        }
    }

    private static Map<String, Object> recoverObjectFromProse(String raw, boolean english) {
        for (int start = raw.indexOf('{'); start >= 0; start = raw.indexOf('{', start + 1)) {
            String block = balancedObjectAt(raw, start);
            if (block == null) continue;
            try {
                Map<String, Object> candidate = SimpleJson.asMap(SimpleJson.parse(block));
                if (candidate != null && candidate.containsKey("entries")
                        && candidate.containsKey("unmatchedSegments")) {
                    rejectUnknownKeys(candidate, english, "entries", "unmatchedSegments");
                    return candidate;
                }
            } catch (RuntimeException ignored) {
                // Continue scanning prose for the actual durable payload.
            }
        }
        return null;
    }

    private static String balancedObjectAt(String text, int start) {
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == '"') inString = false;
                continue;
            }
            if (c == '"') inString = true;
            else if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return text.substring(start, i + 1);
        }
        return null;
    }

    private static List<Object> requireArray(Map<String, Object> root, String key, boolean english) {
        Object value = root.get(key);
        List<Object> list = SimpleJson.asList(value);
        if (value == null || list == null) {
            throw parseError(english, "Missing or non-array field: " + key, "缺少数组字段：" + key);
        }
        return list;
    }

    private static Map<String, Object> requireObject(Object raw, String location, boolean english) {
        Map<String, Object> value = SimpleJson.asMap(raw);
        if (value == null) {
            throw parseError(english, location + " must be a JSON object.", location + " 必须是 JSON 对象。");
        }
        return value;
    }

    private static String optionalString(Map<String, Object> object, String key, boolean english) {
        if (!object.containsKey(key) || object.get(key) == null) return "";
        Object value = object.get(key);
        if (!(value instanceof String)) {
            throw parseError(english, key + " must be a string.", key + " 必须是字符串。");
        }
        return (String) value;
    }

    private static void rejectUnknownKeys(Map<String, Object> object, boolean english,
                                          String... allowedKeys) {
        java.util.Set<String> allowed = new java.util.HashSet<>();
        Collections.addAll(allowed, allowedKeys);
        for (String key : object.keySet()) {
            if (!allowed.contains(key)) {
                throw parseError(english, "Unsupported field in batch-round output: " + key,
                        "批量查房结果包含不支持的字段：" + key);
            }
        }
    }

    private static BatchRoundParseException parseError(boolean english, String en, String zh) {
        return new BatchRoundParseException(english ? en : zh);
    }

    private static String normalizeConfidence(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (CONFIDENCE_HIGH.equals(normalized)) return CONFIDENCE_HIGH;
        if (CONFIDENCE_LOW.equals(normalized)) return CONFIDENCE_LOW;
        return CONFIDENCE_MEDIUM;
    }

    private static List<PatientRecord> activePatients(List<PatientRecord> supplied) {
        if (supplied == null || supplied.isEmpty()) return Collections.emptyList();
        List<PatientRecord> result = new ArrayList<>();
        for (PatientRecord patient : supplied) {
            if (patient == null || patient.isDischarged()) continue;
            if (patient.status != null && !patient.status.isEmpty()
                    && !PatientRecord.STATUS_ADMITTED.equals(patient.status)) continue;
            result.add(patient);
        }
        return result;
    }

    private static boolean samePatient(PatientRecord first, PatientRecord second) {
        if (first == second) return true;
        return safe(first.id).trim().equals(safe(second.id).trim());
    }

    private static String normalizeMatch(String value) {
        if (value == null) return "";
        return value.trim().replaceAll("[\\s\\u3000]+", " ").toLowerCase(Locale.ROOT);
    }

    private static String safe(String value) { return value != null ? value : ""; }
    private static boolean isEnglish(String lang) {
        return lang != null && lang.trim().toLowerCase(Locale.ROOT).startsWith("en");
    }
}

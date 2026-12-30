package com.bletyper.app.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Inpatient/discharged patient record contract.
 * Pure Java contract with zero Android framework dependencies.
 */
public class PatientRecord {
    public static final String STATUS_ADMITTED = "在院";
    public static final String STATUS_DISCHARGED = "已出院";
    public static final String SEVERITY_STABLE = "STABLE";
    public static final String SEVERITY_SERIOUS = "SERIOUS";
    public static final String SEVERITY_CRITICAL = "CRITICAL";

    public String id;
    public String bedNo;
    public String name;
    public String gender;
    public String age;
    public String admNo;
    public String phone;
    public String diagnosis;
    public String templateId;
    public String status;
    public long createdAtMs;
    /**
     * Effective admission timestamp in epoch milliseconds. When this value is non-positive,
     * {@link #getEffectiveAdmissionAtMs()} falls back to {@link #createdAtMs}.
     */
    public long admissionAtMs;
    /** Discharge timestamp in epoch milliseconds; 0 means not discharged or legacy unknown. */
    public long dischargedAtMs;
    /** A/B/C/D inpatient case classification; blank means not yet classified. */
    public String caseType;
    /** STABLE, SERIOUS, or CRITICAL; legacy/default value is STABLE. */
    public String severityLevel;
    /** Whether this patient is pinned as "my patient" in reminder dashboards. */
    public boolean starred;
    /** Time of surgery/intervention, or 0 when none is recorded. */
    public long surgeryAtMs;
    /** Operation grade 0..4; values outside that range are clamped by the getter. */
    public int operationGrade;
    /** Most recent invasive-procedure event used by the 8-hour completion rule. */
    public long lastInvasiveOpAtMs;
    /** Most recent transfusion event used by the 24-48 hour outcome-evaluation rule. */
    public long lastTransfusionAtMs;
    /** Most recent resuscitation event used by the 6-hour completion rule. */
    public long lastRescueAtMs;
    /** Whether the patient/family history narrator confirmation has been signed. */
    public boolean historyConfirmSigned;
    public List<ClinicalDoc> records;
    public String draftText;
    /**
     * Drafts keyed by normalized document type. This is deliberately independent from the
     * legacy {@link #draftText} field so older callers keep their original single-draft behavior.
     */
    public Map<String, String> docTypeDrafts;
    /** Explicit record-time millis keyed by normalized document type; absence means unset. */
    public Map<String, Long> docTypeDraftRecordTimeMillis;
    /** Backfill flags keyed by normalized document type so draft metadata never crosses doc types. */
    public Map<String, Boolean> docTypeDraftBackfill;

    public PatientRecord() {
        this.id = "";
        this.bedNo = "";
        this.name = "";
        this.gender = "";
        this.age = "";
        this.admNo = "";
        this.phone = "";
        this.diagnosis = "";
        this.templateId = "";
        this.status = STATUS_ADMITTED;
        this.createdAtMs = 0L;
        this.admissionAtMs = 0L;
        this.dischargedAtMs = 0L;
        this.caseType = "";
        this.severityLevel = SEVERITY_STABLE;
        this.starred = false;
        this.surgeryAtMs = 0L;
        this.operationGrade = 0;
        this.lastInvasiveOpAtMs = 0L;
        this.lastTransfusionAtMs = 0L;
        this.lastRescueAtMs = 0L;
        this.historyConfirmSigned = false;
        this.records = new ArrayList<>();
        this.draftText = "";
        this.docTypeDrafts = new LinkedHashMap<>();
        this.docTypeDraftRecordTimeMillis = new LinkedHashMap<>();
        this.docTypeDraftBackfill = new LinkedHashMap<>();
    }

    /** Returns the isolated draft for {@code docType}, or an empty string for a missing/blank key. */
    public String getDraftForDocType(String docType) {
        String key = normalizeDocType(docType);
        if (key.isEmpty()) {
            return "";
        }
        if (this.docTypeDrafts == null) {
            this.docTypeDrafts = new LinkedHashMap<>();
        }
        String value = this.docTypeDrafts.get(key);
        return value != null ? value : "";
    }

    /** Stores a draft only under {@code docType}; blank document types are ignored. */
    public void setDraftForDocType(String docType, String draft) {
        String key = normalizeDocType(docType);
        if (key.isEmpty()) {
            return;
        }
        if (this.docTypeDrafts == null) {
            this.docTypeDrafts = new LinkedHashMap<>();
        }
        this.docTypeDrafts.put(key, draft != null ? draft : "");
    }

    /** Removes only the draft associated with {@code docType}; other drafts stay untouched. */
    public void clearDraftForDocType(String docType) {
        String key = normalizeDocType(docType);
        if (key.isEmpty()) {
            return;
        }
        if (this.docTypeDrafts != null) {
            this.docTypeDrafts.remove(key);
        }
        if (this.docTypeDraftRecordTimeMillis != null) {
            this.docTypeDraftRecordTimeMillis.remove(key);
        }
        if (this.docTypeDraftBackfill != null) {
            this.docTypeDraftBackfill.remove(key);
        }
    }

    /** Stores the selected record time alongside the draft for this document type only. */
    public void setDraftRecordTime(String docType, long recordTimeMillis) {
        String key = normalizeDocType(docType);
        if (key.isEmpty()) return;
        if (this.docTypeDraftRecordTimeMillis == null) {
            this.docTypeDraftRecordTimeMillis = new LinkedHashMap<>();
        }
        if (recordTimeMillis > 0L) {
            this.docTypeDraftRecordTimeMillis.put(key, recordTimeMillis);
        } else {
            this.docTypeDraftRecordTimeMillis.remove(key);
        }
    }

    /** Stores a canonical record-time string for this draft; invalid text is ignored. */
    public boolean setDraftRecordTime(String docType, String recordTime) {
        long parsed = RecordTimeValidator.parse(recordTime);
        if (parsed <= 0L) return false;
        setDraftRecordTime(docType, parsed);
        return true;
    }

    public long getDraftRecordTimeMillis(String docType) {
        String key = normalizeDocType(docType);
        if (key.isEmpty() || this.docTypeDraftRecordTimeMillis == null) return 0L;
        Long value = this.docTypeDraftRecordTimeMillis.get(key);
        return value != null ? Math.max(0L, value) : 0L;
    }

    public String getDraftRecordTime(String docType) {
        return RecordTimeValidator.format(getDraftRecordTimeMillis(docType));
    }

    public void setDraftBackfill(String docType, boolean isBackfill) {
        String key = normalizeDocType(docType);
        if (key.isEmpty()) return;
        if (this.docTypeDraftBackfill == null) {
            this.docTypeDraftBackfill = new LinkedHashMap<>();
        }
        if (isBackfill) {
            this.docTypeDraftBackfill.put(key, Boolean.TRUE);
        } else {
            this.docTypeDraftBackfill.remove(key);
        }
    }

    public boolean isDraftBackfill(String docType) {
        String key = normalizeDocType(docType);
        if (key.isEmpty() || this.docTypeDraftBackfill == null) return false;
        return Boolean.TRUE.equals(this.docTypeDraftBackfill.get(key));
    }

    public boolean getDraftBackfill(String docType) {
        return isDraftBackfill(docType);
    }

    public void setStarred(boolean starred) {
        this.starred = starred;
    }

    public boolean isStarred() {
        return this.starred;
    }

    /**
     * Normalizes a document type for draft-map lookup without inventing or aliasing a type.
     * Leading/trailing and embedded Unicode whitespace is removed.
     */
    public static String normalizeDocType(String docType) {
        if (docType == null) {
            return "";
        }
        StringBuilder normalized = new StringBuilder(docType.length());
        boolean pendingSpace = false;
        for (int i = 0; i < docType.length(); i++) {
            char c = docType.charAt(i);
            if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
                if (normalized.length() > 0) {
                    pendingSpace = true;
                }
                continue;
            }
            if (pendingSpace && needsWordBoundary(normalized.charAt(normalized.length() - 1), c)) {
                normalized.append(' ');
            }
            pendingSpace = false;
            normalized.append(c);
        }
        return normalized.toString();
    }

    private static boolean needsWordBoundary(char previous, char current) {
        boolean previousWord = Character.isLetterOrDigit(previous);
        boolean currentWord = Character.isLetterOrDigit(current);
        return previousWord && currentWord && (previous < 128 || current < 128);
    }

    public boolean isDischarged() {
        return STATUS_DISCHARGED.equals(this.status);
    }

    /** Returns the normalized A/B/C/D case type, or an empty string for an unset/invalid value. */
    public String getCaseType() {
        return normalizeCaseType(this.caseType);
    }

    public void setCaseType(String value) {
        this.caseType = normalizeCaseType(value);
    }

    public static String normalizeCaseType(String value) {
        String normalized = value == null ? "" : value.trim().toUpperCase(java.util.Locale.ROOT);
        return "A".equals(normalized) || "B".equals(normalized)
                || "C".equals(normalized) || "D".equals(normalized) ? normalized : "";
    }

    /** Returns a safe severity value; unknown or null input falls back to STABLE. */
    public String getSeverityLevel() {
        return normalizeSeverityLevel(this.severityLevel);
    }

    public void setSeverityLevel(String value) {
        this.severityLevel = normalizeSeverityLevel(value);
    }

    public static String normalizeSeverityLevel(String value) {
        String normalized = value == null ? "" : value.trim().toUpperCase(java.util.Locale.ROOT);
        if (SEVERITY_SERIOUS.equals(normalized)) return SEVERITY_SERIOUS;
        if (SEVERITY_CRITICAL.equals(normalized)) return SEVERITY_CRITICAL;
        return SEVERITY_STABLE;
    }

    /** Admission time, falling back to legacy creation time when no explicit admission was stored. */
    public long getEffectiveAdmissionAtMs() {
        return this.admissionAtMs > 0L ? this.admissionAtMs : Math.max(0L, this.createdAtMs);
    }

    public long getEffectiveAdmissionTimeMs() {
        return getEffectiveAdmissionAtMs();
    }

    public long getSurgeryAtMs() {
        return Math.max(0L, this.surgeryAtMs);
    }

    /** Returns the operation grade clamped to the valid 0..4 range. */
    public int getOperationGrade() {
        return Math.max(0, Math.min(4, this.operationGrade));
    }

    public void setOperationGrade(int value) {
        this.operationGrade = Math.max(0, Math.min(4, value));
    }

    public long getLastInvasiveOpAtMs() {
        return Math.max(0L, this.lastInvasiveOpAtMs);
    }

    public long getLastTransfusionAtMs() {
        return Math.max(0L, this.lastTransfusionAtMs);
    }

    public long getLastRescueAtMs() {
        return Math.max(0L, this.lastRescueAtMs);
    }

    public boolean isHistoryConfirmSigned() {
        return this.historyConfirmSigned;
    }

    public void setHistoryConfirmSigned(boolean value) {
        this.historyConfirmSigned = value;
    }

    public int countRecordPendingYellow() {
        if (this.records == null || this.records.isEmpty()) {
            return 0;
        }
        int total = 0;
        for (ClinicalDoc doc : this.records) {
            if (doc != null) {
                total += YellowMarkEngine.countPending(doc.content);
            }
        }
        return total;
    }

    public int countDraftPendingYellow() {
        int total = YellowMarkEngine.countPending(this.draftText);
        if (this.docTypeDrafts != null && !this.docTypeDrafts.isEmpty()) {
            for (String draft : this.docTypeDrafts.values()) {
                if (draft != null && !draft.isEmpty()) {
                    total += YellowMarkEngine.countPending(draft);
                }
            }
        }
        return total;
    }

    public int totalPendingYellowCount() {
        return countRecordPendingYellow() + countDraftPendingYellow();
    }

    public boolean hasPendingYellow() {
        return totalPendingYellowCount() > 0;
    }

    public String displayLabel() {
        StringBuilder sb = new StringBuilder();
        if (bedNo != null && !bedNo.isEmpty()) {
            sb.append(bedNo).append(" ");
        }
        sb.append(name != null && !name.isEmpty() ? name : "未命名患者");
        boolean hasGender = gender != null && !gender.isEmpty();
        boolean hasAge = age != null && !age.isEmpty();
        if (hasGender || hasAge) {
            sb.append("（");
            if (hasGender) {
                sb.append(gender);
            }
            if (hasGender && hasAge) {
                sb.append(" ");
            }
            if (hasAge) {
                sb.append(age);
            }
            sb.append("）");
        }
        return sb.toString();
    }
}

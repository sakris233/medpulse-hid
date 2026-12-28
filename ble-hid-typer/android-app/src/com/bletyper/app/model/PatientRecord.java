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
    /** Discharge timestamp in epoch milliseconds; 0 means not discharged or legacy unknown. */
    public long dischargedAtMs;
    public List<ClinicalDoc> records;
    public String draftText;
    /**
     * Drafts keyed by normalized document type. This is deliberately independent from the
     * legacy {@link #draftText} field so older callers keep their original single-draft behavior.
     */
    public Map<String, String> docTypeDrafts;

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
        this.dischargedAtMs = 0L;
        this.records = new ArrayList<>();
        this.draftText = "";
        this.docTypeDrafts = new LinkedHashMap<>();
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

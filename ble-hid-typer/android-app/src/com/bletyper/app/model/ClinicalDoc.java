package com.bletyper.app.model;

/**
 * Single clinical document belonging to a patient record.
 * Pure Java contract with zero Android framework dependencies.
 */
public class ClinicalDoc {
    public String id;
    public String docType;
    public String title;
    public String content;
    public long createdAtMs;
    public long updatedAtMs;
    public int pendingYellowCount;
    /** Backward-compatible metadata carried from the original PatientStore document list. */
    public String date;
    public String time;
    public String legacyType;

    public ClinicalDoc() {
        this.id = "";
        this.docType = "";
        this.title = "";
        this.content = "";
        this.createdAtMs = 0L;
        this.updatedAtMs = 0L;
        this.pendingYellowCount = 0;
        this.date = "";
        this.time = "";
        this.legacyType = "";
    }

    public ClinicalDoc(
            String id,
            String docType,
            String title,
            String content,
            long createdAtMs,
            long updatedAtMs,
            int pendingYellowCount) {
        this.id = id != null ? id : "";
        this.docType = docType != null ? docType : "";
        this.title = title != null ? title : "";
        this.content = content != null ? content : "";
        this.createdAtMs = createdAtMs;
        this.updatedAtMs = updatedAtMs;
        this.pendingYellowCount = Math.max(0, pendingYellowCount);
        this.date = "";
        this.time = "";
        this.legacyType = "";
    }

    /**
     * Recomputes {@link #pendingYellowCount} from {@link #content} via {@link YellowMarkEngine}.
     */
    public int refreshPendingYellowCount() {
        this.pendingYellowCount = YellowMarkEngine.countPending(this.content);
        return this.pendingYellowCount;
    }

    public boolean hasPendingYellow() {
        return this.pendingYellowCount > 0;
    }
}

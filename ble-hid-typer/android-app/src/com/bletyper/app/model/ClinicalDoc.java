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
    /** Explicit clinical record time in canonical {@code YYYY-MM-DD HH:mm} form; blank for legacy rows. */
    public String recordTime;
    /** Explicit clinical record time in epoch milliseconds; 0 means derive from {@link #recordTime} or legacy clocks. */
    public long recordTimeMillis;
    /** True when the clinician marked this document as a backfilled historical record. */
    public boolean isBackfill;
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
        this.recordTime = "";
        this.recordTimeMillis = 0L;
        this.isBackfill = false;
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
        this.recordTime = "";
        this.recordTimeMillis = 0L;
        this.isBackfill = false;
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

    /** Stores the explicit selected clinical time and synchronizes its canonical display label. */
    public void setRecordTime(long recordTimeMillis) {
        if (recordTimeMillis > 0L) {
            this.recordTimeMillis = recordTimeMillis;
            this.recordTime = RecordTimeValidator.format(recordTimeMillis);
        } else {
            this.recordTimeMillis = 0L;
            this.recordTime = "";
        }
    }

    /** Stores an explicitly selected canonical time. Invalid non-blank text is retained for validation feedback. */
    public void setRecordTime(String recordTime) {
        String value = recordTime == null ? "" : recordTime.trim();
        long parsed = RecordTimeValidator.parse(value);
        if (parsed > 0L) {
            this.recordTimeMillis = parsed;
            this.recordTime = RecordTimeValidator.format(parsed);
        } else {
            this.recordTimeMillis = 0L;
            this.recordTime = value;
        }
    }

    public boolean hasExplicitRecordTime() {
        return this.recordTimeMillis > 0L || (this.recordTime != null && !this.recordTime.trim().isEmpty());
    }

    /** Resolves the explicit clinical time, falling back losslessly to original creation/archive time. */
    public long getRecordTimeMillis() {
        if (this.recordTimeMillis > 0L) return this.recordTimeMillis;
        long parsed = RecordTimeValidator.parse(this.recordTime);
        if (parsed > 0L) return parsed;
        if (this.createdAtMs > 0L) return this.createdAtMs;
        return Math.max(0L, this.updatedAtMs);
    }

    public long getEffectiveRecordTimeMillis() {
        return getRecordTimeMillis();
    }

    /** Canonical record time, including the legacy creation/archive fallback for old JSON rows. */
    public String getRecordTime() {
        long effective = getEffectiveRecordTimeMillis();
        return effective > 0L ? RecordTimeValidator.format(effective) : "";
    }

    public void setBackfill(boolean isBackfill) {
        this.isBackfill = isBackfill;
    }

    public boolean isBackfill() {
        return this.isBackfill;
    }
}

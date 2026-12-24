package com.bletyper.app.store;

import com.bletyper.app.model.ClinicalDoc;
import com.bletyper.app.model.PatientRecord;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure Java discharge lifecycle and retention policy. Expired discharged patients are removed
 * together with their document lists and draft text.
 */
public final class DischargePurgePolicy {
    public static final long RETENTION_MS = 14L * 24L * 60L * 60L * 1000L;
    public static final long DAY_MS = 24L * 60L * 60L * 1000L;
    public static final int RETENTION_DAYS = 14;

    private DischargePurgePolicy() {
    }

    /** Result of one migration/retention scan. */
    public static final class PurgeResult {
        public final int deletedCount;
        public final List<String> deletedIds;
        public final int migratedLegacyCount;
        /** True when the caller must persist migrated timestamps or deleted patients. */
        public final boolean dirty;

        public PurgeResult(List<String> deletedIds, int migratedLegacyCount) {
            this.deletedIds = Collections.unmodifiableList(new ArrayList<>(deletedIds));
            this.deletedCount = deletedIds.size();
            this.migratedLegacyCount = migratedLegacyCount;
            this.dirty = this.deletedCount > 0 || migratedLegacyCount > 0;
        }

        public int getDeletedCount() {
            return deletedCount;
        }

        public List<String> getDeletedIds() {
            return deletedIds;
        }

        public int getMigratedLegacyCount() {
            return migratedLegacyCount;
        }

        public boolean isDirty() {
            return dirty;
        }

        public boolean hasChanges() {
            return dirty;
        }
    }

    /**
     * Marks a patient discharged using the exact supplied epoch-millisecond timestamp.
     *
     * @return true when the patient was updated
     */
    public static boolean dischargePatient(PatientRecord patient, long nowMs) {
        if (patient == null) {
            return false;
        }
        patient.status = PatientRecord.STATUS_DISCHARGED;
        patient.dischargedAtMs = nowMs;
        return true;
    }

    /** Restores a patient to the admitted list and clears the discharge timestamp. */
    public static boolean recallPatient(PatientRecord patient) {
        if (patient == null) {
            return false;
        }
        patient.status = PatientRecord.STATUS_ADMITTED;
        patient.dischargedAtMs = 0L;
        return true;
    }

    /**
     * Whole days remaining before purge, rounded up. The result is clamped to 0..14; admitted
     * patients return -1.
     */
    public static int remainingDays(PatientRecord patient, long nowMs) {
        if (!isDischarged(patient)) {
            return -1;
        }
        long dischargedAt = patient.dischargedAtMs;
        if (dischargedAt <= 0L) {
            // A legacy timestamp has not been migrated yet; it has the full retention window.
            return RETENTION_DAYS;
        }
        if (dischargedAt <= nowMs) {
            long elapsed = nowMs - dischargedAt;
            if (elapsed >= RETENTION_MS) {
                return 0;
            }
            long remaining = RETENTION_MS - elapsed;
            return (int) Math.min(RETENTION_DAYS, Math.max(1L, (remaining + DAY_MS - 1L) / DAY_MS));
        }
        // Any future discharge timestamp still has the full retention period after discharge.
        return RETENTION_DAYS;
    }

    public static boolean isExpired(PatientRecord patient, long nowMs) {
        if (!isDischarged(patient) || patient.dischargedAtMs <= 0L) {
            return false;
        }
        return patient.dischargedAtMs <= nowMs && nowMs - patient.dischargedAtMs >= RETENTION_MS;
    }

    public static long retentionDeadlineMs(PatientRecord patient) {
        if (!isDischarged(patient) || patient.dischargedAtMs <= 0L) {
            return -1L;
        }
        long ts = patient.dischargedAtMs;
        if (ts > Long.MAX_VALUE - RETENTION_MS) {
            return Long.MAX_VALUE;
        }
        return ts + RETENTION_MS;
    }

    /**
     * Migrates legacy discharged records with a non-positive timestamp to {@code nowMs}. This
     * operation never deletes a patient, including a record that has just been migrated.
     */
    public static int migrateLegacyDischargedTimestamps(List<PatientRecord> patients, long nowMs) {
        if (patients == null || patients.isEmpty()) {
            return 0;
        }
        int migrated = 0;
        for (PatientRecord patient : patients) {
            if (isDischarged(patient) && patient.dischargedAtMs <= 0L) {
                patient.dischargedAtMs = nowMs;
                migrated++;
            }
        }
        return migrated;
    }

    /**
     * Migrates legacy timestamps first and then removes patients whose discharge age is at least
     * {@link #RETENTION_MS}. The patient's documents and draft are cleared before list removal.
     */
    public static PurgeResult scanAndPurge(List<PatientRecord> patients, long nowMs) {
        if (patients == null) {
            return new PurgeResult(Collections.emptyList(), 0);
        }
        int migrated = migrateLegacyDischargedTimestamps(patients, nowMs);
        List<String> deletedIds = new ArrayList<>();
        for (int i = patients.size() - 1; i >= 0; i--) {
            PatientRecord patient = patients.get(i);
            if (patient == null || !isExpired(patient, nowMs)) {
                continue;
            }
            deletedIds.add(patient.id);
            if (patient.records != null) {
                for (ClinicalDoc doc : patient.records) {
                    if (doc != null) {
                        doc.content = "";
                    }
                }
                patient.records.clear();
            }
            patient.draftText = "";
            patients.remove(i);
        }
        // Reverse so deleted IDs follow the original patient list order.
        Collections.reverse(deletedIds);
        return new PurgeResult(deletedIds, migrated);
    }

    /** Alias for {@link #scanAndPurge(List, long)}. */
    public static PurgeResult purgeExpired(List<PatientRecord> patients, long nowMs) {
        return scanAndPurge(patients, nowMs);
    }

    /** Alias for {@link #scanAndPurge(List, long)}. */
    public static PurgeResult scan(List<PatientRecord> patients, long nowMs) {
        return scanAndPurge(patients, nowMs);
    }

    public static int countExpired(List<PatientRecord> patients, long nowMs) {
        if (patients == null || patients.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (PatientRecord patient : patients) {
            if (isExpired(patient, nowMs)) count++;
        }
        return count;
    }

    public static List<String> expiredPatientIds(List<PatientRecord> patients, long nowMs) {
        if (patients == null || patients.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> ids = new ArrayList<>();
        for (PatientRecord patient : patients) {
            if (isExpired(patient, nowMs)) ids.add(patient.id);
        }
        return Collections.unmodifiableList(ids);
    }

    private static boolean isDischarged(PatientRecord patient) {
        return patient != null
                && (PatientRecord.STATUS_DISCHARGED.equals(patient.status) || patient.isDischarged());
    }
}

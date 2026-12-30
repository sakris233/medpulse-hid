package com.bletyper.app.model;

import com.bletyper.app.model.ClinicalReminderEngine.ReminderItem;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Immutable per-patient aggregate for Wave 2 reminder dashboards.
 *
 * <p>{@link #pendingItems} contains the complete patient-specific reminder list in display order:
 * veto-red items first, then amber quality-control items, each ordered from most urgent to least
 * urgent. {@link #mostUrgentItem} is the first row or {@code null} when the patient is cleared.</p>
 */
public final class PatientReminderSummary {
    public enum HighestSeverity {
        RED,
        YELLOW,
        NONE
    }

    public final String patientId;
    public final String bed;
    public final String name;
    public final boolean starred;
    public final int redCount;
    public final int yellowCount;
    public final int totalPendingCount;
    public final HighestSeverity highestSeverity;
    public final ReminderItem mostUrgentItem;
    public final List<ReminderItem> pendingItems;

    /** Additional patient attributes needed by the built-in filters without a second lookup. */
    public final boolean admittedToday;
    public final boolean critical;
    public final boolean discharged;
    public final long admissionAtMs;

    PatientReminderSummary(PatientRecord patient, List<ReminderItem> items,
                           boolean admittedToday) {
        this.patientId = patient.id != null ? patient.id : "";
        this.bed = patient.bedNo != null ? patient.bedNo : "";
        this.name = patient.name != null ? patient.name : "";
        this.starred = patient.isStarred();
        this.pendingItems = Collections.unmodifiableList(new ArrayList<>(items));
        int red = 0;
        int yellow = 0;
        for (ReminderItem item : items) {
            if (item.severity == ClinicalReminderEngine.Severity.VETO_RED) red++;
            else if (item.severity == ClinicalReminderEngine.Severity.QC_AMBER) yellow++;
        }
        this.redCount = red;
        this.yellowCount = yellow;
        this.totalPendingCount = red + yellow;
        this.highestSeverity = red > 0 ? HighestSeverity.RED
                : (yellow > 0 ? HighestSeverity.YELLOW : HighestSeverity.NONE);
        this.mostUrgentItem = items.isEmpty() ? null : items.get(0);
        this.admittedToday = admittedToday;
        String level = patient.getSeverityLevel();
        this.critical = PatientRecord.SEVERITY_SERIOUS.equals(level)
                || PatientRecord.SEVERITY_CRITICAL.equals(level);
        this.discharged = patient.isDischarged();
        this.admissionAtMs = patient.getEffectiveAdmissionAtMs();
    }

    public String getPatientId() { return patientId; }
    public String getBed() { return bed; }
    public String getBedNo() { return bed; }
    public String getName() { return name; }
    public boolean isStarred() { return starred; }
    public boolean getStarred() { return starred; }
    public int getRedCount() { return redCount; }
    public int getYellowCount() { return yellowCount; }
    public int getTotalPendingCount() { return totalPendingCount; }
    public HighestSeverity getHighestSeverity() { return highestSeverity; }
    public ReminderItem getMostUrgentItem() { return mostUrgentItem; }
    public List<ReminderItem> getPendingItems() { return pendingItems; }
    public boolean isAdmittedToday() { return admittedToday; }
    public boolean isCritical() { return critical; }
    public boolean isDischarged() { return discharged; }
    public long getAdmissionAtMs() { return admissionAtMs; }
}

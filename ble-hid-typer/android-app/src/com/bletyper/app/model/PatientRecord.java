package com.bletyper.app.model;

import java.util.ArrayList;
import java.util.List;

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
            if (doc != null && doc.pendingYellowCount > 0) {
                total += doc.pendingYellowCount;
            }
        }
        return total;
    }

    public int countDraftPendingYellow() {
        return YellowMarkEngine.countPending(this.draftText);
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

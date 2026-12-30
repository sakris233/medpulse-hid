package com.bletyper.app.model;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java deadline and quality-control reminder engine. All methods accept an injected
 * {@code nowMs}, perform no I/O, and return reminders in a deterministic per-patient rule order.
 *
 * <p>A saved document counts as confirmed only when its content is non-blank and contains no
 * unresolved {@code {{待核:...}}} or {@code {{VERIFY:...}}} markers. Matching uses confirmed
 * {@link ClinicalDoc} entries by catalog ID or any supported Chinese/English/legacy title. For
 * recurring rules, the latest relevant confirmed document timestamp is the anchor.</p>
 */
public final class ClinicalReminderEngine {
    public static final long HOUR_MS = 3_600_000L;
    public static final long FIRST_COURSE_HOURS = 8L;
    public static final long ADMISSION_RECORD_HOURS = 24L;
    public static final long RESCUE_RECORD_HOURS = 6L;
    public static final long INVASIVE_RECORD_HOURS = 8L;
    public static final long SURGERY_RECORD_HOURS = 24L;
    public static final long DISCHARGE_RECORD_HOURS = 24L;
    public static final long HISTORY_CONFIRM_HOURS = 48L;
    public static final long STAGE_SUMMARY_HOURS = 720L;
    public static final long TRANSFUSION_EVALUATION_HOURS = 24L;
    public static final long TRANSFUSION_OVERDUE_HOURS = 48L;

    public enum Severity {
        VETO_RED,
        QC_AMBER
    }

    /** Dashboard filters shared by the core query helper and Wave 2 controls. */
    public enum PatientFilter {
        ALL,
        PENDING,
        TODAY_ADMITTED,
        CRITICAL,
        DISCHARGED
    }

    public enum SortOrder {
        URGENCY,
        BED
    }

    public static final SortOrder SORT_URGENCY = SortOrder.URGENCY;
    public static final SortOrder SORT_BED = SortOrder.BED;

    /** Immutable reminder row suitable for a dashboard, notification, or catalog deep link. */
    public static final class ReminderItem {
        public final String patientId;
        public final String patientLabel;
        public final String ruleId;
        public final Severity severity;
        public final boolean overdue;
        /** Positive hours until the deadline; zero at the boundary; negative hours when overdue. */
        public final double remainingHours;
        public final String titleZh;
        public final String titleEn;
        public final String detailZh;
        public final String detailEn;
        public final String targetDocTypeId;

        private ReminderItem(PatientRecord patient, String ruleId, Severity severity,
                             long nowMs, long dueAtMs, String titleZh, String titleEn,
                             String detailZh, String detailEn, String targetDocTypeId) {
            this.patientId = patient.id != null ? patient.id : "";
            this.patientLabel = patient.displayLabel();
            this.ruleId = ruleId;
            this.severity = severity;
            this.overdue = nowMs > dueAtMs;
            this.remainingHours = (dueAtMs - nowMs) / (double) HOUR_MS;
            this.titleZh = titleZh;
            this.titleEn = titleEn;
            this.detailZh = detailZh;
            this.detailEn = detailEn;
            this.targetDocTypeId = targetDocTypeId;
        }

        public String getPatientId() { return patientId; }
        public String getPatientLabel() { return patientLabel; }
        public String getRuleId() { return ruleId; }
        public Severity getSeverity() { return severity; }
        public boolean isOverdue() { return overdue; }
        public boolean getOverdue() { return overdue; }
        public double getRemainingHours() { return remainingHours; }
        public String getTitleZh() { return titleZh; }
        public String getTitleEn() { return titleEn; }
        public String getDetailZh() { return detailZh; }
        public String getDetailEn() { return detailEn; }
        public String getTargetDocTypeId() { return targetDocTypeId; }

        @Override
        public String toString() {
            return "ReminderItem{patientId='" + patientId + "', ruleId='" + ruleId
                    + "', severity=" + severity + ", overdue=" + overdue
                    + ", remainingHours=" + remainingHours + ", targetDocTypeId='" + targetDocTypeId + "'}";
        }
    }

    private static final class Evidence {
        final String docTypeId;
        final long timestampMs;

        Evidence(String docTypeId, long timestampMs) {
            this.docTypeId = docTypeId;
            this.timestampMs = timestampMs;
        }
    }

    private ClinicalReminderEngine() {
    }

    /** Evaluates one patient at an injected epoch-millisecond time. */
    public static List<ReminderItem> evaluate(PatientRecord patient, long nowMs) {
        if (patient == null) return Collections.emptyList();
        List<Evidence> evidence = confirmedEvidence(patient, nowMs);
        List<ReminderItem> out = new ArrayList<>();
        long admission = patient.getEffectiveAdmissionAtMs();

        // VETO_RED: admission core deadlines.
        if (admission > 0L && admission <= nowMs) {
            if (!completedAtOrAfter(evidence, "first_course", admission)) {
                add(out, patient, "FIRST_COURSE_8H", Severity.VETO_RED, nowMs,
                        admission + hours(FIRST_COURSE_HOURS), "首次病程记录", "Initial Progress Note",
                        "入院后8小时内完成首次病程记录，须综合病例特点、诊断依据、鉴别诊断、分型及诊疗计划。",
                        "Complete the initial progress note within 8 hours of admission with synthesized reasoning, differentials, classification, and a plan.",
                        "first_course");
            }
            if (!completedAtOrAfter(evidence, "admission_record", admission)) {
                add(out, patient, "ADMISSION_RECORD_24H", Severity.VETO_RED, nowMs,
                        admission + hours(ADMISSION_RECORD_HOURS), "入院记录", "Admission Note",
                        "入院后24小时内完成入院记录。",
                        "Complete the admission note within 24 hours of admission.",
                        "admission_record");
            }
        }

        long rescueAt = patient.getLastRescueAtMs();
        if (rescueAt > 0L && rescueAt <= nowMs
                && !completedAtOrAfter(evidence, "rescue_cpr_note", rescueAt)) {
            add(out, patient, "RESCUE_RECORD_6H", Severity.VETO_RED, nowMs,
                    rescueAt + hours(RESCUE_RECORD_HOURS), "抢救记录", "Resuscitation Record",
                    "抢救结束后6小时内据实补记，时间精确到分钟并记载参加人员姓名及职称。",
                    "Document resuscitation factually within 6 hours, with minute-precision times and participants' names and titles.",
                    "rescue_cpr_note");
        }

        long invasiveAt = patient.getLastInvasiveOpAtMs();
        if (invasiveAt > 0L && invasiveAt <= nowMs
                && !completedAtOrAfter(evidence, "invasive_procedure_note", invasiveAt)) {
            add(out, patient, "INVASIVE_PROCEDURE_8H", Severity.VETO_RED, nowMs,
                    invasiveAt + hours(INVASIVE_RECORD_HOURS), "有创操作记录", "Invasive Procedure Note",
                    "有创操作后8小时内记录指征、名称与时间、步骤、结果、患者情况、不良反应及术后告知。",
                    "Complete the invasive-procedure note within 8 hours with indication, timing, steps, outcome, condition, adverse events, and disclosure.",
                    "invasive_procedure_note");
        }

        long surgeryAt = patient.getSurgeryAtMs();
        int grade = patient.getOperationGrade();
        if (surgeryAt > 0L && grade >= 2) {
            boolean completedBeforeSurgery = completedBefore(evidence, "preop_discussion", surgeryAt);
            if (!completedBeforeSurgery) {
                boolean gradeFour = grade >= 4;
                add(out, patient, gradeFour ? "PREOP_MDT_GRADE4_BEFORE_SURGERY" : "PREOP_DISCUSSION_BEFORE_SURGERY",
                        Severity.VETO_RED, nowMs, surgeryAt,
                        gradeFour ? "术前讨论（四级MDT红线）" : "术前讨论",
                        gradeFour ? "Preoperative Discussion (Grade-4 MDT Redline)" : "Preoperative Discussion",
                        gradeFour
                                ? "四级手术必须在术前完成明确的四级MDT讨论记录；红线目标为术前讨论与四级MDT记录。"
                                : "二级及以上手术须在术前完成术前讨论记录。",
                        gradeFour
                                ? "Grade-4 surgery requires an explicit four-level MDT preoperative discussion before surgery; target the preoperative discussion and grade-4 MDT record."
                                : "Grade 2 or higher surgery requires a completed preoperative discussion before surgery.",
                        "preop_discussion");
            }
        }

        if (surgeryAt > 0L) {
            long surgeryDue = surgeryAt + hours(SURGERY_RECORD_HOURS);
            if (!completedAtOrAfterOrUnknown(evidence, "operation_note", surgeryAt, nowMs)) {
                add(out, patient, "OPERATION_RECORD_24H", Severity.VETO_RED, nowMs, surgeryDue,
                        "手术与介入治疗记录", "Operative & Interventional Note",
                        "术后24小时内完成手术或介入记录，核对术式、部位、器械参数及出血输血量。",
                        "Complete the operative/interventional note within 24 hours, verifying procedure, site, device parameters, blood loss, and transfusion volume.",
                        "operation_note");
            }
            if (!completedAtOrAfterOrUnknown(evidence, "postop_first_course", surgeryAt, nowMs)) {
                add(out, patient, "SURGEON_PREPOSTOP_24H", Severity.VETO_RED, nowMs, surgeryDue,
                        "术后首次病程与术者24小时查房", "Post-op First Note & Surgeon 24h Rounds",
                        "术后立即记录首次病程，并在24小时内完成术者术前、术后查房要素；仅手术记录不能清除本项。",
                        "Document the immediate post-op note and surgeon preop/postop round elements within 24 hours; an operative note alone cannot clear this item.",
                        "postop_first_course");
            }
        }

        long dischargedAt = patient.dischargedAtMs;
        if (dischargedAt > 0L && dischargedAt <= nowMs
                && !completedAtOrAfter(evidence, "discharge_record", dischargedAt)
                && !completedAtOrAfter(evidence, "death_record_discussion", dischargedAt)) {
            add(out, patient, "DISCHARGE_OR_DEATH_24H", Severity.VETO_RED, nowMs,
                    dischargedAt + hours(DISCHARGE_RECORD_HOURS), "出院记录或死亡记录", "Discharge or Death Record",
                    "出院后24小时内完成出院记录；死亡病例应完成死亡记录，二者之一为有效完成凭证。",
                        "Complete the discharge summary within 24 hours after discharge, or the death note for a death; either document is valid evidence.",
                        "discharge_record");
        }

        // QC_AMBER: documentation quality and recurring duties.
        if (admission > 0L && admission <= nowMs && !patient.isHistoryConfirmSigned()) {
            add(out, patient, "HISTORY_CONFIRMATION_48H", Severity.QC_AMBER, nowMs,
                    admission + hours(HISTORY_CONFIRM_HOURS), "病史叙述确认/签名", "History Narrator Confirmation",
                    "入院后48小时内完成病史叙述者确认或签名。",
                    "Obtain the history narrator's confirmation or signature within 48 hours of admission.",
                    "admission_record");
        }

        if (admission > 0L && admission <= nowMs) {
            long seniorDue = admission + hours("D".equals(patient.getCaseType()) ? 12L : 48L);
            if (!completedAtOrAfter(evidence, "senior_rounds", admission)) {
                boolean typeD = "D".equals(patient.getCaseType());
                add(out, patient, "FIRST_SENIOR_ROUND", Severity.QC_AMBER, nowMs, seniorDue,
                        typeD ? "首次上级医师查房（D型12小时）" : "首次上级医师查房",
                        typeD ? "First Senior Round (Type D: 12 Hours)" : "First Senior Round",
                        typeD ? "D型病例须在入院后12小时内完成首次上级医师查房记录。"
                                : "非D型病例须在入院后48小时内完成首次上级医师查房记录。",
                        typeD ? "Document the first senior round within 12 hours for a type D case."
                                : "Document the first senior round within 48 hours for this case type.",
                        "senior_rounds");
            }

            long dailyThresholdHours = "CRITICAL".equals(patient.getSeverityLevel()) ? 24L
                    : ("SERIOUS".equals(patient.getSeverityLevel()) ? 48L : 72L);
            long latestProgress = latestTimestampAtOrAfter(evidence, "daily_progress", admission, nowMs);
            long progressAnchor = latestProgress > 0L ? latestProgress : admission;
            long progressDue = progressAnchor + hours(dailyThresholdHours);
            if (nowMs >= progressDue) {
                add(out, patient, "DAILY_PROGRESS_FREQUENCY", Severity.QC_AMBER, nowMs, progressDue,
                        "日常病程记录频次", "Daily Progress Frequency",
                        "按病情严重程度记录：危重24小时、病重48小时、稳定72小时；新增日常病程后重新计时。",
                        "Record daily progress at least every 24/48/72 hours for critical/serious/stable status; a newer daily note resets the interval.",
                        "daily_progress");
            }

            long latestStage = latestTimestampAtOrAfter(evidence, "stage_summary", admission, nowMs);
            long stageAnchor = latestStage > 0L ? latestStage : admission;
            long stageDue = stageAnchor + hours(STAGE_SUMMARY_HOURS);
            if (nowMs >= stageDue) {
                add(out, patient, "STAGE_SUMMARY_30D", Severity.QC_AMBER, nowMs, stageDue,
                        "30天阶段小结", "30-Day Stage Summary",
                        "住院每满30天（720小时）应完成阶段小结；距最近小结满30天仍无新小结须及时记录。",
                        "Complete a stage summary every 30 days (720 hours); add a new one when 30 days have passed since the latest summary.",
                        "stage_summary");
            }
        }

        long transfusionAt = patient.getLastTransfusionAtMs();
        if (transfusionAt > 0L && transfusionAt <= nowMs) {
            long windowOpens = transfusionAt + hours(TRANSFUSION_EVALUATION_HOURS);
            long deadline = transfusionAt + hours(TRANSFUSION_OVERDUE_HOURS);
            if (nowMs >= windowOpens
                    && !completedAtOrAfter(evidence, "transfusion_note", windowOpens, nowMs)) {
                add(out, patient, "TRANSFUSION_OUTCOME_24_48H", Severity.QC_AMBER, nowMs, deadline,
                        "输血后24-48小时疗效评价", "Transfusion Outcome Evaluation (24-48 Hours)",
                        "输血后24至48小时内完成疗效评价；超过48小时仍未评价即为逾期。",
                        "Complete the transfusion outcome evaluation within 24 to 48 hours; absence beyond 48 hours is overdue.",
                        "transfusion_note");
            }
        }

        return Collections.unmodifiableList(out);
    }

    /**
     * Aggregates reminders per patient. The supplied collection may contain admitted and
     * discharged records; use {@link PatientFilter#DISCHARGED} or a dedicated store list when only
     * one lifecycle state is wanted.
     */
    public static List<PatientReminderSummary> summarizePatients(
            Collection<PatientRecord> patients, long nowMs) {
        if (patients == null || patients.isEmpty()) return Collections.emptyList();
        List<PatientReminderSummary> out = new ArrayList<>(patients.size());
        for (PatientRecord patient : patients) {
            if (patient == null) continue;
            List<ReminderItem> items = new ArrayList<>(evaluate(patient, nowMs));
            items.sort(reminderUrgencyComparator());
            out.add(new PatientReminderSummary(patient, items,
                    isAdmittedOnDay(patient, nowMs)));
        }
        return Collections.unmodifiableList(out);
    }

    /** Alias with an explicit aggregation name for non-dashboard callers. */
    public static List<PatientReminderSummary> aggregateByPatient(
            Collection<PatientRecord> patients, long nowMs) {
        return summarizePatients(patients, nowMs);
    }

    /** Applies a filter, bed/name search, and deterministic sort in one dashboard query. */
    public static List<PatientReminderSummary> queryPatients(
            Collection<PatientRecord> patients, PatientFilter filter, String keyword,
            SortOrder sortOrder, boolean starredFirst, long nowMs) {
        List<PatientReminderSummary> all = summarizePatients(patients, nowMs);
        List<PatientReminderSummary> filtered = new ArrayList<>();
        for (PatientReminderSummary summary : all) {
            if (matchesFilter(summary, filter) && matchesKeyword(summary, keyword)) {
                filtered.add(summary);
            }
        }
        return sortedSummaries(filtered, sortOrder, starredFirst);
    }

    public static boolean matchesFilter(PatientReminderSummary summary, PatientFilter filter) {
        if (summary == null) return false;
        PatientFilter effective = filter != null ? filter : PatientFilter.ALL;
        switch (effective) {
            case PENDING:
                return summary.totalPendingCount > 0;
            case TODAY_ADMITTED:
                return summary.admittedToday;
            case CRITICAL:
                return summary.critical;
            case DISCHARGED:
                return summary.discharged;
            case ALL:
            default:
                return true;
        }
    }

    public static List<PatientReminderSummary> filterSummaries(
            Collection<PatientReminderSummary> summaries, PatientFilter filter, String keyword) {
        if (summaries == null || summaries.isEmpty()) return Collections.emptyList();
        List<PatientReminderSummary> result = new ArrayList<>();
        for (PatientReminderSummary summary : summaries) {
            if (matchesFilter(summary, filter) && matchesKeyword(summary, keyword)) {
                result.add(summary);
            }
        }
        return result;
    }

    /** Case-insensitive bed-number or name search; a blank keyword matches every patient. */
    public static boolean matchesKeyword(PatientReminderSummary summary, String keyword) {
        return summary != null && matchesKeyword(summary.bed, summary.name, keyword);
    }

    public static boolean matchesKeyword(PatientRecord patient, String keyword) {
        if (patient == null) return false;
        return matchesKeyword(patient.bedNo, patient.name, keyword);
    }

    private static boolean matchesKeyword(String bed, String name, String keyword) {
        String needle = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        if (needle.isEmpty()) return true;
        String safeBed = bed == null ? "" : bed.toLowerCase(Locale.ROOT);
        String safeName = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return safeBed.contains(needle) || safeName.contains(needle);
    }

    public static Comparator<PatientReminderSummary> comparator(
            SortOrder sortOrder, boolean starredFirst) {
        final SortOrder mode = sortOrder != null ? sortOrder : SortOrder.URGENCY;
        return (left, right) -> {
            if (left == right) return 0;
            if (left == null) return 1;
            if (right == null) return -1;
            if (starredFirst && left.starred != right.starred) return left.starred ? -1 : 1;
            int compared;
            if (mode == SortOrder.BED) {
                compared = compareBedNatural(left.bed, right.bed);
            } else {
                compared = Integer.compare(left.highestSeverity.ordinal(),
                        right.highestSeverity.ordinal());
                if (compared == 0) compared = compareBedNatural(left.bed, right.bed);
            }
            if (compared != 0) return compared;
            compared = left.patientId.compareTo(right.patientId);
            if (compared != 0) return compared;
            return compareBedNatural(left.bed, right.bed);
        };
    }

    /** Sorts {@code summaries} in place and returns the same list for fluent call sites. */
    public static List<PatientReminderSummary> sortSummaries(
            List<PatientReminderSummary> summaries, SortOrder sortOrder, boolean starredFirst) {
        if (summaries == null || summaries.isEmpty()) return summaries;
        summaries.sort(comparator(sortOrder, starredFirst));
        return summaries;
    }

    public static List<PatientReminderSummary> sortedSummaries(
            Collection<PatientReminderSummary> summaries, SortOrder sortOrder,
            boolean starredFirst) {
        if (summaries == null || summaries.isEmpty()) return Collections.emptyList();
        List<PatientReminderSummary> copy = new ArrayList<>(summaries);
        copy.sort(comparator(sortOrder, starredFirst));
        return copy;
    }

    /**
     * Natural bed order: plain numeric beds first ({@code 2 < 10 < 12}), then add-on beds such
     * as {@code +1床}, followed by non-numeric labels. Equal labels compare as zero.
     */
    public static int compareBedNatural(String left, String right) {
        String a = left == null ? "" : left.trim();
        String b = right == null ? "" : right.trim();
        if (a.equals(b)) return 0;
        int rankA = bedRank(a);
        int rankB = bedRank(b);
        if (rankA != rankB) return Integer.compare(rankA, rankB);
        int natural = compareNaturalText(a.toLowerCase(Locale.ROOT), b.toLowerCase(Locale.ROOT));
        return natural != 0 ? natural : a.compareTo(b);
    }

    private static int bedRank(String bed) {
        if (bed.isEmpty()) return 3;
        char first = bed.charAt(0);
        if (Character.isDigit(first)) return 0;
        if (first == '+' || first == '＋' || first == '加') return 1;
        return 2;
    }

    private static int compareNaturalText(String left, String right) {
        int i = 0;
        int j = 0;
        while (i < left.length() && j < right.length()) {
            char a = left.charAt(i);
            char b = right.charAt(j);
            if (Character.isDigit(a) && Character.isDigit(b)) {
                int endA = i;
                while (endA < left.length() && Character.isDigit(left.charAt(endA))) endA++;
                int endB = j;
                while (endB < right.length() && Character.isDigit(right.charAt(endB))) endB++;
                String numberA = stripLeadingZeros(left.substring(i, endA));
                String numberB = stripLeadingZeros(right.substring(j, endB));
                int lengthCompare = Integer.compare(numberA.length(), numberB.length());
                if (lengthCompare != 0) return lengthCompare;
                int valueCompare = numberA.compareTo(numberB);
                if (valueCompare != 0) return valueCompare;
                i = endA;
                j = endB;
                continue;
            }
            if (a != b) return Character.compare(a, b);
            i++;
            j++;
        }
        return Integer.compare(left.length() - i, right.length() - j);
    }

    private static String stripLeadingZeros(String value) {
        int index = 0;
        while (index < value.length() - 1 && value.charAt(index) == '0') index++;
        return value.substring(index);
    }

    private static Comparator<ReminderItem> reminderUrgencyComparator() {
        return (left, right) -> {
            int severity = Integer.compare(left.severity == Severity.VETO_RED ? 0 : 1,
                    right.severity == Severity.VETO_RED ? 0 : 1);
            if (severity != 0) return severity;
            int remaining = Double.compare(left.remainingHours, right.remainingHours);
            if (remaining != 0) return remaining;
            int rule = left.ruleId.compareTo(right.ruleId);
            return rule != 0 ? rule : left.targetDocTypeId.compareTo(right.targetDocTypeId);
        };
    }

    private static boolean isAdmittedOnDay(PatientRecord patient, long nowMs) {
        long admittedAt = patient.getEffectiveAdmissionAtMs();
        if (admittedAt <= 0L) return false;
        Calendar admitted = Calendar.getInstance();
        admitted.setTimeInMillis(admittedAt);
        Calendar current = Calendar.getInstance();
        current.setTimeInMillis(nowMs);
        return admitted.get(Calendar.ERA) == current.get(Calendar.ERA)
                && admitted.get(Calendar.YEAR) == current.get(Calendar.YEAR)
                && admitted.get(Calendar.DAY_OF_YEAR) == current.get(Calendar.DAY_OF_YEAR);
    }

    public static List<ReminderItem> evaluatePatient(PatientRecord patient, long nowMs) {
        return evaluate(patient, nowMs);
    }

    /** Evaluates all supplied patients in input order, preserving rule order within each patient. */
    public static List<ReminderItem> evaluateAll(List<PatientRecord> patients, long nowMs) {
        if (patients == null || patients.isEmpty()) return Collections.emptyList();
        List<ReminderItem> result = new ArrayList<>();
        for (PatientRecord patient : patients) {
            result.addAll(evaluate(patient, nowMs));
        }
        return Collections.unmodifiableList(result);
    }

    public static List<ReminderItem> evaluatePatients(Collection<PatientRecord> patients, long nowMs) {
        if (patients == null || patients.isEmpty()) return Collections.emptyList();
        return evaluateAll(new ArrayList<>(patients), nowMs);
    }

    public static List<ReminderItem> all(Collection<PatientRecord> patients, long nowMs) {
        return evaluatePatients(patients, nowMs);
    }

    private static void add(List<ReminderItem> out, PatientRecord patient, String ruleId,
                            Severity severity, long nowMs, long dueAtMs,
                            String titleZh, String titleEn, String detailZh, String detailEn,
                            String targetDocTypeId) {
        out.add(new ReminderItem(patient, ruleId, severity, nowMs, dueAtMs,
                titleZh, titleEn, detailZh, detailEn, targetDocTypeId));
    }

    private static long hours(long count) {
        return count * HOUR_MS;
    }

    private static List<Evidence> confirmedEvidence(PatientRecord patient, long nowMs) {
        List<Evidence> result = new ArrayList<>();
        if (patient.records == null) return result;
        for (ClinicalDoc doc : patient.records) {
            if (doc == null || doc.content == null || doc.content.trim().isEmpty()) continue;
            if (YellowMarkEngine.hasPending(doc.content)) continue;
            List<String> ids = resolveDocIds(doc);
            if (ids.isEmpty()) continue;
            // The selected clinical time is the timeline anchor. updatedAtMs only describes a
            // later edit/save and must not postpone reminders or rewrite the clinical timeline.
            long timestamp = doc.getEffectiveRecordTimeMillis();
            if (timestamp <= 0L) timestamp = nowMs;
            for (String id : ids) {
                result.add(new Evidence(id, timestamp));
            }
        }
        return result;
    }

    private static List<String> resolveDocIds(ClinicalDoc doc) {
        List<String> ids = ClinicalDocCatalog.resolveAllDocTypeIds(doc.docType);
        if (ids.isEmpty()) ids = ClinicalDocCatalog.resolveAllDocTypeIds(doc.legacyType);
        if (ids.isEmpty()) ids = ClinicalDocCatalog.resolveAllDocTypeIds(doc.title);
        return ids;
    }

    private static boolean completedAtOrAfter(List<Evidence> evidence, String target, long fromMs) {
        for (Evidence item : evidence) {
            if (target.equals(item.docTypeId) && item.timestampMs >= fromMs) return true;
        }
        return false;
    }

    private static boolean completedAtOrAfter(List<Evidence> evidence, String target,
                                              long fromMs, long nowMs) {
        for (Evidence item : evidence) {
            if (target.equals(item.docTypeId) && item.timestampMs >= fromMs && item.timestampMs <= nowMs) {
                return true;
            }
        }
        return false;
    }

    private static boolean completedAtOrAfterOrUnknown(List<Evidence> evidence, String target,
                                                       long fromMs, long nowMs) {
        return completedAtOrAfter(evidence, target, fromMs, nowMs);
    }

    private static boolean completedBefore(List<Evidence> evidence, String target, long beforeMs) {
        for (Evidence item : evidence) {
            if (target.equals(item.docTypeId) && item.timestampMs < beforeMs) return true;
        }
        return false;
    }

    private static long latestTimestampAtOrAfter(List<Evidence> evidence, String target,
                                                 long fromMs, long nowMs) {
        long latest = 0L;
        for (Evidence item : evidence) {
            if (target.equals(item.docTypeId) && item.timestampMs >= fromMs && item.timestampMs <= nowMs) {
                latest = Math.max(latest, item.timestampMs);
            }
        }
        return latest;
    }
}

package com.bletyper.app.model;

import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Pure-Java record-time formatting and non-blocking clinical time validation.
 *
 * <p>The canonical display format is {@code YYYY-MM-DD HH:mm}. Validation never blocks a
 * clinician from saving: every finding is a typed {@link Level#WARNING} or
 * {@link Level#INFO} issue, and the result exposes both Chinese and English copy.</p>
 */
public final class RecordTimeValidator {
    public static final String PATTERN = "yyyy-MM-dd HH:mm";
    public static final long BACKFILL_AFTER_MS = 30L * 60_000L;
    public static final long FUTURE_TOLERANCE_MS = 5L * 60_000L;

    public static final String BACKFILL_MESSAGE_ZH =
            "回补病历时间提醒：请核对并确认所选病历书写时间与临床真实节点一致。";
    public static final String BACKFILL_MESSAGE_EN =
            "Backfill record time reminder: verify and confirm that the selected record time matches the actual clinical event.";

    public enum Level {
        WARNING,
        INFO
    }

    /** One immutable bilingual validation finding. */
    public static final class Issue {
        public final String code;
        public final Level level;
        public final String messageZh;
        public final String messageEn;

        Issue(String code, Level level, String messageZh, String messageEn) {
            this.code = code;
            this.level = level;
            this.messageZh = messageZh;
            this.messageEn = messageEn;
        }

        public String getCode() { return code; }
        public Level getLevel() { return level; }
        public String getMessageZh() { return messageZh; }
        public String getMessageEn() { return messageEn; }
    }

    /** Immutable result suitable for a warning banner or an informational confirmation. */
    public static final class ValidationResult {
        public final List<Issue> issues;
        public final boolean backfillReminderRequired;
        public final boolean shouldMarkAsBackfill;
        public final String backfillReminderZh;
        public final String backfillReminderEn;

        ValidationResult(List<Issue> issues, boolean backfillReminderRequired) {
            this.issues = Collections.unmodifiableList(new ArrayList<>(issues));
            this.backfillReminderRequired = backfillReminderRequired;
            this.shouldMarkAsBackfill = backfillReminderRequired;
            this.backfillReminderZh = backfillReminderRequired ? BACKFILL_MESSAGE_ZH : "";
            this.backfillReminderEn = backfillReminderRequired ? BACKFILL_MESSAGE_EN : "";
        }

        public List<Issue> getIssues() { return issues; }

        public List<Issue> getIssues(Level level) {
            if (level == null) return Collections.emptyList();
            List<Issue> filtered = new ArrayList<>();
            for (Issue issue : issues) {
                if (issue.level == level) filtered.add(issue);
            }
            return Collections.unmodifiableList(filtered);
        }

        public boolean hasWarnings() {
            for (Issue issue : issues) {
                if (issue.level == Level.WARNING) return true;
            }
            return false;
        }

        public boolean hasIssue(String code) {
            if (code == null) return false;
            for (Issue issue : issues) {
                if (code.equals(issue.code)) return true;
            }
            return false;
        }

        /** Record-time findings are deliberately advisory and never prevent preservation. */
        public boolean isSaveBlocked() { return false; }

        public boolean isBackfillReminderRequired() { return backfillReminderRequired; }
    }

    private RecordTimeValidator() {
    }

    public static String format(long recordTimeMillis) {
        return format(recordTimeMillis, TimeZone.getDefault());
    }

    public static String format(long recordTimeMillis, TimeZone timeZone) {
        if (recordTimeMillis <= 0L) return "";
        SimpleDateFormat formatter = newFormatter(timeZone);
        return formatter.format(new Date(recordTimeMillis));
    }

    /** Parses the strict canonical format, returning {@code 0} for null, blank, or invalid text. */
    public static long parse(String recordTime) {
        return parse(recordTime, TimeZone.getDefault());
    }

    public static long parse(String recordTime, TimeZone timeZone) {
        if (recordTime == null) return 0L;
        String value = recordTime.trim();
        if (value.isEmpty()) return 0L;
        SimpleDateFormat parser = newFormatter(timeZone);
        ParsePosition position = new ParsePosition(0);
        Date parsed = parser.parse(value, position);
        if (parsed == null || position.getIndex() != value.length()) return 0L;
        return parsed.getTime();
    }

    public static boolean isValid(String recordTime) {
        return parse(recordTime) > 0L;
    }

    /** Returns canonical text when valid, or the trimmed original text for caller-side feedback. */
    public static String normalize(String recordTime) {
        long parsed = parse(recordTime);
        return parsed > 0L ? format(parsed) : (recordTime == null ? "" : recordTime.trim());
    }

    public static String normalize(long recordTimeMillis) {
        return format(recordTimeMillis);
    }

    public static boolean shouldSuggestBackfill(long recordTimeMillis, boolean markedAsBackfill,
                                                boolean enteredFromHistoricalPending, long nowMs) {
        if (markedAsBackfill || enteredFromHistoricalPending) return true;
        return recordTimeMillis > 0L && nowMs - recordTimeMillis > BACKFILL_AFTER_MS;
    }

    public static ValidationResult validate(PatientRecord patient, String docType,
                                            long recordTimeMillis, boolean markedAsBackfill,
                                            boolean enteredFromHistoricalPending, long nowMs) {
        List<Issue> issues = new ArrayList<>();
        if (recordTimeMillis <= 0L) {
            add(issues, "INVALID_RECORD_TIME", Level.WARNING,
                    "病历时间格式无效，请使用 YYYY-MM-DD HH:mm。",
                    "The record time is invalid; use YYYY-MM-DD HH:mm.");
        } else {
            validateClinicalOrder(patient, docType, recordTimeMillis, nowMs, issues);
        }
        boolean backfill = shouldSuggestBackfill(recordTimeMillis, markedAsBackfill,
                enteredFromHistoricalPending, nowMs);
        return new ValidationResult(issues, backfill);
    }

    public static ValidationResult validate(PatientRecord patient, String docType,
                                            long recordTimeMillis, boolean markedAsBackfill,
                                            long nowMs) {
        return validate(patient, docType, recordTimeMillis, markedAsBackfill, false, nowMs);
    }

    /** String overload for forms that receive the canonical {@code YYYY-MM-DD HH:mm} value. */
    public static ValidationResult validate(PatientRecord patient, String docType,
                                            String recordTime, boolean markedAsBackfill,
                                            boolean enteredFromHistoricalPending, long nowMs) {
        long parsed = parse(recordTime);
        if (recordTime != null && !recordTime.trim().isEmpty() && parsed <= 0L) {
            List<Issue> issues = new ArrayList<>();
            add(issues, "INVALID_RECORD_TIME", Level.WARNING,
                    "病历时间格式无效，请使用 YYYY-MM-DD HH:mm。",
                    "The record time is invalid; use YYYY-MM-DD HH:mm.");
            boolean backfill = markedAsBackfill || enteredFromHistoricalPending;
            return new ValidationResult(issues, backfill);
        }
        return validate(patient, docType, parsed, markedAsBackfill,
                enteredFromHistoricalPending, nowMs);
    }

    public static ValidationResult validate(PatientRecord patient, String docType,
                                            String recordTime, boolean markedAsBackfill,
                                            long nowMs) {
        return validate(patient, docType, recordTime, markedAsBackfill, false, nowMs);
    }

    public static ValidationResult validateRecordTime(PatientRecord patient, String docType,
                                                      long recordTimeMillis,
                                                      boolean markedAsBackfill, long nowMs) {
        return validate(patient, docType, recordTimeMillis, markedAsBackfill, nowMs);
    }

    private static void validateClinicalOrder(PatientRecord patient, String docType,
                                               long recordTimeMs, long nowMs,
                                               List<Issue> issues) {
        if (recordTimeMs > nowMs + FUTURE_TOLERANCE_MS) {
            add(issues, "FUTURE_RECORD_TIME", Level.WARNING,
                    "病历书写时间晚于当前时间超过5分钟，请核对设备时钟及所选病历时间。",
                    "The record time is more than 5 minutes in the future; check the device clock and selected record time.");
        }
        if (patient == null) return;

        long admission = patient.getEffectiveAdmissionAtMs();
        if (admission > 0L && recordTimeMs < admission) {
            add(issues, "BEFORE_ADMISSION", Level.WARNING,
                    "病历书写时间早于患者入院时间，请核对入院与书写时间。",
                    "The record time is earlier than the patient's admission time; verify both times.");
        }

        List<String> ids = ClinicalDocCatalog.resolveAllDocTypeIds(docType);
        long surgery = patient.getSurgeryAtMs();
        if (surgery > 0L && recordTimeMs < surgery && isPerioperativeRecord(docType, ids)) {
            add(issues, "BEFORE_SURGERY", Level.WARNING,
                    "手术或术后记录的书写时间早于手术时间，请核对手术与书写时间。",
                    "The operative or postoperative record time is earlier than the surgery time; verify both times.");
        }

        long transfusion = patient.getLastTransfusionAtMs();
        if (transfusion > 0L && recordTimeMs < transfusion && ids.contains("transfusion_note")) {
            add(issues, "BEFORE_TRANSFUSION", Level.WARNING,
                    "输血后疗效评价的书写时间早于输血时间，请核对输血与评价时间。",
                    "The transfusion outcome evaluation time is earlier than the transfusion time; verify both times.");
        }

        addLateInfo(issues, ids, "rescue_cpr_note", patient.getLastRescueAtMs(),
                ClinicalReminderEngine.RESCUE_RECORD_HOURS, recordTimeMs,
                "LATE_RESCUE_RECORD_6H",
                "抢救记录书写时间超过抢救结束后6小时，属于补记；请注明补记时间并据实记录。",
                "The resuscitation record is more than 6 hours after resuscitation; document it as a late entry with its actual entry time.");
        addLateInfo(issues, ids, "invasive_procedure_note", patient.getLastInvasiveOpAtMs(),
                ClinicalReminderEngine.INVASIVE_RECORD_HOURS, recordTimeMs,
                "LATE_INVASIVE_RECORD_8H",
                "有创操作记录书写时间超过操作结束后8小时，属于补记；请注明补记时间并据实记录。",
                "The invasive-procedure record is more than 8 hours after the procedure; document it as a late entry with its actual entry time.");
        addLateInfo(issues, ids, "first_course", admission,
                ClinicalReminderEngine.FIRST_COURSE_HOURS, recordTimeMs,
                "LATE_FIRST_COURSE_8H",
                "首次病程记录书写时间超过入院后8小时，属于补记；请核对临床时间线并注明补记时间。",
                "The initial progress note is more than 8 hours after admission; verify the clinical timeline and identify it as a late entry.");
        addLateInfo(issues, ids, "admission_record", admission,
                ClinicalReminderEngine.ADMISSION_RECORD_HOURS, recordTimeMs,
                "LATE_ADMISSION_RECORD_24H",
                "入院记录书写时间超过入院后24小时，属于补记；请核对临床时间线并注明补记时间。",
                "The admission note is more than 24 hours after admission; verify the clinical timeline and identify it as a late entry.");
    }

    private static boolean isPerioperativeRecord(String docType, List<String> ids) {
        if (ids.contains("operation_note") || ids.contains("postop_first_course")) return true;
        String normalized = PatientRecord.normalizeDocType(docType)
                .toLowerCase(Locale.ROOT).replace(" ", "");
        return normalized.contains("术后") && (normalized.contains("首次病程")
                || normalized.contains("24h") || normalized.contains("24小时")
                || normalized.contains("查房"));
    }

    private static void addLateInfo(List<Issue> issues, List<String> ids, String id,
                                    long eventAtMs, long windowHours, long recordTimeMs,
                                    String code, String messageZh, String messageEn) {
        if (eventAtMs > 0L && ids.contains(id)
                && recordTimeMs > eventAtMs + windowHours * ClinicalReminderEngine.HOUR_MS) {
            add(issues, code, Level.INFO, messageZh, messageEn);
        }
    }

    private static void add(List<Issue> issues, String code, Level level,
                            String messageZh, String messageEn) {
        issues.add(new Issue(code, level, messageZh, messageEn));
    }

    private static SimpleDateFormat newFormatter(TimeZone timeZone) {
        SimpleDateFormat formatter = new SimpleDateFormat(PATTERN, Locale.ROOT);
        formatter.setLenient(false);
        formatter.setTimeZone(timeZone != null ? timeZone : TimeZone.getDefault());
        return formatter;
    }
}

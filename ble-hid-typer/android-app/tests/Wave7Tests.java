package com.bletyper.app.tests;

import com.bletyper.app.ai.MedicalPromptBuilder;
import com.bletyper.app.ble.BleDeviceMatcher;
import com.bletyper.app.model.ClinicalDoc;
import com.bletyper.app.model.ClinicalReminderEngine;
import com.bletyper.app.model.ClinicalReminderEngine.PatientFilter;
import com.bletyper.app.model.ClinicalReminderEngine.ReminderItem;
import com.bletyper.app.model.ClinicalReminderEngine.Severity;
import com.bletyper.app.model.ClinicalReminderEngine.SortOrder;
import com.bletyper.app.model.PatientRecord;
import com.bletyper.app.model.PatientReminderSummary;
import com.bletyper.app.model.RecordTimeValidator;
import com.bletyper.app.model.RecordTimeValidator.Issue;
import com.bletyper.app.model.RecordTimeValidator.Level;
import com.bletyper.app.model.RecordTimeValidator.ValidationResult;
import com.bletyper.app.store.BackupPayload;
import com.bletyper.app.store.LocalBackupCodec;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BiConsumer;

import static com.bletyper.app.tests.TestAssert.assertEquals;
import static com.bletyper.app.tests.TestAssert.assertFalse;
import static com.bletyper.app.tests.TestAssert.assertNotNull;
import static com.bletyper.app.tests.TestAssert.assertNull;
import static com.bletyper.app.tests.TestAssert.assertTrue;

/** Wave 7 / v0.8 core regression tests: patient reminders, record time, rename, and persistence. */
public final class Wave7Tests {
    private static final long MINUTE = 60_000L;
    private static final long HOUR = 3_600_000L;
    private static final long DAY = 24L * HOUR;
    private static final long NOW = 1_800_000_000_000L;

    private Wave7Tests() {
    }

    public static void registerAll(BiConsumer<String, Runnable> registrar) {
        registrar.accept("Wave7 reminders aggregate per patient with red yellow and urgency order", Wave7Tests::testPatientAggregation);
        registrar.accept("Wave7 reminders sort by urgency natural bed and optional starred first", Wave7Tests::testReminderSorting);
        registrar.accept("Wave7 reminders support all filters and bed or name search", Wave7Tests::testReminderFiltersAndSearch);
        registrar.accept("Wave7 record time model and per-document draft metadata stay isolated", Wave7Tests::testRecordTimeModelAndDraftIsolation);
        registrar.accept("Wave7 record metadata backup roundtrip legacy defaults and key exclusion", Wave7Tests::testRecordMetadataBackup);
        registrar.accept("Wave7 backfill reminder triggers automatically in Chinese and English", Wave7Tests::testBackfillReminderTriggers);
        registrar.accept("Wave7 future and pre-admission time rules are advisory bilingual warnings", Wave7Tests::testFutureAndPreAdmissionRules);
        registrar.accept("Wave7 surgery transfusion and late-entry windows are validated", Wave7Tests::testClinicalOrderAndLateEntryRules);
        registrar.accept("Wave7 record time drives reminder evidence daily intervals stage and discharge", Wave7Tests::testRecordTimeDrivesReminderRecalculation);
        registrar.accept("Wave7 prompts and safe document headers follow the selected record time", Wave7Tests::testPromptAndHeaderRecordTime);
        registrar.accept("Wave7 brand version resources and legacy BLE compatibility", Wave7Tests::testBrandVersionAndBleCompatibility);
        registrar.accept("Wave7 PatientStore local JSON and bridge persist new metadata", Wave7Tests::testPatientStoreSourceContract);
    }

    private static void testPatientAggregation() {
        List<PatientRecord> patients = Arrays.asList(
                patient("red_soon", "12床", "甲", NOW - 9L * HOUR, PatientRecord.SEVERITY_STABLE),
                patient("red_later", "10床", "乙", NOW - 2L * HOUR, PatientRecord.SEVERITY_STABLE),
                yellowOnlyPatient("yellow", "2床", "丙", NOW - HOUR),
                clearedPatient("clear", "+1床", "丁", NOW - HOUR));

        List<PatientReminderSummary> summaries = ClinicalReminderEngine.summarizePatients(patients, NOW);
        assertEquals(4, summaries.size(), "one summary per patient");
        PatientReminderSummary first = findSummary(summaries, "red_soon");
        assertEquals(2, first.redCount, "overdue first-course and upcoming admission notes are red");
        assertEquals(2, first.yellowCount, "history and senior-round reminders are yellow");
        assertEquals(4, first.totalPendingCount, "red plus yellow total");
        assertEquals(PatientReminderSummary.HighestSeverity.RED, first.highestSeverity, "red outranks yellow");
        assertNotNull(first.mostUrgentItem, "red patient has a most urgent item");
        assertEquals("FIRST_COURSE_8H", first.mostUrgentItem.ruleId, "most overdue red item comes first");
        assertTrue(first.mostUrgentItem.overdue, "first course is overdue by one hour");
        assertEquals(first.mostUrgentItem, first.pendingItems.get(0), "most urgent is first in list");

        int lastSeverityRank = -1;
        double lastRemaining = Double.NEGATIVE_INFINITY;
        for (ReminderItem item : first.pendingItems) {
            int severityRank = item.severity == Severity.VETO_RED ? 0 : 1;
            assertTrue(severityRank >= lastSeverityRank, "all red rows precede yellow rows");
            if (severityRank == lastSeverityRank) {
                assertTrue(item.remainingHours >= lastRemaining, "equal severity sorts by remaining time");
            }
            lastSeverityRank = severityRank;
            lastRemaining = item.remainingHours;
        }

        PatientReminderSummary later = findSummary(summaries, "red_later");
        assertEquals("FIRST_COURSE_8H", later.mostUrgentItem.ruleId, "same red severity uses nearest remaining time");
        assertTrue(later.mostUrgentItem.remainingHours > first.mostUrgentItem.remainingHours,
                "six hours remaining is less urgent than one hour overdue");

        PatientReminderSummary yellow = findSummary(summaries, "yellow");
        assertEquals(0, yellow.redCount, "confirmed core records clear red items");
        assertEquals(2, yellow.yellowCount, "unsigned history and missing senior round remain yellow");
        assertEquals(PatientReminderSummary.HighestSeverity.YELLOW, yellow.highestSeverity, "yellow-only patient");
        assertEquals("FIRST_SENIOR_ROUND", yellow.mostUrgentItem.ruleId, "equal yellow deadlines use stable rule order");

        PatientReminderSummary clear = findSummary(summaries, "clear");
        assertEquals(0, clear.totalPendingCount, "fully documented patient is cleared");
        assertEquals(PatientReminderSummary.HighestSeverity.NONE, clear.highestSeverity, "cleared severity is NONE");
        assertNull(clear.mostUrgentItem, "cleared patient has no most urgent item");
        assertTrue(clear.pendingItems.isEmpty(), "cleared pending item list is empty");
        assertTrue(ClinicalReminderEngine.summarizePatients((List<PatientRecord>) null, NOW).isEmpty(),
                "null patient collection is safe");
    }

    private static void testReminderSorting() {
        assertTrue(ClinicalReminderEngine.compareBedNatural("2床", "10床") < 0, "2 sorts before 10");
        assertTrue(ClinicalReminderEngine.compareBedNatural("10床", "12床") < 0, "10 sorts before 12");
        assertTrue(ClinicalReminderEngine.compareBedNatural("12床", "+1床") < 0, "numeric beds precede add-on beds");
        assertTrue(ClinicalReminderEngine.compareBedNatural("+1床", "+10床") < 0, "add-on beds use natural numbers");

        PatientRecord red12 = patient("red12", "12床", "甲", NOW - 9L * HOUR, PatientRecord.SEVERITY_STABLE);
        PatientRecord red10 = patient("red10", "10床", "乙", NOW - 9L * HOUR, PatientRecord.SEVERITY_STABLE);
        PatientRecord yellow2 = yellowOnlyPatient("yellow2", "2床", "丙", NOW - HOUR);
        PatientRecord clearPlus = clearedPatient("plus", "+1床", "丁", NOW - HOUR);
        clearPlus.starred = true;
        List<PatientRecord> patients = Arrays.asList(yellow2, clearPlus, red12, red10);

        assertIds(ClinicalReminderEngine.queryPatients(patients, PatientFilter.ALL, null,
                ClinicalReminderEngine.SORT_URGENCY, false, NOW), "red10", "red12", "yellow2", "plus");
        assertIds(ClinicalReminderEngine.queryPatients(patients, PatientFilter.ALL, "",
                ClinicalReminderEngine.SORT_URGENCY, true, NOW), "plus", "red10", "red12", "yellow2");
        assertIds(ClinicalReminderEngine.queryPatients(patients, PatientFilter.ALL, "",
                ClinicalReminderEngine.SORT_BED, false, NOW), "yellow2", "red10", "red12", "plus");
        assertIds(ClinicalReminderEngine.queryPatients(patients, PatientFilter.ALL, "",
                SortOrder.BED, true, NOW), "plus", "yellow2", "red10", "red12");
    }

    private static void testReminderFiltersAndSearch() {
        Calendar today = Calendar.getInstance();
        today.setTimeInMillis(NOW);
        today.set(Calendar.HOUR_OF_DAY, 12);
        today.set(Calendar.MINUTE, 0);
        today.set(Calendar.SECOND, 0);
        today.set(Calendar.MILLISECOND, 0);
        long noonToday = today.getTimeInMillis();
        Calendar yesterday = Calendar.getInstance();
        yesterday.setTimeInMillis(noonToday);
        yesterday.add(Calendar.DAY_OF_YEAR, -1);
        long noonYesterday = yesterday.getTimeInMillis();

        PatientRecord admittedToday = patient("today", "2床", "王晨", noonToday - HOUR,
                PatientRecord.SEVERITY_STABLE);
        PatientRecord critical = patient("critical", "10床", "Li Wei", noonYesterday,
                PatientRecord.SEVERITY_CRITICAL);
        PatientRecord stable = clearedPatient("stable", "12床", "陈稳", noonYesterday);
        PatientRecord discharged = patient("gone", "+1床", "赵出", noonYesterday,
                PatientRecord.SEVERITY_STABLE);
        discharged.status = PatientRecord.STATUS_DISCHARGED;
        discharged.dischargedAtMs = noonToday - 2L * HOUR;
        List<PatientRecord> patients = Arrays.asList(admittedToday, critical, stable, discharged);

        assertIds(ClinicalReminderEngine.queryPatients(patients, PatientFilter.ALL, "",
                ClinicalReminderEngine.SORT_BED, false, noonToday), "today", "critical", "stable", "gone");
        assertIds(ClinicalReminderEngine.queryPatients(patients, PatientFilter.TODAY_ADMITTED, "",
                ClinicalReminderEngine.SORT_BED, false, noonToday), "today");
        assertIds(ClinicalReminderEngine.queryPatients(patients, PatientFilter.CRITICAL, "",
                ClinicalReminderEngine.SORT_BED, false, noonToday), "critical");
        assertIds(ClinicalReminderEngine.queryPatients(patients, PatientFilter.DISCHARGED, "",
                ClinicalReminderEngine.SORT_BED, false, noonToday), "gone");
        assertIds(ClinicalReminderEngine.queryPatients(patients, PatientFilter.PENDING, "",
                ClinicalReminderEngine.SORT_BED, false, noonToday), "today", "critical", "gone");

        assertIds(ClinicalReminderEngine.queryPatients(patients, PatientFilter.ALL, "10床",
                ClinicalReminderEngine.SORT_BED, false, noonToday), "critical");
        assertIds(ClinicalReminderEngine.queryPatients(patients, PatientFilter.ALL, "王",
                ClinicalReminderEngine.SORT_BED, false, noonToday), "today");
        assertIds(ClinicalReminderEngine.queryPatients(patients, PatientFilter.ALL, "LI",
                ClinicalReminderEngine.SORT_BED, false, noonToday), "critical");
        assertTrue(ClinicalReminderEngine.matchesKeyword(admittedToday, "   "), "blank search matches");
        PatientReminderSummary summary = ClinicalReminderEngine.summarizePatients(patients, noonToday).get(0);
        assertTrue(ClinicalReminderEngine.matchesFilter(summary, PatientFilter.ALL), "ALL includes everyone");
        assertFalse(ClinicalReminderEngine.matchesFilter(null, PatientFilter.ALL), "null summary never matches");
    }

    private static void testRecordTimeModelAndDraftIsolation() {
        PatientRecord patient = new PatientRecord();
        assertFalse(patient.starred, "starred defaults false");
        patient.setStarred(true);
        assertTrue(patient.isStarred(), "starred setter works");

        long selected = RecordTimeValidator.parse("2026-12-24 09:30");
        assertTrue(selected > 0L, "canonical timestamp parses");
        assertEquals("2026-12-24 09:30", RecordTimeValidator.format(selected), "canonical roundtrip");
        assertEquals(0L, RecordTimeValidator.parse("2026-02-30 09:30"), "invalid calendar date is rejected");
        assertEquals(0L, RecordTimeValidator.parse("2026/12/24 09:30"), "noncanonical format is rejected");

        ClinicalDoc legacy = new ClinicalDoc("legacy", "入院记录", "入院记录", "内容", 123L, 456L, 0);
        assertEquals(123L, legacy.getEffectiveRecordTimeMillis(), "legacy doc falls back to original creation time");
        assertEquals(RecordTimeValidator.format(123L), legacy.getRecordTime(), "fallback exposes canonical label");
        assertFalse(legacy.hasExplicitRecordTime(), "fallback does not pretend an explicit time exists");
        legacy.setRecordTime(selected);
        legacy.setBackfill(true);
        assertEquals(selected, legacy.recordTimeMillis, "explicit millis synchronized");
        assertEquals("2026-12-24 09:30", legacy.recordTime, "explicit label synchronized");
        assertTrue(legacy.isBackfill(), "backfill flag stored");
        assertEquals(123L, legacy.createdAtMs, "backend creation clock stays intact");

        patient.setDraftRecordTime("入院记录", selected);
        patient.setDraftBackfill("入院记录", true);
        patient.setDraftRecordTime("首次病程记录", "2026-12-24 10:00");
        assertEquals(selected, patient.getDraftRecordTimeMillis("入院记录"), "draft time keyed by doc type");
        assertTrue(patient.isDraftBackfill("入院记录"), "draft backfill keyed by doc type");
        assertEquals(0L, patient.getDraftRecordTimeMillis("首次病程记录") - RecordTimeValidator.parse("2026-12-24 10:00"), "second type has its own time");
        assertFalse(patient.isDraftBackfill("首次病程记录"), "backfill flag does not bleed into another type");
        assertEquals(0L, patient.getDraftRecordTimeMillis("日常病程记录"), "untouched type has no time");

        patient.clearDraftForDocType("入院记录");
        assertEquals(0L, patient.getDraftRecordTimeMillis("入院记录"), "clearing draft clears its time");
        assertFalse(patient.isDraftBackfill("入院记录"), "clearing draft clears its backfill state");
        assertEquals("2026-12-24 10:00", patient.getDraftRecordTime("首次病程记录"), "other doc type survives clear");
    }

    private static void testRecordMetadataBackup() {
        long selected = RecordTimeValidator.parse("2026-12-24 09:30");
        PatientRecord patient = patient("backup_patient", "8床", "患者甲", NOW - 2L * DAY,
                PatientRecord.SEVERITY_STABLE);
        patient.starred = true;
        patient.setDraftRecordTime("入院记录", selected);
        patient.setDraftBackfill("入院记录", true);
        patient.setDraftRecordTime("日常病程记录", selected + HOUR);
        ClinicalDoc explicit = new ClinicalDoc("explicit", "first_course", "首次病程记录",
                "已确认内容", NOW - DAY, NOW - HOUR, 0);
        explicit.setRecordTime(selected);
        explicit.setBackfill(true);
        patient.records.add(explicit);
        ClinicalDoc legacy = new ClinicalDoc("legacy", "admission_record", "入院记录",
                "旧记录", 1234L, 5678L, 0);
        patient.records.add(legacy);

        BackupPayload payload = new BackupPayload();
        payload.exportedAtMs = NOW;
        payload.patients = new ArrayList<>(Collections.singletonList(patient));
        payload.customTemplates = new ArrayList<>();
        payload.preferences = new BackupPayload.Preferences("teal", true);
        String json = LocalBackupCodec.encode(payload);
        assertTrue(json.contains("\"starred\":true"), "starred is persisted");
        assertTrue(json.contains("\"recordTime\":\"2026-12-24 09:30\""), "standard record time is exported");
        assertTrue(json.contains("\"recordTimeMillis\":" + selected), "record millis is exported");
        assertTrue(json.contains("\"isBackfill\":true"), "backfill flag is exported");
        assertTrue(json.contains("\"docTypeDraftRecordTimeMillis\""), "draft time map is exported");
        assertTrue(json.contains("\"docTypeDraftBackfill\""), "draft backfill map is exported");
        String lower = json.toLowerCase(Locale.ROOT);
        assertFalse(lower.contains("\"apikey\"") || lower.contains("\"api_key\"")
                || lower.contains("\"accesstoken\""), "backup schema contains no credential field");
        assertFalse(lower.contains("api key") || lower.contains("secret"), "backup contains no key material");

        BackupPayload decodedPayload = LocalBackupCodec.decode(json);
        PatientRecord restored = decodedPayload.patients.get(0);
        assertTrue(restored.starred, "starred roundtrip");
        assertEquals(selected, restored.getDraftRecordTimeMillis("入院记录"), "draft time roundtrip");
        assertTrue(restored.isDraftBackfill("入院记录"), "draft backfill roundtrip");
        ClinicalDoc restoredExplicit = restored.records.get(0);
        assertEquals(selected, restoredExplicit.getEffectiveRecordTimeMillis(), "record millis roundtrip");
        assertEquals("2026-12-24 09:30", restoredExplicit.getRecordTime(), "record label roundtrip");
        assertTrue(restoredExplicit.isBackfill(), "explicit backfill roundtrip");
        ClinicalDoc restoredLegacy = restored.records.get(1);
        assertEquals(1234L, restoredLegacy.getEffectiveRecordTimeMillis(), "legacy record falls back to creation time");
        assertFalse(restoredLegacy.hasExplicitRecordTime(), "legacy missing fields remain distinguishable");
        assertEquals(json, LocalBackupCodec.encode(LocalBackupCodec.decode(json)), "new backup encoding is stable");

        List<PatientRecord> target = new ArrayList<>();
        LocalBackupCodec.importPayload(target, decodedPayload, LocalBackupCodec.ImportMode.REPLACE, NOW);
        restored.records.get(0).setRecordTime(selected + 5L * MINUTE);
        restored.starred = false;
        assertEquals(selected, target.get(0).records.get(0).getEffectiveRecordTimeMillis(),
                "import deep-copies record time");
        assertTrue(target.get(0).starred, "import deep-copies starred");

        String oldJson = LocalBackupCodec.encode(encodedLegacyShape());
        assertFalse(oldJson.contains("\"starred\"") || oldJson.contains("\"recordTime\"")
                || oldJson.contains("docTypeDraftRecordTimeMillis"), "default legacy shape stays unchanged");
        PatientRecord old = LocalBackupCodec.decode(oldJson).patients.get(0);
        assertFalse(old.starred, "old patients default unstarred");
        assertTrue(old.docTypeDraftRecordTimeMillis.isEmpty(), "old patients gain an empty draft-time map");
        assertTrue(old.docTypeDraftBackfill.isEmpty(), "old patients gain an empty draft-flag map");
        assertEquals(200L, old.records.get(0).getEffectiveRecordTimeMillis(), "old archived records fall back losslessly");
    }

    private static void testBackfillReminderTriggers() {
        PatientRecord patient = patient("p", "1床", "甲", NOW - 3L * HOUR, PatientRecord.SEVERITY_STABLE);
        ValidationResult manual = RecordTimeValidator.validate(patient, "daily_progress", NOW, true, NOW);
        assertTrue(manual.backfillReminderRequired, "manual backfill marker triggers reminder");
        assertTrue(manual.shouldMarkAsBackfill, "manual marker keeps backfill state");
        assertTrue(manual.backfillReminderZh.contains("回补病历时间提醒")
                && manual.backfillReminderZh.contains("临床真实节点"), "Chinese reminder names verification");
        assertTrue(manual.backfillReminderEn.contains("Backfill record time reminder")
                && manual.backfillReminderEn.contains("actual clinical event"), "English reminder names verification");

        ValidationResult history = RecordTimeValidator.validate(patient, "daily_progress", NOW, false,
                true, NOW);
        assertTrue(history.backfillReminderRequired, "entry from historical pending item triggers reminder");
        ValidationResult stale = RecordTimeValidator.validate(patient, "daily_progress",
                NOW - 31L * MINUTE, false, NOW);
        assertTrue(stale.backfillReminderRequired, "record time older than 30 minutes triggers reminder");
        ValidationResult recent = RecordTimeValidator.validate(patient, "daily_progress",
                NOW - 29L * MINUTE, false, NOW);
        assertFalse(recent.backfillReminderRequired, "recent unmarked entry needs no backfill reminder");
        assertEquals("", recent.backfillReminderZh, "no Chinese reminder when not required");
        assertFalse(recent.isSaveBlocked(), "validation never blocks saving");
    }

    private static void testFutureAndPreAdmissionRules() {
        PatientRecord patient = patient("p", "1床", "甲", NOW - 2L * HOUR, PatientRecord.SEVERITY_STABLE);
        ValidationResult future = RecordTimeValidator.validate(patient, "daily_progress",
                NOW + 6L * MINUTE, false, NOW);
        Issue futureIssue = requireIssue(future, "FUTURE_RECORD_TIME", Level.WARNING);
        assertTrue(futureIssue.messageZh.contains("超过5分钟"), "Chinese future-time warning");
        assertTrue(futureIssue.messageEn.toLowerCase(Locale.ROOT).contains("future"), "English future-time warning");
        assertFalse(RecordTimeValidator.validate(patient, "daily_progress", NOW + 4L * MINUTE, false, NOW)
                .hasIssue("FUTURE_RECORD_TIME"), "five-minute tolerance is respected");

        ValidationResult early = RecordTimeValidator.validate(patient, "daily_progress",
                NOW - 2L * HOUR - MINUTE, false, NOW);
        Issue admissionIssue = requireIssue(early, "BEFORE_ADMISSION", Level.WARNING);
        assertTrue(admissionIssue.messageZh.contains("早于患者入院时间"), "Chinese pre-admission warning");
        assertTrue(admissionIssue.messageEn.toLowerCase(Locale.ROOT).contains("admission time"),
                "English pre-admission warning");
        assertTrue(early.hasWarnings(), "warning result is highlighted");
        assertFalse(early.isSaveBlocked(), "pre-admission warning remains nonblocking");
        assertTrue(RecordTimeValidator.validate(patient, "daily_progress", "bad-time", false, NOW)
                .hasIssue("INVALID_RECORD_TIME"), "malformed string is reported");
    }

    private static void testClinicalOrderAndLateEntryRules() {
        long admission = NOW - 200L * HOUR;
        long surgery = admission + 60L * HOUR;
        long transfusion = admission + 70L * HOUR;
        long rescue = admission + 80L * HOUR;
        long invasive = admission + 90L * HOUR;
        PatientRecord patient = patient("events", "3床", "甲", admission, PatientRecord.SEVERITY_STABLE);
        patient.surgeryAtMs = surgery;
        patient.lastTransfusionAtMs = transfusion;
        patient.lastRescueAtMs = rescue;
        patient.lastInvasiveOpAtMs = invasive;

        for (String surgeryType : Arrays.asList("operation_note", "postop_first_course", "术后24h查房")) {
            ValidationResult beforeSurgery = RecordTimeValidator.validate(patient, surgeryType,
                    surgery - MINUTE, false, NOW);
            Issue issue = requireIssue(beforeSurgery, "BEFORE_SURGERY", Level.WARNING);
            assertTrue(issue.messageZh.contains("早于手术时间"), "Chinese pre-surgery warning for " + surgeryType);
            assertTrue(issue.messageEn.toLowerCase(Locale.ROOT).contains("surgery time"),
                    "English pre-surgery warning for " + surgeryType);
            assertFalse(beforeSurgery.isSaveBlocked(), "pre-surgery warning is advisory");
        }

        ValidationResult transfusionEarly = RecordTimeValidator.validate(patient, "输血后疗效评价",
                transfusion - MINUTE, false, NOW);
        Issue transfusionIssue = requireIssue(transfusionEarly, "BEFORE_TRANSFUSION", Level.WARNING);
        assertTrue(transfusionIssue.messageZh.contains("早于输血时间"), "Chinese transfusion order warning");
        assertTrue(transfusionIssue.messageEn.toLowerCase(Locale.ROOT).contains("transfusion time"),
                "English transfusion order warning");

        assertLateInfo(patient, "抢救记录", rescue + 6L * HOUR + MINUTE,
                "LATE_RESCUE_RECORD_6H", "6小时", "6 hours");
        assertLateInfo(patient, "有创操作记录", invasive + 8L * HOUR + MINUTE,
                "LATE_INVASIVE_RECORD_8H", "8小时", "8 hours");
        assertLateInfo(patient, "首次病程记录", admission + 8L * HOUR + MINUTE,
                "LATE_FIRST_COURSE_8H", "8小时", "8 hours");
        assertLateInfo(patient, "入院记录", admission + 24L * HOUR + MINUTE,
                "LATE_ADMISSION_RECORD_24H", "24小时", "24 hours");

        ValidationResult boundary = RecordTimeValidator.validate(patient, "抢救记录",
                rescue + 6L * HOUR, false, NOW);
        assertFalse(boundary.hasIssue("LATE_RESCUE_RECORD_6H"), "exact window boundary is not late");
    }

    private static void testRecordTimeDrivesReminderRecalculation() {
        long admission = NOW - 30L * HOUR;
        PatientRecord critical = patient("critical_rt", "1床", "甲", admission,
                PatientRecord.SEVERITY_CRITICAL);
        critical.historyConfirmSigned = true;
        addConfirmed(critical, "first_course", admission + HOUR, NOW);
        addConfirmed(critical, "admission_record", admission + 2L * HOUR, NOW);
        addConfirmed(critical, "senior_rounds", admission + 3L * HOUR, NOW);
        addConfirmed(critical, "daily_progress", admission + 5L * HOUR, NOW - 1L * HOUR);
        ReminderItem daily = findRule(ClinicalReminderEngine.evaluate(critical, NOW), "DAILY_PROGRESS_FREQUENCY");
        assertNotNull(daily, "critical daily interval is anchored to clinical record time");
        assertTrue(Math.abs(daily.remainingHours + 1.0) < 0.0001,
                "due 24 hours after the selected clinical time and one hour overdue");

        PatientRecord fresh = patient("fresh_rt", "2床", "乙", admission,
                PatientRecord.SEVERITY_CRITICAL);
        fresh.historyConfirmSigned = true;
        addConfirmed(fresh, "first_course", admission + HOUR, NOW);
        addConfirmed(fresh, "admission_record", admission + 2L * HOUR, NOW);
        addConfirmed(fresh, "senior_rounds", admission + 3L * HOUR, NOW);
        addConfirmed(fresh, "daily_progress", admission + 20L * HOUR, NOW - 1L * HOUR);
        assertNull(findRule(ClinicalReminderEngine.evaluate(fresh, NOW), "DAILY_PROGRESS_FREQUENCY"),
                "recent clinical record time resets interval even when saved later");

        long stageNow = admission + 740L * HOUR;
        PatientRecord staged = patient("staged_rt", "3床", "丙", admission, PatientRecord.SEVERITY_STABLE);
        staged.historyConfirmSigned = true;
        addConfirmed(staged, "first_course", admission + HOUR, stageNow);
        addConfirmed(staged, "admission_record", admission + 2L * HOUR, stageNow);
        addConfirmed(staged, "stage_summary", admission + 10L * HOUR, stageNow);
        assertNotNull(findRule(ClinicalReminderEngine.evaluate(staged, stageNow), "STAGE_SUMMARY_30D"),
                "30-day stage cycle is recalculated from record time, not current save time");

        PatientRecord postop = patient("postop_rt", "4床", "丁", admission,
                PatientRecord.SEVERITY_STABLE);
        postop.surgeryAtMs = admission + 50L * HOUR;
        postop.operationGrade = 2;
        addConfirmed(postop, "first_course", admission + HOUR, NOW);
        addConfirmed(postop, "admission_record", admission + 2L * HOUR, NOW);
        addConfirmed(postop, "preop_discussion", admission + 50L * HOUR - MINUTE, NOW);
        addConfirmed(postop, "operation_note", admission + 50L * HOUR - MINUTE, NOW);
        addConfirmed(postop, "postop_first_course", admission + 50L * HOUR + MINUTE, NOW);
        long justAfterSurgery = admission + 50L * HOUR + 2L * MINUTE;
        List<ReminderItem> postopReminders = ClinicalReminderEngine.evaluate(postop, justAfterSurgery);
        assertNull(findRule(postopReminders, "PREOP_DISCUSSION_BEFORE_SURGERY"), "preop record before surgery clears redline");
        assertNotNull(findRule(postopReminders, "OPERATION_RECORD_24H"),
                "operation note recorded before surgery cannot clear postoperative deadline");
        assertNull(findRule(postopReminders, "SURGEON_PREPOSTOP_24H"), "valid postop first course clears its redline");

        PatientRecord discharged = patient("discharged_rt", "5床", "戊", admission,
                PatientRecord.SEVERITY_STABLE);
        discharged.status = PatientRecord.STATUS_DISCHARGED;
        discharged.dischargedAtMs = admission + 100L * HOUR;
        addConfirmed(discharged, "first_course", admission + HOUR, NOW - 2L * HOUR);
        addConfirmed(discharged, "admission_record", admission + 2L * HOUR, NOW - 2L * HOUR);
        addConfirmed(discharged, "discharge_record", admission + 99L * HOUR, NOW - HOUR);
        assertNotNull(findRule(ClinicalReminderEngine.evaluate(discharged, dischargeEvalNow(discharged)),
                "DISCHARGE_OR_DEATH_24H"), "pre-discharge record time cannot clear discharge redline");
        discharged.records.get(discharged.records.size() - 1)
                .setRecordTime(admission + 100L * HOUR + MINUTE);
        assertNull(findRule(ClinicalReminderEngine.evaluate(discharged, dischargeEvalNow(discharged)),
                "DISCHARGE_OR_DEATH_24H"), "post-discharge record time clears the redline");
    }

    private static long dischargeEvalNow(PatientRecord patient) {
        return patient.dischargedAtMs + 2L * HOUR;
    }

    private static void testPromptAndHeaderRecordTime() {
        String selectedText = "2026-12-24 09:30";
        long selected = RecordTimeValidator.parse(selectedText);
        String zh = MedicalPromptBuilder.buildUserPrompt("daily_progress", "zh", "胸痛3天，AST 42 U/L",
                "昨日记录", false, selected);
        String en = MedicalPromptBuilder.buildPrompt("daily_progress", "en", "Chest pain for 3 days; AST 42",
                "Previous note", false, selectedText).userPrompt;
        assertTrue(zh.contains(selectedText) && zh.contains("文书头时间"), "Chinese prompt carries selected time");
        assertTrue(zh.contains("胸痛3天，AST 42 U/L") && zh.contains("昨日记录"),
                "Chinese prompt preserves clinical facts and history");
        assertTrue(en.contains(selectedText) && en.contains("RECORD TIME"), "English prompt carries selected time");
        assertTrue(en.contains("Chest pain for 3 days; AST 42") && en.contains("Previous note"),
                "English prompt preserves clinical facts and history");

        String old = "病历书写时间：2020-01-01 00:00\n姓名：张伟\n入院时间：2026-12-20 08:00\n【主诉】胸痛3天";
        String updated = MedicalPromptBuilder.applyRecordTimeToDocumentHeader(old, selected);
        assertTrue(updated.startsWith("病历书写时间：2026-12-24 09:30\n"), "only header time is replaced");
        assertTrue(updated.endsWith("姓名：张伟\n入院时间：2026-12-20 08:00\n【主诉】胸痛3天"),
                "body and legitimate clinical times remain byte-for-byte intact");

        String bodyOnly = "姓名：张伟\n入院时间：2026-12-20 08:00\n【现病史】胸痛3天";
        String prepended = MedicalPromptBuilder.applyRecordTimeToDocumentHeader(bodyOnly, selected);
        assertEquals("病历书写时间：2026-12-24 09:30\n" + bodyOnly, prepended,
                "missing header is prepended without changing body");
        assertEquals(bodyOnly, MedicalPromptBuilder.applyRecordTimeToDocumentHeader(bodyOnly, 0L),
                "no selected time leaves content untouched");

        StringBuilder laterNarrative = new StringBuilder("入院记录\n");
        for (int i = 0; i < 8; i++) laterNarrative.append("第").append(i + 1).append("行说明\n");
        String bodyWithLaterTime = laterNarrative.append("记录时间：2026-12-20 10:00 为临床事件时间").toString();
        assertEquals("病历书写时间：2026-12-24 09:30\n" + bodyWithLaterTime,
                MedicalPromptBuilder.applyRecordTimeToDocumentHeader(bodyWithLaterTime, selected),
                "similar labels in the narrative are preserved instead of being overwritten");
    }

    private static void testBrandVersionAndBleCompatibility() {
        assertEquals("MedPulse-HID", BleDeviceMatcher.APP_BRAND_NAME, "canonical core brand");
        for (String legacyName : Arrays.asList("MedPulse-HID", "medpulse-HID", "MEDPULSE-HID",
                "MedPulse-HID-S3", "BLE-Typer-S3", "BLE-Typer", "medpulse～HID")) {
            assertTrue(BleDeviceMatcher.matches(legacyName, Collections.emptyList()),
                    "legacy/canonical BLE name remains discoverable: " + legacyName);
        }
        assertTrue(BleDeviceMatcher.matches("custom-board", Collections.singletonList(
                BleDeviceMatcher.SHARED_SERVICE_UUID)), "shared UUID remains discoverable");
        assertTrue(BleDeviceMatcher.matches("custom-board", Collections.singletonList(
                BleDeviceMatcher.LEGACY_NUS_SERVICE_UUID)), "legacy NUS UUID remains discoverable");

        try {
            String manifest = readRepoText("android-app/AndroidManifest.xml",
                    "ble-hid-typer/android-app/AndroidManifest.xml");
            String strings = readRepoText("android-app/res/values/strings.xml",
                    "ble-hid-typer/android-app/res/values/strings.xml");
            String build = readRepoText("android-app/build_apk.ps1",
                    "ble-hid-typer/android-app/build_apk.ps1");
            String firmware = readRepoText("firmware/src/hal/board_profile.h",
                    "ble-hid-typer/firmware/src/hal/board_profile.h");
            String boards = readRepoText("firmware/BOARDS.md", "ble-hid-typer/firmware/BOARDS.md");
            String sources = readRepoText("android-app/assets/DATA_SOURCES.md",
                    "ble-hid-typer/android-app/assets/DATA_SOURCES.md");

            assertTrue(manifest.contains("android:versionCode=\"8\""), "manifest versionCode is 8");
            assertTrue(manifest.contains("android:versionName=\"0.8.0\""), "manifest versionName is 0.8.0");
            assertTrue(manifest.contains("android:label=\"MedPulse-HID\""), "all launcher labels use canonical brand");
            assertFalse(manifest.contains("medpulse～HID") || manifest.contains("medpulse-HID"),
                    "manifest has no legacy brand");
            assertTrue(strings.contains("<string name=\"app_name\">MedPulse-HID</string>"), "app_name renamed");
            assertTrue(build.contains("MedPulse-HID.apk"), "build output is canonically named");
            assertTrue(build.contains("CN=MedPulse-HID"), "signing certificate identity is canonical");

            int defaultAdv = firmware.indexOf("#define BLE_ADVERTISED_NAME \"BLE-Typer-S3\"");
            assertTrue(defaultAdv >= 0, "default ST7735 board keeps legacy broadcast for deployed hardware");
            assertTrue(firmware.contains("#define BLE_ADVERTISED_NAME \"MedPulse-HID\""),
                    "new board profiles expose the canonical name");
            assertFalse(firmware.contains("medpulse-HID"), "firmware config has no lowercase legacy brand");
            for (String pin : Arrays.asList("ST7735_SCLK 10", "ST7735_MOSI 11", "ST7735_CS 12",
                    "ST7735_DC 13", "ST7735_RST 14", "ST7735_BL 21", "ST7735_SPI_HZ 40000000")) {
                assertTrue(firmware.contains(pin), "default ST7735 wiring remains unchanged: " + pin);
            }
            assertTrue(boards.contains("`MedPulse-HID`") && boards.contains("`BLE-Typer-S3`"),
                    "board matrix documents canonical and legacy broadcast names");
            assertFalse(boards.contains("`medpulse-HID`"), "board matrix no longer presents lowercase legacy brand");
            assertTrue(sources.contains("MedPulse-HID.apk"), "asset source document uses canonical APK name");
            assertFalse(sources.contains("BLE-Typer-S3.apk"), "asset source document has no legacy APK filename");
        } catch (IOException e) {
            throw new AssertionError("Cannot read brand/config files", e);
        }
    }

    private static void testPatientStoreSourceContract() {
        String store;
        try {
            store = readRepoText("android-app/src/com/bletyper/app/PatientStore.java",
                    "ble-hid-typer/android-app/src/com/bletyper/app/PatientStore.java");
        } catch (IOException e) {
            throw new AssertionError("Cannot read PatientStore.java", e);
        }
        assertTrue(store.contains("public String recordTime;"), "DocRecord exposes canonical recordTime");
        assertTrue(store.contains("public long recordTimeMillis;"), "DocRecord exposes record millis");
        assertTrue(store.contains("public boolean isBackfill;"), "DocRecord exposes backfill flag");
        assertTrue(store.contains("public boolean starred = false;"), "Patient exposes starred");
        assertTrue(store.contains("docTypeDraftRecordTimeMillis"), "per-doc draft time map is present");
        assertTrue(store.contains("docTypeDraftBackfill"), "per-doc draft backfill map is present");
        assertTrue(store.contains("p.starred = o.optBoolean(\"starred\", false);"), "local JSON loads starred");
        assertTrue(store.contains("object.put(\"starred\", p.starred);"), "local JSON saves starred");
        assertTrue(store.contains("record.docTypeDraftRecordTimeMillis = copyDraftRecordTimes"),
                "legacy-to-pure bridge copies draft times");
        assertTrue(store.contains("patient.docTypeDraftBackfill = copyDraftBackfill"),
                "pure-to-legacy bridge copies backfill flags");
        assertTrue(store.contains("public synchronized DocRecord archiveDocument("),
                "archive API accepts an explicit clinical timestamp");
        assertTrue(store.contains("recordTimeMillis, isBackfill"), "archive forwards record metadata to DocRecord");
        assertTrue(store.contains("MedicalPromptBuilder.applyRecordTimeToDocumentHeader("),
                "archive aligns the header with the selected time without replacing body text");
    }

    private static PatientRecord patient(String id, String bed, String name, long admission, String severity) {
        PatientRecord patient = new PatientRecord();
        patient.id = id;
        patient.bedNo = bed;
        patient.name = name;
        patient.createdAtMs = admission;
        patient.admissionAtMs = admission;
        patient.severityLevel = severity;
        patient.status = PatientRecord.STATUS_ADMITTED;
        return patient;
    }

    private static PatientRecord yellowOnlyPatient(String id, String bed, String name, long admission) {
        PatientRecord patient = patient(id, bed, name, admission, PatientRecord.SEVERITY_STABLE);
        addConfirmed(patient, "first_course", admission + MINUTE, NOW);
        addConfirmed(patient, "admission_record", admission + 2L * MINUTE, NOW);
        return patient;
    }

    private static PatientRecord clearedPatient(String id, String bed, String name, long admission) {
        PatientRecord patient = yellowOnlyPatient(id, bed, name, admission);
        patient.historyConfirmSigned = true;
        addConfirmed(patient, "senior_rounds", admission + 3L * MINUTE, NOW);
        return patient;
    }

    private static ClinicalDoc addConfirmed(PatientRecord patient, String docType, long recordTime,
                                            long storedClock) {
        ClinicalDoc doc = new ClinicalDoc("doc_" + patient.id + "_" + patient.records.size(), docType,
                docType, "已确认记录", storedClock, storedClock, 0);
        doc.recordTimeMillis = recordTime;
        doc.recordTime = RecordTimeValidator.format(recordTime);
        patient.records.add(doc);
        return doc;
    }

    private static PatientReminderSummary findSummary(List<PatientReminderSummary> summaries, String id) {
        for (PatientReminderSummary summary : summaries) {
            if (id.equals(summary.patientId)) return summary;
        }
        throw new AssertionError("Missing summary " + id);
    }

    private static ReminderItem findRule(List<ReminderItem> items, String ruleId) {
        for (ReminderItem item : items) {
            if (ruleId.equals(item.ruleId)) return item;
        }
        return null;
    }

    private static void assertIds(List<PatientReminderSummary> actual, String... expected) {
        List<String> ids = new ArrayList<>();
        for (PatientReminderSummary summary : actual) ids.add(summary.patientId);
        assertEquals(Arrays.asList(expected), ids, "patient order or filter result");
    }

    private static Issue requireIssue(ValidationResult result, String code, Level level) {
        for (Issue issue : result.issues) {
            if (code.equals(issue.code)) {
                assertEquals(level, issue.level, "issue level for " + code);
                assertFalse(result.isSaveBlocked(), "issue must not block save");
                return issue;
            }
        }
        throw new AssertionError("Missing issue " + code);
    }

    private static void assertLateInfo(PatientRecord patient, String docType, long recordTime,
                                       String code, String zhWindow, String enWindow) {
        ValidationResult result = RecordTimeValidator.validate(patient, docType, recordTime, false, NOW);
        Issue issue = requireIssue(result, code, Level.INFO);
        assertTrue(issue.messageZh.contains(zhWindow) && issue.messageZh.contains("补记"),
                "Chinese late-entry guidance for " + code);
        assertTrue(issue.messageEn.toLowerCase(Locale.ROOT).contains("late entry")
                && issue.messageEn.contains(enWindow), "English late-entry guidance for " + code);
        assertFalse(result.isSaveBlocked(), "late-entry guidance never blocks saving");
    }

    private static BackupPayload encodedLegacyShape() {
        PatientRecord patient = patient("old", "01床", "旧患者", 100L, PatientRecord.SEVERITY_STABLE);
        patient.records.add(new ClinicalDoc("old_doc", "daily_progress", "日常病程记录", "旧内容",
                200L, 900L, 0));
        BackupPayload payload = new BackupPayload();
        payload.exportedAtMs = 1000L;
        payload.patients = new ArrayList<>(Collections.singletonList(patient));
        payload.customTemplates = new ArrayList<>();
        payload.preferences = new BackupPayload.Preferences("clinical_blue", false);
        return payload;
    }

    private static String readRepoText(String... candidates) throws IOException {
        for (String candidate : candidates) {
            Path path = Paths.get(candidate);
            if (Files.isRegularFile(path)) {
                return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
            }
        }
        throw new IOException("Cannot locate " + Arrays.toString(candidates));
    }
}

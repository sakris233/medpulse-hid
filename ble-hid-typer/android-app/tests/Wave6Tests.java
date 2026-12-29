package com.bletyper.app.tests;

import com.bletyper.app.AiMedicalClient;
import com.bletyper.app.ai.BatchRoundSplitter;
import com.bletyper.app.ai.BatchRoundSplitter.BatchEntry;
import com.bletyper.app.ai.BatchRoundSplitter.BatchPrompt;
import com.bletyper.app.ai.BatchRoundSplitter.BatchResult;
import com.bletyper.app.ai.BatchRoundSplitter.BatchRoundParseException;
import com.bletyper.app.ai.BatchRoundSplitter.UnmatchedSegment;
import com.bletyper.app.ai.MedicalPromptBuilder;
import com.bletyper.app.ai.SimpleJson;
import com.bletyper.app.model.ApiProviderPreset;
import com.bletyper.app.model.ClinicalDoc;
import com.bletyper.app.model.ClinicalDocCatalog;
import com.bletyper.app.model.ClinicalDocCatalog.ClinicalDocumentSpec;
import com.bletyper.app.model.ClinicalDocCatalog.DocumentGroup;
import com.bletyper.app.model.ClinicalReminderEngine;
import com.bletyper.app.model.ClinicalReminderEngine.ReminderItem;
import com.bletyper.app.model.ClinicalReminderEngine.Severity;
import com.bletyper.app.model.HisSectionEngine;
import com.bletyper.app.model.HisSectionEngine.HisSection;
import com.bletyper.app.model.PatientRecord;
import com.bletyper.app.model.TypingTextSanitizer;
import com.bletyper.app.model.UiStrings;
import com.bletyper.app.model.YellowMarkEngine;
import com.bletyper.app.store.BackupPayload;
import com.bletyper.app.store.LocalBackupCodec;

import com.sun.net.httpserver.HttpServer;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;

import static com.bletyper.app.tests.TestAssert.assertEquals;
import static com.bletyper.app.tests.TestAssert.assertFalse;
import static com.bletyper.app.tests.TestAssert.assertNotNull;
import static com.bletyper.app.tests.TestAssert.assertNull;
import static com.bletyper.app.tests.TestAssert.assertTrue;
import static com.bletyper.app.tests.TestAssert.fail;

/** Wave 6: clinical catalog, bilingual safeguards, reminders, batch attribution and v0.7 data. */
public final class Wave6Tests {
    private static final long HOUR = 3_600_000L;
    private static final long T = 1_800_000_000_000L;

    private Wave6Tests() {
    }

    public static void registerAll(BiConsumer<String, Runnable> registrar) {
        registrar.accept("Wave6 clinical catalog has 20 bilingual pinned-controlled documents", Wave6Tests::testCatalogCoverage);
        registrar.accept("Wave6 catalog legacy aliases and deterministic unknown mapping", Wave6Tests::testCatalogLegacyMapping);
        registrar.accept("Wave6 catalog resolves combined co-signed document names", Wave6Tests::testCatalogCombinedDocTypeResolution);
        registrar.accept("Wave6 reminders fixed admission rescue invasive and discharge deadlines", Wave6Tests::testFixedDeadlineReminders);
        registrar.accept("Wave6 reminders combined confirmed document clears both core redlines", Wave6Tests::testCombinedConfirmedDocumentReminders);
        registrar.accept("Wave6 reminders senior rounds daily frequency and recurrence", Wave6Tests::testRoundAndProgressReminders);
        registrar.accept("Wave6 reminders preoperative MDT surgery and surgeon rounds", Wave6Tests::testPerioperativeReminders);
        registrar.accept("Wave6 reminders history confirmation stage summary and transfusion", Wave6Tests::testAmberAndStagedReminders);
        registrar.accept("Wave6 yellow engine mixed Chinese and English markers", Wave6Tests::testMixedMarkerEngine);
        registrar.accept("Wave6 HIS engine parses every catalog skeleton heading", Wave6Tests::testAllCatalogSkeletonHeadings);
        registrar.accept("Wave6 HIS engine English heading forms offsets and replacement", Wave6Tests::testEnglishHeadingFormsAndOffsets);
        registrar.accept("Wave6 batch prompt roster and attribution safety guards", Wave6Tests::testBatchPromptAndAttribution);
        registrar.accept("Wave6 batch parsing tolerates fences prose and rejects malformed JSON", Wave6Tests::testBatchParsingAndSanitization);
        registrar.accept("Wave6 backup v0.6 defaults and v0.7 exact roundtrip", Wave6Tests::testBackupCompatibilityAndV07Roundtrip);
        registrar.accept("Wave6 backup new-field merge replace and deep-copy isolation", Wave6Tests::testBackupQualityFieldMerge);
        registrar.accept("Wave6 prompt builder bilingual catalog contract and UiStrings", Wave6Tests::testBilingualPromptAndUiStrings);
        registrar.accept("Wave6 batch client loopback redaction callback and missing-key safety", () -> {
            try {
                testBatchClientEndToEnd();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static void testCatalogCoverage() {
        List<ClinicalDocumentSpec> specs = ClinicalDocCatalog.all();
        List<DocumentGroup> groups = ClinicalDocCatalog.groups();
        assertEquals(20, specs.size(), "exactly twenty standard templates");
        assertEquals(5, groups.size(), "exactly five groups");
        assertEquals(6, ClinicalDocCatalog.pinned().size(), "exactly six pinned templates");
        assertEquals(20, uniqueIds(specs).size(), "document IDs must be unique");
        assertEquals(5, uniqueGroupIds(groups).size(), "group IDs must be unique");

        List<String> expectedGroups = Arrays.asList("ADMISSION", "PROGRESS", "CONSULT_URGENT",
                "PERIOPERATIVE", "DISCHARGE_COMM");
        assertEquals(expectedGroups, groupIds(groups), "group IDs and stable order");
        assertEquals(Arrays.asList(2, 5, 6, 4, 3), groupSizes(groups), "5 groups covering 20 documents");
        assertEquals(Arrays.asList("admission_record", "first_course", "daily_progress",
                        "senior_rounds", "operation_note", "discharge_record"), pinnedIds(),
                "pinned templates are exactly the six high-frequency documents");

        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("admission_record", "ADMISSION");
        expected.put("short_stay_24h", "ADMISSION");
        expected.put("first_course", "PROGRESS");
        expected.put("daily_progress", "PROGRESS");
        expected.put("senior_rounds", "PROGRESS");
        expected.put("stage_summary", "PROGRESS");
        expected.put("handover_transfer", "PROGRESS");
        expected.put("consultation_note", "CONSULT_URGENT");
        expected.put("critical_value_note", "CONSULT_URGENT");
        expected.put("rescue_cpr_note", "CONSULT_URGENT");
        expected.put("invasive_procedure_note", "CONSULT_URGENT");
        expected.put("transfusion_note", "CONSULT_URGENT");
        expected.put("difficult_case_discussion", "CONSULT_URGENT");
        expected.put("preop_summary", "PERIOPERATIVE");
        expected.put("preop_discussion", "PERIOPERATIVE");
        expected.put("operation_note", "PERIOPERATIVE");
        expected.put("postop_first_course", "PERIOPERATIVE");
        expected.put("discharge_record", "DISCHARGE_COMM");
        expected.put("patient_communication_note", "DISCHARGE_COMM");
        expected.put("death_record_discussion", "DISCHARGE_COMM");

        for (ClinicalDocumentSpec spec : specs) {
            assertEquals(expected.get(spec.id), spec.groupId, "group assignment for " + spec.id);
            assertEquals(spec, ClinicalDocCatalog.findById(spec.id), "lookup by ID for " + spec.id);
            assertTrue(notBlank(spec.titleZh) && notBlank(spec.titleEn), spec.id + " bilingual title");
            assertTrue(notBlank(spec.skeletonZh) && notBlank(spec.skeletonEn), spec.id + " bilingual skeleton");
            assertTrue(spec.inquiryPromptsZh.size() >= 4 && spec.inquiryPromptsZh.size() <= 8,
                    spec.id + " Chinese prompt-card count");
            assertTrue(spec.inquiryPromptsEn.size() >= 4 && spec.inquiryPromptsEn.size() <= 8,
                    spec.id + " English prompt-card count");
            assertEquals(spec.inquiryPromptsZh.size(), spec.inquiryPromptsEn.size(),
                    spec.id + " paired prompt cards");
            assertFalse(spec.qcRedlinesZh.isEmpty() || spec.qcRedlinesEn.isEmpty(),
                    spec.id + " bilingual QC redlines");
            assertTrue(notBlank(spec.timeRuleZh) && notBlank(spec.timeRuleEn), spec.id + " bilingual time rule");
            for (String text : allText(spec)) {
                assertTrue(notBlank(text), spec.id + " must not contain blank rule text");
                assertFalse(text.contains("http://") || text.contains("https://"),
                        "catalog must not embed external URLs or branded provenance");
            }
        }
        assertTrue(ClinicalDocCatalog.getById(null) == null, "null ID lookup is null");
        assertTrue(ClinicalDocCatalog.resolve("not-a-real-doc") == null, "unknown resolve is null");
    }

    private static void testCatalogLegacyMapping() {
        assertEquals("admission_record", ClinicalDocCatalog.resolveDocTypeId("入院记录"));
        assertEquals("first_course", ClinicalDocCatalog.resolveDocTypeId("首次病程"));
        assertEquals("first_course", ClinicalDocCatalog.resolveDocTypeId("首次病程记录"));
        assertEquals("first_course", ClinicalDocCatalog.resolveDocTypeId("Initial Progress Note"));
        assertEquals("daily_progress", ClinicalDocCatalog.resolveDocTypeId("日常病程"));
        assertEquals("daily_progress", ClinicalDocCatalog.resolveDocTypeId("Daily Progress Note"));
        assertEquals("senior_rounds", ClinicalDocCatalog.resolveDocTypeId("主任医师查房"));
        assertEquals("senior_rounds", ClinicalDocCatalog.resolveDocTypeId("主任医师查房记录"));
        assertEquals("senior_rounds", ClinicalDocCatalog.resolveDocTypeId("上级医师查房记录"));
        assertEquals("discharge_record", ClinicalDocCatalog.resolveDocTypeId("出院记录"));
        assertEquals("discharge_record", ClinicalDocCatalog.resolveDocTypeId("Discharge Summary"));
        assertEquals("operation_note", ClinicalDocCatalog.resolveDocTypeId("手术记录"));
        assertEquals("operation_note", ClinicalDocCatalog.resolveDocTypeId("Operative Note"));
        assertEquals("preop_summary", ClinicalDocCatalog.resolveDocTypeId("术前小结"));
        assertEquals("stage_summary", ClinicalDocCatalog.resolveDocTypeId("阶段小结"));
        assertEquals("consultation_note", ClinicalDocCatalog.resolveDocTypeId("会诊记录"));
        assertEquals("rescue_cpr_note", ClinicalDocCatalog.resolveDocTypeId("抢救记录"));
        assertEquals("transfusion_note", ClinicalDocCatalog.resolveDocTypeId("输血记录"));
        assertEquals("invasive_procedure_note", ClinicalDocCatalog.resolveDocTypeId("有创操作记录"));
        assertEquals("critical_value_note", ClinicalDocCatalog.resolveDocTypeId("Critical Value Note"));
        assertEquals("patient_communication_note",
                ClinicalDocCatalog.resolveDocTypeId("Patient-Family Communication Note"));
        assertEquals("death_record_discussion",
                ClinicalDocCatalog.resolveDocTypeId("Death Note & Mortality Review"));

        ClinicalDocCatalog.LegacyResolution unknown = ClinicalDocCatalog.resolveLegacy("  自定义旧类型  ");
        assertFalse(unknown.resolved, "unknown mapping stays unresolved");
        assertNull(unknown.spec, "unknown mapping has no spec");
        assertEquals("自定义旧类型", unknown.inputName, "original name is preserved losslessly");
        assertEquals("自定义旧类型", unknown.docTypeId, "unknown name is never coerced");
        assertEquals("自定义旧类型", ClinicalDocCatalog.resolveDocTypeId(" 自定义旧类型 "),
                "unknown resolution is deterministic and non-throwing");
        assertEquals("", ClinicalDocCatalog.resolveDocTypeId(null), "null maps to empty safely");
    }

    private static void testCatalogCombinedDocTypeResolution() {
        Map<String, String> required = new LinkedHashMap<>();
        required.put("主任查房", "senior_rounds");
        required.put("主任医师查房", "senior_rounds");
        required.put("首次病程", "first_course");
        required.put("日常病程", "daily_progress");
        required.put("入院记录", "admission_record");
        required.put("出院记录", "discharge_record");
        for (Map.Entry<String, String> entry : required.entrySet()) {
            String input = entry.getKey();
            String expected = entry.getValue();
            ClinicalDocumentSpec spec = ClinicalDocCatalog.resolve(input);
            assertNotNull(spec, input + " resolves through resolve");
            assertEquals(expected, spec.id, input + " canonical ID through resolve");
            assertEquals(expected, ClinicalDocCatalog.resolveDocTypeId(input),
                    input + " canonical ID through resolveDocTypeId");
            assertEquals(Collections.singletonList(expected),
                    ClinicalDocCatalog.resolveAllDocTypeIds(input),
                    input + " canonical ID through resolveAllDocTypeIds");
        }

        List<String> admissionFirst = Arrays.asList("admission_record", "first_course");
        assertEquals(admissionFirst,
                ClinicalDocCatalog.resolveAllDocTypeIds("入院记录 + 首次病程"),
                "Chinese combined document resolves in input order");
        assertEquals(admissionFirst,
                ClinicalDocCatalog.resolveAllDocTypeIds("Admission Note + Initial Progress Note"),
                "English combined document resolves in input order");
        assertEquals(Arrays.asList("first_course", "admission_record"),
                ClinicalDocCatalog.resolveAllDocTypeIds("首次病程＋入院记录"),
                "full-width plus separates documents");
        assertEquals(Arrays.asList("daily_progress", "senior_rounds"),
                ClinicalDocCatalog.resolveAllDocTypeIds("日常病程/主任查房"),
                "slash separates documents");
        assertEquals(Arrays.asList("senior_rounds", "admission_record"),
                ClinicalDocCatalog.resolveAllDocTypeIds("主任医师查房、入院记录"),
                "Chinese enumeration comma separates documents");
        assertEquals(Arrays.asList("admission_record", "daily_progress"),
                ClinicalDocCatalog.resolveAllDocTypeIds("入院记录 & 日常病程"),
                "ampersand separates documents");
        assertEquals(Arrays.asList("admission_record", "first_course", "daily_progress"),
                ClinicalDocCatalog.resolveAllDocTypeIds(
                        "入院记录 + 首次病程 + Admission Note / daily_progress"),
                "combined duplicates keep only the first occurrence");
        assertEquals(Arrays.asList("admission_record", "daily_progress"),
                ClinicalDocCatalog.resolveAllDocTypeIds(" + 未知记录 + 入院记录 ＋ 、日常病程 / "),
                "unknown and empty combined segments are skipped");
        assertEquals(Collections.emptyList(),
                ClinicalDocCatalog.resolveAllDocTypeIds("未知记录 + Unknown Note"),
                "entirely unknown combined input yields an empty list");
        assertEquals(Collections.emptyList(), ClinicalDocCatalog.resolveAllDocTypeIds(null),
                "null combined input yields an empty list");
        assertEquals(Collections.emptyList(), ClinicalDocCatalog.resolveAllDocTypeIds("  +  /  "),
                "blank combined input yields an empty list");
        assertEquals(Collections.singletonList("short_stay_24h"),
                ClinicalDocCatalog.resolveAllDocTypeIds("24小时入出院/死亡记录"),
                "existing single title containing slash stays intact");
        assertEquals(Collections.singletonList("rescue_cpr_note"),
                ClinicalDocCatalog.resolveAllDocTypeIds("Resuscitation & CPR Note"),
                "existing single alias containing ampersand stays intact");
    }

    private static void testFixedDeadlineReminders() {
        PatientRecord patient = patient("p_fixed", T);
        assertTrue(findRule(ClinicalReminderEngine.evaluate(patient, T + 7 * HOUR), "FIRST_COURSE_8H") != null,
                "first-course reminder is upcoming before eight hours");
        ReminderItem firstAtBoundary = findRule(ClinicalReminderEngine.evaluate(patient, T + 8 * HOUR), "FIRST_COURSE_8H");
        assertNotNull(firstAtBoundary);
        assertEquals(Severity.VETO_RED, firstAtBoundary.severity, "first course is veto red");
        assertEquals(0.0, firstAtBoundary.remainingHours, "exact eight-hour boundary has zero remaining");
        assertFalse(firstAtBoundary.overdue, "exact boundary is not overdue");
        assertEquals("first_course", firstAtBoundary.targetDocTypeId, "click target");
        patient.records.add(record("r1", "first_course", "", "完整首次病程", T + 2 * HOUR));
        assertNull(findRule(ClinicalReminderEngine.evaluate(patient, T + 9 * HOUR), "FIRST_COURSE_8H"),
                "matching confirmed doc clears first-course reminder");

        ReminderItem admissionAtBoundary = findRule(ClinicalReminderEngine.evaluate(patient, T + 24 * HOUR), "ADMISSION_RECORD_24H");
        assertNotNull(admissionAtBoundary);
        assertEquals(0.0, admissionAtBoundary.remainingHours, "admission deadline boundary");
        assertFalse(admissionAtBoundary.overdue, "admission boundary is not overdue");
        ReminderItem admissionOverdue = findRule(ClinicalReminderEngine.evaluate(patient, T + 27 * HOUR), "ADMISSION_RECORD_24H");
        assertEquals(-3.0, admissionOverdue.remainingHours, "three overdue hours");
        assertTrue(admissionOverdue.overdue, "past deadline is overdue");
        patient.records.add(titleRecord("r2", "入院记录", "完整入院记录", T + 23 * HOUR));
        assertNull(findRule(ClinicalReminderEngine.evaluate(patient, T + 27 * HOUR), "ADMISSION_RECORD_24H"),
                "legacy Chinese title clears admission reminder");

        PatientRecord rescue = patient("p_rescue", T);
        rescue.lastRescueAtMs = T + 100 * HOUR;
        ReminderItem rescueAtSix = findRule(ClinicalReminderEngine.evaluate(rescue, T + 106 * HOUR), "RESCUE_RECORD_6H");
        assertNotNull(rescueAtSix);
        assertEquals(0.0, rescueAtSix.remainingHours, "rescue six-hour boundary");
        assertEquals("rescue_cpr_note", rescueAtSix.targetDocTypeId, "rescue target");
        rescue.records.add(record("rr", "抢救记录", "Rescue Record", "完整抢救记录", T + 104 * HOUR));
        assertNull(findRule(ClinicalReminderEngine.evaluate(rescue, T + 106 * HOUR), "RESCUE_RECORD_6H"),
                "subsequent rescue record clears rule");

        PatientRecord invasive = patient("p_invasive", T);
        invasive.lastInvasiveOpAtMs = T + 100 * HOUR;
        ReminderItem invasiveAtEight = findRule(ClinicalReminderEngine.evaluate(invasive, T + 108 * HOUR), "INVASIVE_PROCEDURE_8H");
        assertNotNull(invasiveAtEight);
        assertEquals(0.0, invasiveAtEight.remainingHours, "invasive eight-hour boundary");
        assertEquals("invasive_procedure_note", invasiveAtEight.targetDocTypeId, "invasive target");
        invasive.records.add(record("ri", "Invasive Procedure Note", "", "完整有创操作记录", T + 107 * HOUR));
        assertNull(findRule(ClinicalReminderEngine.evaluate(invasive, T + 108 * HOUR), "INVASIVE_PROCEDURE_8H"),
                "English catalog title clears invasive reminder");

        PatientRecord discharged = patient("p_discharge", T);
        discharged.status = PatientRecord.STATUS_DISCHARGED;
        discharged.dischargedAtMs = T + 200 * HOUR;
        ReminderItem dischargeBoundary = findRule(ClinicalReminderEngine.evaluate(discharged, T + 224 * HOUR), "DISCHARGE_OR_DEATH_24H");
        assertNotNull(dischargeBoundary);
        assertEquals(0.0, dischargeBoundary.remainingHours, "discharge boundary is 24 hours later");
        assertEquals("discharge_record", dischargeBoundary.targetDocTypeId, "discharge click target");
        discharged.records.add(record("rd", "Death Note & Mortality Review", "", "死亡记录", T + 220 * HOUR));
        assertNull(findRule(ClinicalReminderEngine.evaluate(discharged, T + 224 * HOUR), "DISCHARGE_OR_DEATH_24H"),
                "death record is an accepted alternative completion");

        assertTrue(ClinicalReminderEngine.evaluate((PatientRecord) null, T).isEmpty(), "null patient is safe");
        assertTrue(ClinicalReminderEngine.evaluateAll((List<PatientRecord>) null, T).isEmpty(), "null list is safe");
    }

    private static void testCombinedConfirmedDocumentReminders() {
        String[] combinedNames = {
                "入院记录 + 首次病程",
                "Admission Note + Initial Progress Note"
        };
        for (String combinedName : combinedNames) {
            PatientRecord patient = patient("p_combined", T);
            patient.severityLevel = "STABLE";
            patient.historyConfirmSigned = false;
            patient.records.add(record("combined_doc", combinedName, "",
                    "合并病历内容完整，无待核项。", T + 3 * HOUR));

            List<ReminderItem> reminders = ClinicalReminderEngine.evaluate(patient, T + 73 * HOUR);
            assertNull(findRule(reminders, "ADMISSION_RECORD_24H"),
                    combinedName + " clears the admission-record redline");
            assertNull(findRule(reminders, "FIRST_COURSE_8H"),
                    combinedName + " clears the first-course redline");
            assertNotNull(findRule(reminders, "HISTORY_CONFIRMATION_48H"),
                    combinedName + " does not clear history confirmation");
            assertNotNull(findRule(reminders, "FIRST_SENIOR_ROUND"),
                    combinedName + " does not clear senior rounds");
            assertNotNull(findRule(reminders, "DAILY_PROGRESS_FREQUENCY"),
                    combinedName + " does not clear daily progress");
        }

        PatientRecord partial = patient("p_partial_combined", T);
        partial.records.add(record("partial_doc", "入院记录 + 未知旧类型", "",
                "合并病历内容完整，无待核项。", T + 3 * HOUR));
        List<ReminderItem> partialReminders = ClinicalReminderEngine.evaluate(partial, T + 9 * HOUR);
        assertNull(findRule(partialReminders, "ADMISSION_RECORD_24H"),
                "resolved combined segment clears its matching redline");
        assertNotNull(findRule(partialReminders, "FIRST_COURSE_8H"),
                "unknown combined segment does not clear the first-course redline");
        assertNotNull(findRule(partialReminders, "FIRST_SENIOR_ROUND"),
                "unknown combined segment does not clear unrelated reminders");
    }

    private static void testRoundAndProgressReminders() {
        PatientRecord typeD = patient("p_d", T);
        typeD.caseType = " D ";
        ReminderItem dAtTwelve = findRule(ClinicalReminderEngine.evaluate(typeD, T + 12 * HOUR), "FIRST_SENIOR_ROUND");
        assertNotNull(dAtTwelve);
        assertEquals(0.0, dAtTwelve.remainingHours, "D case senior boundary is twelve hours");
        ReminderItem dOverdue = findRule(ClinicalReminderEngine.evaluate(typeD, T + 13 * HOUR), "FIRST_SENIOR_ROUND");
        assertEquals(-1.0, dOverdue.remainingHours, "D case overdue after twelve hours");
        typeD.records.add(titleRecord("senior", "主任医师查房记录", "查房", T + 10 * HOUR));
        assertNull(findRule(ClinicalReminderEngine.evaluate(typeD, T + 13 * HOUR), "FIRST_SENIOR_ROUND"),
                "senior-rounds document clears reminder");

        PatientRecord typeA = patient("p_a", T);
        typeA.caseType = "A";
        ReminderItem aUpcoming = findRule(ClinicalReminderEngine.evaluate(typeA, T + 12 * HOUR), "FIRST_SENIOR_ROUND");
        assertNotNull(aUpcoming);
        assertEquals(36.0, aUpcoming.remainingHours, "non-D case has 36 hours remaining at hour twelve");
        ReminderItem aBoundary = findRule(ClinicalReminderEngine.evaluate(typeA, T + 48 * HOUR), "FIRST_SENIOR_ROUND");
        assertEquals(0.0, aBoundary.remainingHours, "non-D senior boundary is forty-eight hours");

        PatientRecord stable = patient("p_stable", T);
        assertNull(findRule(ClinicalReminderEngine.evaluate(stable, T + 72 * HOUR - 1), "DAILY_PROGRESS_FREQUENCY"),
                "stable daily reminder is absent one millisecond before threshold");
        ReminderItem stableDue = findRule(ClinicalReminderEngine.evaluate(stable, T + 72 * HOUR), "DAILY_PROGRESS_FREQUENCY");
        assertNotNull(stableDue);
        assertEquals(0.0, stableDue.remainingHours, "stable threshold is 72 hours");
        stable.records.add(record("daily", "Daily Progress Note", "", "病情稳定", T + 71 * HOUR));
        assertNull(findRule(ClinicalReminderEngine.evaluate(stable, T + 72 * HOUR), "DAILY_PROGRESS_FREQUENCY"),
                "newer daily progress resets stable interval");
        ReminderItem stableNext = findRule(ClinicalReminderEngine.evaluate(stable, T + 143 * HOUR), "DAILY_PROGRESS_FREQUENCY");
        assertNotNull(stableNext);
        assertEquals(0.0, stableNext.remainingHours, "reset interval runs from latest progress timestamp");

        PatientRecord serious = patient("p_serious", T);
        serious.severityLevel = "serious";
        assertEquals(0.0, findRule(ClinicalReminderEngine.evaluate(serious, T + 48 * HOUR), "DAILY_PROGRESS_FREQUENCY").remainingHours,
                "serious threshold is 48 hours");
        assertNull(findRule(ClinicalReminderEngine.evaluate(serious, T + 48 * HOUR - 1), "DAILY_PROGRESS_FREQUENCY"),
                "serious reminder absent before threshold");
        PatientRecord critical = patient("p_critical", T);
        critical.severityLevel = "critical";
        assertEquals(0.0, findRule(ClinicalReminderEngine.evaluate(critical, T + 24 * HOUR), "DAILY_PROGRESS_FREQUENCY").remainingHours,
                "critical threshold is 24 hours");
        ReminderItem criticalOverdue = findRule(ClinicalReminderEngine.evaluate(critical, T + 27 * HOUR), "DAILY_PROGRESS_FREQUENCY");
        assertEquals(-3.0, criticalOverdue.remainingHours, "critical overdue calculation");
        assertTrue(criticalOverdue.overdue, "critical missing note is overdue");
    }

    private static void testPerioperativeReminders() {
        long surgery = T + 96 * HOUR;
        PatientRecord gradeFour = patient("p_preop", T);
        gradeFour.surgeryAtMs = surgery;
        gradeFour.operationGrade = 4;
        ReminderItem mdt = findRule(ClinicalReminderEngine.evaluate(gradeFour, T + 90 * HOUR), "PREOP_MDT_GRADE4_BEFORE_SURGERY");
        assertNotNull(mdt);
        assertEquals(6.0, mdt.remainingHours, "preop deadline is surgery time");
        assertTrue(mdt.titleEn.contains("Grade-4 MDT") && mdt.detailZh.contains("四级MDT")
                        && mdt.detailEn.contains("four-level MDT"), "grade four adds explicit MDT redline");
        assertEquals("preop_discussion", mdt.targetDocTypeId, "MDT target is preop discussion");
        gradeFour.records.add(record("pre", "preop_discussion", "", "已完成四级MDT术前讨论", surgery - HOUR));
        assertNull(findRule(ClinicalReminderEngine.evaluate(gradeFour, T + 90 * HOUR), "PREOP_MDT_GRADE4_BEFORE_SURGERY"),
                "document completed before surgery clears MDT reminder");

        PatientRecord gradeTwo = patient("p_grade2", T);
        gradeTwo.surgeryAtMs = surgery;
        gradeTwo.operationGrade = 2;
        ReminderItem discussion = findRule(ClinicalReminderEngine.evaluate(gradeTwo, T + 90 * HOUR), "PREOP_DISCUSSION_BEFORE_SURGERY");
        assertNotNull(discussion);
        assertFalse(discussion.titleEn.contains("MDT"), "grade two does not claim grade-four MDT");
        gradeTwo.records.add(record("latepre", "preop_discussion", "", "术后才补术前讨论", surgery + 1));
        assertNotNull(findRule(ClinicalReminderEngine.evaluate(gradeTwo, surgery + 2), "PREOP_DISCUSSION_BEFORE_SURGERY"),
                "post-surgery note cannot clear before-surgery obligation");
        assertTrue(findRule(ClinicalReminderEngine.evaluate(gradeTwo, surgery + 2), "PREOP_DISCUSSION_BEFORE_SURGERY").overdue,
                "missing before-surgery record is overdue after surgery");

        PatientRecord surgeryPatient = patient("p_operation", T);
        surgeryPatient.surgeryAtMs = surgery;
        ReminderItem operation = findRule(ClinicalReminderEngine.evaluate(surgeryPatient, surgery + 24 * HOUR), "OPERATION_RECORD_24H");
        ReminderItem rounds = findRule(ClinicalReminderEngine.evaluate(surgeryPatient, surgery + 24 * HOUR), "SURGEON_PREPOSTOP_24H");
        assertNotNull(operation);
        assertNotNull(rounds);
        assertEquals(0.0, operation.remainingHours, "operation record boundary");
        assertEquals(0.0, rounds.remainingHours, "surgeon round boundary");
        assertEquals("operation_note", operation.targetDocTypeId, "operation target");
        assertEquals("postop_first_course", rounds.targetDocTypeId, "surgeon-round target");
        surgeryPatient.records.add(record("op", "operation_note", "", "手术记录", surgery + HOUR));
        assertNull(findRule(ClinicalReminderEngine.evaluate(surgeryPatient, surgery + 2 * HOUR), "OPERATION_RECORD_24H"),
                "operation note clears only operation obligation");
        assertNotNull(findRule(ClinicalReminderEngine.evaluate(surgeryPatient, surgery + 2 * HOUR), "SURGEON_PREPOSTOP_24H"),
                "unrelated operation note cannot clear surgeon-round obligation");
        surgeryPatient.records.add(record("postop", "postop_first_course", "", "术后病程与术者查房", surgery + 2 * HOUR));
        assertNull(findRule(ClinicalReminderEngine.evaluate(surgeryPatient, surgery + 3 * HOUR), "SURGEON_PREPOSTOP_24H"),
                "postoperative first-course record clears surgeon-round obligation");

        gradeTwo.operationGrade = 9;
        assertEquals(4, gradeTwo.getOperationGrade(), "operation grade clamps to four");
        gradeTwo.operationGrade = -3;
        assertEquals(0, gradeTwo.getOperationGrade(), "operation grade clamps to zero");
    }

    private static void testAmberAndStagedReminders() {
        PatientRecord patient = patient("p_amber", T);
        ReminderItem historyAtBoundary = findRule(ClinicalReminderEngine.evaluate(patient, T + 48 * HOUR), "HISTORY_CONFIRMATION_48H");
        assertNotNull(historyAtBoundary);
        assertEquals(Severity.QC_AMBER, historyAtBoundary.severity, "history confirmation is amber");
        assertEquals(0.0, historyAtBoundary.remainingHours, "history confirmation boundary is 48 hours");
        assertFalse(historyAtBoundary.overdue, "history boundary is not overdue");
        patient.historyConfirmSigned = true;
        assertNull(findRule(ClinicalReminderEngine.evaluate(patient, T + 48 * HOUR), "HISTORY_CONFIRMATION_48H"),
                "signed confirmation clears history reminder");

        PatientRecord staged = patient("p_stage", T);
        assertNull(findRule(ClinicalReminderEngine.evaluate(staged, T + 720 * HOUR - 1), "STAGE_SUMMARY_30D"),
                "stage summary absent before 720 hours");
        ReminderItem stageDue = findRule(ClinicalReminderEngine.evaluate(staged, T + 720 * HOUR), "STAGE_SUMMARY_30D");
        assertNotNull(stageDue);
        assertEquals(0.0, stageDue.remainingHours, "stage summary boundary is 720 hours");
        staged.records.add(record("stage", "stage_summary", "", "30天阶段小结", T + 720 * HOUR));
        assertNull(findRule(ClinicalReminderEngine.evaluate(staged, T + 720 * HOUR), "STAGE_SUMMARY_30D"),
                "stage summary clears current interval");
        ReminderItem secondStage = findRule(ClinicalReminderEngine.evaluate(staged, T + 1441 * HOUR), "STAGE_SUMMARY_30D");
        assertNotNull(secondStage);
        assertEquals(-1.0, secondStage.remainingHours, "next thirty-day interval recurs from latest summary");
        assertTrue(secondStage.overdue, "unwritten second stage summary is overdue");

        PatientRecord transfusion = patient("p_transfusion", T);
        transfusion.lastTransfusionAtMs = T + 100 * HOUR;
        assertNull(findRule(ClinicalReminderEngine.evaluate(transfusion, T + 123 * HOUR), "TRANSFUSION_OUTCOME_24_48H"),
                "transfusion evaluation reminder is quiet before 24 hours");
        ReminderItem windowOpen = findRule(ClinicalReminderEngine.evaluate(transfusion, T + 124 * HOUR), "TRANSFUSION_OUTCOME_24_48H");
        assertNotNull(windowOpen);
        assertEquals(24.0, windowOpen.remainingHours, "window opens at 24 hours with 24 hours remaining");
        assertFalse(windowOpen.overdue, "24-hour point is in window and not overdue");
        ReminderItem atFortyEight = findRule(ClinicalReminderEngine.evaluate(transfusion, T + 148 * HOUR), "TRANSFUSION_OUTCOME_24_48H");
        assertEquals(0.0, atFortyEight.remainingHours, "48-hour point is exact deadline");
        assertFalse(atFortyEight.overdue, "exact 48-hour boundary is not yet overdue");
        ReminderItem pastFortyEight = findRule(ClinicalReminderEngine.evaluate(transfusion, T + 149 * HOUR), "TRANSFUSION_OUTCOME_24_48H");
        assertEquals(-1.0, pastFortyEight.remainingHours, "overdue hour after 48 hours");
        assertTrue(pastFortyEight.overdue, "missing evaluation beyond 48 hours is overdue");
        assertEquals("transfusion_note", pastFortyEight.targetDocTypeId, "transfusion target");
        transfusion.records.add(record("tx_eval", "Transfusion Evaluation", "", "输血后疗效评价", T + 130 * HOUR));
        assertNull(findRule(ClinicalReminderEngine.evaluate(transfusion, T + 149 * HOUR), "TRANSFUSION_OUTCOME_24_48H"),
                "subsequent transfusion evaluation clears reminder");
    }

    private static void testMixedMarkerEngine() {
        String text = "A {{待核:甲}} B {{VERIFY:乙}} C {{待核:丙}} D {{VERIFY:丁}}";
        List<YellowMarkEngine.Segment> segments = YellowMarkEngine.parseSegments(text);
        assertEquals(8, segments.size(), "mixed markers produce four plain and four pending segments");
        assertEquals(4, YellowMarkEngine.countPending(text), "both marker types count");
        assertTrue(YellowMarkEngine.hasPending(text), "mixed pending detection");
        assertEquals(YellowMarkEngine.MarkerType.ZH, segments.get(1).getMarkerType(), "first is Chinese");
        assertEquals(YellowMarkEngine.MarkerType.EN, segments.get(3).getMarkerType(), "second is English");
        assertEquals(1, segments.get(3).getPendingIndex(), "shared deterministic pending index");

        assertEquals("A 甲 B {{VERIFY:乙}} C {{待核:丙}} D {{VERIFY:丁}}",
                YellowMarkEngine.confirmOne(text, 0), "confirm first Chinese marker by mixed order");
        String afterEnglish = YellowMarkEngine.confirmOne(text, 1);
        assertEquals("A {{待核:甲}} B 乙 C {{待核:丙}} D {{VERIFY:丁}}", afterEnglish,
                "confirm English marker while preserving other wrappers");
        assertEquals(YellowMarkEngine.MarkerType.EN, YellowMarkEngine.parseSegments(afterEnglish).get(5).getMarkerType(),
                "remaining English wrapper keeps its spelling");
        assertEquals("A 甲 B 乙 C 丙 D 丁", YellowMarkEngine.confirmAll(text), "confirmAll strips both");
        assertEquals("A 甲 B 乙 C 丙 D 丁", YellowMarkEngine.stripMarkersForTyping(text), "typing strip includes both");

        YellowMarkEngine.TypingGuardResult guard = YellowMarkEngine.checkBeforeTyping(text, 2);
        assertFalse(guard.canSendDirectly, "mixed pending blocks direct send");
        assertEquals(4, guard.getPendingCount(), "typing guard counts both types");
        assertEquals(Arrays.asList("甲", "乙"), guard.getPendingSnippets(), "ordered bilingual snippets");
        assertEquals("A 甲 B 乙 C 丙 D 丁", guard.getCleanText(), "typing guard yields plain text");

        String adjacent = "前{{待核:一}}{{VERIFY:二}}{{VERIFY:}}{{待核:三}}后";
        assertEquals(4, YellowMarkEngine.countPending(adjacent), "adjacent and empty mixed markers count");
        assertEquals("前一二三后", YellowMarkEngine.confirmAll(adjacent), "adjacent mixed markers strip cleanly");
        String unclosed = "前 {{VERIFY:未闭合 {{待核:内层}} 后";
        assertEquals(1, YellowMarkEngine.countPending(unclosed), "unclosed English outer leaves nested Chinese parsed");
        assertEquals("前 {{VERIFY:未闭合 内层 后", YellowMarkEngine.confirmAll(unclosed),
                "unclosed outer prefix remains verbatim without throwing");

        PatientRecord patient = patient("p_marks", T);
        patient.draftText = text;
        assertEquals(4, patient.totalPendingYellowCount(), "patient pending totals include English markers");
    }

    private static void testAllCatalogSkeletonHeadings() {
        for (ClinicalDocumentSpec spec : ClinicalDocCatalog.all()) {
            String zhDoc = skeletonWithBody(spec.skeletonZh, "】", "】\n正文");
            List<HisSection> zhSections = HisSectionEngine.parseSections(zhDoc);
            int zhHeadings = spec.skeletonZh.split("\\n", -1).length;
            assertEquals(zhHeadings, zhSections.size(), "all Chinese skeleton headings recognized for " + spec.id);
            for (HisSection section : zhSections) {
                assertEquals("正文", section.rawBody, "Chinese heading removed from rawBody for " + spec.id);
                assertEquals("正文", section.cleanBody, "Chinese heading removed from cleanBody for " + spec.id);
            }
            String enDoc = skeletonWithBody(spec.skeletonEn, "]", "]\nBody");
            List<HisSection> enSections = HisSectionEngine.parseSections(enDoc);
            int enHeadings = spec.skeletonEn.split("\\n", -1).length;
            assertEquals(enHeadings, enSections.size(), "all English skeleton headings recognized for " + spec.id);
            for (HisSection section : enSections) {
                assertEquals("Body", section.rawBody, "English heading removed from rawBody for " + spec.id);
                assertEquals("Body", section.cleanBody, "English heading removed from cleanBody for " + spec.id);
            }
        }
    }

    private static void testEnglishHeadingFormsAndOffsets() {
        String doc = "## [Chief Complaint]\n胸痛2小时\n"
                + "[History of Present Illness]\n活动后加重\n"
                + "Past Medical History: 既往体健\n"
                + "[Personal History]\n无特殊\n"
                + "## [Family History]\n无遗传病\n"
                + "Physical Examination: 心肺查体\n"
                + "[Specialist Examination]\n专科检查\n"
                + "Diagnostic Results: 白细胞正常\n"
                + "Case Summary:\n病例摘要\n"
                + "Assessment & Plan: 完善检查\n"
                + "Differential Diagnosis: 排除肺栓塞\n"
                + "Treatment Plan: 对症治疗\n"
                + "Hospital Course: 住院经过\n"
                + "Discharge Diagnosis: 冠心病\n"
                + "Discharge Medications: 阿司匹林\n"
                + "Discharge Instructions: 按期复诊\n"
                + "Preoperative Summary:\n术前小结\n"
                + "Operative Findings: 术中所见\n"
                + "Procedure Details: 操作细节\n"
                + "Resuscitation Timeline: 抢救时间线\n"
                + "Transfusion Evaluation: 输血评价";
        List<HisSection> sections = HisSectionEngine.parseSections(doc);
        assertEquals(21, sections.size(), "all required English headings recognized across three forms");
        for (HisSection section : sections) {
            assertFalse(section.rawBody.contains("## ["), "hashes and heading brackets cannot leak");
            assertFalse(section.rawBody.startsWith("[" + section.title), "title and brackets cannot leak");
            assertTrue(doc.startsWith(section.rawHeader, section.startOffset), "exact rawHeader offset");
            assertEquals(section.rawBody, doc.substring(section.getBodyStartOffset(), section.endOffset),
                    "exact rawBody offsets");
        }
        HisSection first = sections.get(0);
        String replaced = HisSectionEngine.replaceSectionBody(doc, first, "新主诉");
        assertTrue(replaced.startsWith("## [Chief Complaint]\n新主诉\n[History of Present Illness]"),
                "replaceSectionBody preserves heading and exact neighboring text");
        assertFalse(sections.get(1).rawBody.contains("History of Present Illness"), "colon body stays clean");
        assertEquals("活动后加重", sections.get(1).rawBody, "bracket heading body exact");
        assertEquals("既往体健", sections.get(2).rawBody, "colon heading body exact");

        String chineseGeneric = "【自定义栏目】\n正文";
        List<HisSection> generic = HisSectionEngine.parseSections(chineseGeneric);
        assertEquals(1, generic.size(), "existing generic Chinese bracket behavior remains");
        assertEquals("自定义栏目", generic.get(0).title, "generic Chinese title preserved");
        assertEquals("正文", generic.get(0).rawBody, "generic Chinese heading not leaked");
    }

    private static void testBatchPromptAndAttribution() {
        PatientRecord p1 = batchPatient("p1", "01床", "患者甲", "高", false);
        PatientRecord p2 = batchPatient("p2", "02床", "患者乙", "中", false);
        PatientRecord p3 = batchPatient("p3", "03床", "同名", "低", false);
        PatientRecord p4 = batchPatient("p4", "04床", "同名", "低", false);
        PatientRecord p5 = batchPatient("p5", "05床", "已出院", "低", true);
        List<PatientRecord> supplied = Arrays.asList(p1, p2, p3, p4, p5);
        BatchPrompt prompt = BatchRoundSplitter.buildPrompt("01床患者恢复良好。", supplied, "en");
        assertTrue(prompt.systemPrompt.contains("\"patientId\":\"...\""), "prompt contains durable schema");
        assertTrue(prompt.systemPrompt.contains("unmatchedSegments"), "prompt contains unmatched schema");
        assertTrue(prompt.systemPrompt.contains("p1") && prompt.systemPrompt.contains("p2"), "roster contains active IDs");
        assertTrue(prompt.systemPrompt.contains("severityLevel") && prompt.systemPrompt.contains("diagnosis"),
                "roster contains required clinical fields");
        assertTrue(prompt.systemPrompt.contains("p3") && prompt.systemPrompt.contains("p4"),
                "other active patients remain in roster");
        assertFalse(prompt.systemPrompt.contains("p5"), "discharged patient excluded from active roster");
        assertTrue(prompt.userPrompt.contains("01床患者恢复良好"), "transcript included in user prompt");
        assertEquals(prompt, prompt, "prompt object is stable");
        assertTrue(prompt.toString().contains("BatchPrompt"), "readable toString");

        List<Object> entries = new ArrayList<>();
        entries.add(entry(" p1 ", "", "", "HIGH", "excerpt one", "direct high"));
        entries.add(entry("p2", "", "", "bogus", "excerpt two", "invalid confidence default"));
        entries.add(entry("", "01床", "", "high", "bed fallback", "unique bed fallback"));
        entries.add(entry("", "", "患者乙", "low", "name fallback", "unique name fallback"));
        entries.add(entry("", "", "同名", "high", "duplicate name", "no unique name"));
        entries.add(entry("", "01床", "患者乙", "high", "conflict", "bed-name conflict"));
        entries.add(entry("missing", "", "", "high", "bad id", "invalid id no fallback"));
        entries.add(entry("p5", "", "", "high", "discharged id", "discharged cannot receive"));
        List<Object> suppliedUnmatched = new ArrayList<>();
        suppliedUnmatched.add(unmatched("unknown", "model marked unknown"));

        BatchResult result = BatchRoundSplitter.parseAndValidate(resultJson(entries, suppliedUnmatched), supplied, "en");
        assertEquals(4, result.entryCount, "four safe attributions accepted");
        assertEquals(5, result.unmatchedCount, "one supplied plus four rejected segments");
        assertEquals("p1", result.entries.get(0).patientId, "direct trimmed valid ID");
        assertEquals("high", result.entries.get(0).confidence, "direct valid ID keeps normalized confidence");
        assertEquals("p2", result.entries.get(1).patientId, "invalid confidence still direct to valid ID");
        assertEquals("medium", result.entries.get(1).confidence, "invalid confidence defaults to medium");
        assertEquals("p1", result.entries.get(2).patientId, "unique bed fallback binds to p1");
        assertEquals("medium", result.entries.get(2).confidence, "fallback caps high at medium");
        assertEquals("p2", result.entries.get(3).patientId, "unique name fallback binds p2");
        assertEquals("low", result.entries.get(3).confidence, "fallback keeps low confidence");

        String allReasons = unmatchedText(result);
        assertTrue(allReasons.contains("unknown"), "model unmatched segment retained first");
        assertTrue(allReasons.contains("Bed and name") || allReasons.contains("同名"),
                "conflicting or duplicate names quarantined");
        assertTrue(allReasons.contains("invalid or not active"), "invalid IDs explain rejection");
        assertTrue(allReasons.contains("discharged id"), "discharged ID segment remains unmatched, never assigned");
        for (BatchEntry accepted : result.entries) {
            assertFalse("p5".equals(accepted.patientId), "inactive ID must never appear in accepted entries");
        }
        boolean immutable = false;
        try {
            result.entries.clear();
        } catch (UnsupportedOperationException expected) {
            immutable = true;
        }
        assertTrue(immutable, "result entries are immutable");
        assertEquals(result.entries, result.getValidatedEntries(), "validated entries accessor");
        assertEquals(4, result.getEntryCount(), "entry count accessor");
        assertEquals(5, result.getUnmatchedSegmentCount(), "unmatched count accessor");
    }

    private static void testBatchParsingAndSanitization() {
        PatientRecord p1 = batchPatient("p1", "01床", "甲患者", "稳定", false);
        List<PatientRecord> active = Collections.singletonList(p1);
        List<Object> entries = new ArrayList<>();
        entries.add(entry("p1", "01床", "甲患者", "high", "生命体征",
                "**生命体征平稳**，尿量 >50ml，体温 >38.5℃，肿块 3*4cm，{{待核:心率}}，{{VERIFY:血氧}}。"));
        String pureJson = resultJson(entries, new ArrayList<>());
        String wrapped = "Here is the validated payload:\n```json\n" + pureJson + "\n```\nEnd.";

        BatchResult result = BatchRoundSplitter.parseAndValidate(wrapped, active, "en");
        assertEquals(1, result.entryCount, "fenced JSON with prose tolerates parsing");
        BatchEntry entry = result.entries.get(0);
        assertEquals("生命体征平稳，尿量 >50ml，体温 >38.5℃，肿块 3*4cm，{{待核:心率}}，{{VERIFY:血氧}}。",
                entry.noteText, "Markdown sanitized while clinical inequalities, multiplication, and both markers survive");
        assertEquals(2, entry.pendingCount, "pending count includes both marker languages");
        assertEquals(entry.noteText, TypingTextSanitizer.sanitizeForTyping(entry.noteText),
                "batch note is already typing-safe");

        String proseWithNoise = "Noise {not json} then " + pureJson + " trailing text";
        BatchResult recovered = BatchRoundSplitter.parseAndValidate(proseWithNoise, active, "zh");
        assertEquals(1, recovered.entryCount, "prose containing an earlier unmatched brace still recovers durable JSON");

        assertThrows(BatchRoundParseException.class, () -> BatchRoundSplitter.parseAndValidate(null, active, "en"),
                "null model output throws typed parse error");
        assertThrows(BatchRoundParseException.class, () -> BatchRoundSplitter.parseAndValidate("not json", active, "en"),
                "plain text throws typed parse error");
        assertThrows(BatchRoundParseException.class,
                () -> BatchRoundSplitter.parseAndValidate("{\"entries\":[]}", active, "en"),
                "missing durable field throws typed parse error");
        assertThrows(BatchRoundParseException.class,
                () -> BatchRoundSplitter.parseAndValidate("{\"entries\":[],\"unmatchedSegments\":[],\"extra\":1}", active, "en"),
                "extra root field is rejected");
    }

    private static void testBackupCompatibilityAndV07Roundtrip() {
        String legacy = "{\"schemaVersion\":1,\"exportedAtMs\":123,\"patients\":[{"
                + "\"id\":\"legacy_patient\",\"bedNo\":\"01床\",\"name\":\"患者甲\",\"gender\":\"\","
                + "\"age\":\"\",\"admNo\":\"\",\"phone\":\"\",\"diagnosis\":\"\",\"templateId\":\"\","
                + "\"status\":\"在院\",\"createdAtMs\":100,\"dischargedAtMs\":0,\"draftText\":\"legacy draft\","
                + "\"docTypeDrafts\":{\"入院记录\":\"入院草稿\"},\"records\":[]}],"
                + "\"customTemplates\":[],\"preferences\":{\"themeAccentId\":\"clinical_blue\",\"maskPhoneAndId\":true}}";
        BackupPayload oldPayload = LocalBackupCodec.decode(legacy);
        PatientRecord old = oldPayload.patients.get(0);
        assertEquals("", old.caseType, "old JSON defaults caseType");
        assertEquals("STABLE", old.severityLevel, "old JSON defaults severity");
        assertEquals(0L, old.admissionAtMs, "old JSON default raw admission timestamp");
        assertEquals(100L, old.getEffectiveAdmissionAtMs(), "effective admission falls back to createdAtMs");
        assertEquals(0L, old.surgeryAtMs, "old JSON defaults surgery");
        assertEquals(0, old.operationGrade, "old JSON defaults grade");
        assertEquals(0L, old.lastInvasiveOpAtMs, "old JSON defaults invasive timestamp");
        assertEquals(0L, old.lastTransfusionAtMs, "old JSON defaults transfusion timestamp");
        assertEquals(0L, old.lastRescueAtMs, "old JSON defaults rescue timestamp");
        assertFalse(old.historyConfirmSigned, "old JSON defaults confirmation false");
        assertEquals("入院草稿", old.getDraftForDocType("入院记录"), "docTypeDrafts compatibility");

        PatientRecord patient = patient("p_v07", 100L);
        patient.admissionAtMs = 200L;
        patient.dischargedAtMs = 0L;
        patient.caseType = "D";
        patient.severityLevel = "CRITICAL";
        patient.surgeryAtMs = 300L;
        patient.operationGrade = 4;
        patient.lastInvasiveOpAtMs = 400L;
        patient.lastTransfusionAtMs = 500L;
        patient.lastRescueAtMs = 600L;
        patient.historyConfirmSigned = true;
        patient.records.add(record("doc1", "first_course", "", "首次病程", 250L));
        patient.docTypeDrafts.put("出院记录", "出院草稿");

        BackupPayload payload = new BackupPayload();
        payload.exportedAtMs = 700L;
        payload.patients = Collections.singletonList(patient);
        payload.customTemplates = new ArrayList<>();
        payload.preferences = new BackupPayload.Preferences("clinical_blue", true);
        String json = LocalBackupCodec.encode(payload);
        assertTrue(json.contains("\"caseType\":\"D\"") && json.contains("\"historyConfirmSigned\":true"),
                "v0.7 fields are serialized");
        assertFalse(json.toLowerCase().contains("apikey") || json.toLowerCase().contains("api_key"),
                "API keys are absent from backup export");
        assertFalse(json.contains("never-export-credential"), "credential text cannot leak");

        PatientRecord decoded = LocalBackupCodec.decode(json).patients.get(0);
        assertEquals("D", decoded.caseType, "caseType exact roundtrip");
        assertEquals("CRITICAL", decoded.severityLevel, "severity exact roundtrip");
        assertEquals(200L, decoded.admissionAtMs, "admission timestamp exact roundtrip");
        assertEquals(300L, decoded.surgeryAtMs, "surgery timestamp exact roundtrip");
        assertEquals(4, decoded.operationGrade, "grade exact roundtrip");
        assertEquals(400L, decoded.lastInvasiveOpAtMs, "invasive timestamp exact roundtrip");
        assertEquals(500L, decoded.lastTransfusionAtMs, "transfusion timestamp exact roundtrip");
        assertEquals(600L, decoded.lastRescueAtMs, "rescue timestamp exact roundtrip");
        assertTrue(decoded.historyConfirmSigned, "confirmation exact roundtrip");
        assertEquals("出院草稿", decoded.getDraftForDocType("出院记录"), "docTypeDrafts exact roundtrip");
        assertEquals(json, LocalBackupCodec.encode(LocalBackupCodec.decode(json)), "canonical v0.7 encoding is stable");
    }

    private static void testBackupQualityFieldMerge() {
        List<PatientRecord> target = new ArrayList<>();
        PatientRecord existing = patient("p_merge", 100L);
        existing.lastRescueAtMs = 1000L;
        existing.caseType = "A";
        existing.severityLevel = "STABLE";
        target.add(existing);

        PatientRecord incoming = patient("p_merge", 100L);
        incoming.lastRescueAtMs = 2000L;
        incoming.lastTransfusionAtMs = 1900L;
        incoming.caseType = "D";
        incoming.severityLevel = "CRITICAL";
        incoming.operationGrade = 4;
        incoming.surgeryAtMs = 1500L;
        incoming.historyConfirmSigned = true;
        incoming.records.add(record("fresh", "daily_progress", "", "新病程", 2100L));

        BackupPayload incomingPayload = new BackupPayload();
        incomingPayload.exportedAtMs = 2200L;
        incomingPayload.patients = Collections.singletonList(incoming);
        incomingPayload.customTemplates = new ArrayList<>();
        incomingPayload.preferences = new BackupPayload.Preferences("clinical_blue", true);
        LocalBackupCodec.importPayload(target, incomingPayload, LocalBackupCodec.ImportMode.MERGE, 2300L);
        PatientRecord merged = target.get(0);
        assertEquals("D", merged.caseType, "newer incoming merge updates caseType");
        assertEquals("CRITICAL", merged.severityLevel, "merge updates severity");
        assertEquals(2000L, merged.lastRescueAtMs, "merge updates quality timestamp");
        assertEquals(4, merged.operationGrade, "merge updates grade");
        assertTrue(merged.historyConfirmSigned, "merge updates confirmation");
        incoming.caseType = "B";
        incoming.lastRescueAtMs = 9999L;
        assertEquals("D", merged.caseType, "merge deep-copy isolates new fields from incoming mutation");
        assertEquals(2000L, merged.lastRescueAtMs, "deep-copy isolates timestamps");

        PatientRecord replacement = patient("p_replace", 10L);
        replacement.lastTransfusionAtMs = 50L;
        BackupPayload replacePayload = new BackupPayload();
        replacePayload.exportedAtMs = 60L;
        replacePayload.patients = Collections.singletonList(replacement);
        replacePayload.customTemplates = new ArrayList<>();
        replacePayload.preferences = new BackupPayload.Preferences("clinical_blue", true);
        LocalBackupCodec.importPayload(target, replacePayload, LocalBackupCodec.ImportMode.REPLACE, 100L);
        assertEquals(1, target.size(), "replace swaps patient set");
        assertEquals("p_replace", target.get(0).id, "replace selects incoming patient");
        assertEquals(50L, target.get(0).lastTransfusionAtMs, "replace keeps v0.7 field");
        replacement.lastTransfusionAtMs = 999L;
        assertEquals(50L, target.get(0).lastTransfusionAtMs, "replace deep-copy isolates incoming mutation");
    }

    private static void testBilingualPromptAndUiStrings() {
        for (ClinicalDocumentSpec spec : ClinicalDocCatalog.all()) {
            String zhSystem = MedicalPromptBuilder.buildSystemPrompt(spec.id, "zh");
            String enSystem = MedicalPromptBuilder.buildSystemPrompt(spec.id, "en");
            MedicalPromptBuilder.BuiltPrompt zhPrompt = MedicalPromptBuilder.buildPrompt(
                    spec.id, "zh", "患者主诉胸痛。", "历史摘要", false);
            MedicalPromptBuilder.BuiltPrompt enPrompt = MedicalPromptBuilder.buildPrompt(
                    spec.id, "en", "The patient reports chest pain.", "Archived history", false);
            assertEquals(zhSystem, zhPrompt.systemPrompt, "system prompt accessor");
            assertEquals(enSystem, enPrompt.systemPrompt, "English system prompt accessor");
            assertTrue(zhSystem.contains(spec.titleZh), spec.id + " Chinese title injected");
            assertTrue(enSystem.contains(spec.titleEn), spec.id + " English title injected");
            assertTrue(zhSystem.contains(spec.skeletonZh.split("\\n")[0]), spec.id + " Chinese skeleton injected");
            assertTrue(enSystem.contains(spec.skeletonEn.split("\\n")[0]), spec.id + " English skeleton injected");
            assertTrue(zhSystem.contains(spec.qcRedlinesZh.get(0)), spec.id + " Chinese redline injected");
            assertTrue(enSystem.contains(spec.qcRedlinesEn.get(0)), spec.id + " English redline injected");
            assertTrue(zhSystem.contains(spec.inquiryPromptsZh.get(0)), spec.id + " Chinese inquiry prompt injected");
            assertTrue(enSystem.contains(spec.inquiryPromptsEn.get(0)), spec.id + " English inquiry prompt injected");
            assertTrue(zhSystem.contains("{{待核:") && !zhSystem.contains("{{VERIFY:"),
                    spec.id + " Chinese mode uses Chinese marker only");
            assertTrue(enSystem.contains("{{VERIFY:") && !enSystem.contains("{{待核:"),
                    spec.id + " English mode uses English marker only");
            assertTrue(zhSystem.contains("不得虚构") && zhSystem.contains("禁止任何 Markdown"),
                    spec.id + " Chinese no-invention and no-Markdown rules");
            assertTrue(enSystem.contains("Never invent") && enSystem.toLowerCase().contains("no markdown"),
                    spec.id + " English no-invention and no-Markdown rules");
            assertTrue(zhPrompt.userPrompt.contains(spec.skeletonZh) && enPrompt.userPrompt.contains(spec.skeletonEn),
                    spec.id + " skeleton injected into user prompts");
        }
        String redacted = MedicalPromptBuilder.buildUserPrompt("daily_progress", "en",
                "Phone 13812345678 for patient", null, true);
        assertTrue(redacted.contains("138****5678") && !redacted.contains("13812345678"),
                "catalog user prompt applies existing redaction");
        assertTrue(MedicalPromptBuilder.buildSystemPrompt("daily_progress", "fr").contains("{{待核:"),
                "unknown language falls back to Chinese prompt");
        assertThrows(IllegalArgumentException.class,
                () -> MedicalPromptBuilder.buildSystemPrompt("missing_doc", "zh"),
                "unknown catalog document fails clearly");

        assertEquals("首页", UiStrings.t("zh", "tab_home"), "Chinese home tab");
        assertEquals("Documents", UiStrings.t("en", "tab_doc"), "English document tab");
        assertEquals("资料库", UiStrings.t("unknown-lang", "tab_library"), "unknown language falls back to zh");
        assertEquals("Settings", UiStrings.t("EN-us", "tab_settings"), "language tag prefix selects English");
        assertEquals("保存", UiStrings.t("zh", "save"), "save copy");
        assertEquals("Cancel", UiStrings.t("en", "cancel"), "cancel copy");
        assertEquals("确认", UiStrings.t("zh", "confirm"), "confirm copy");
        assertTrue(notBlank(UiStrings.t("en", "settings_api")), "settings item present");
        assertTrue(notBlank(UiStrings.t("en", "language_switch")), "language-switch copy present");
        assertTrue(notBlank(UiStrings.t("en", "deadline_veto_red")), "deadline status label present");
        assertTrue(notBlank(UiStrings.t("en", "batch_rounds")), "batch-rounds copy present");
        assertTrue(notBlank(UiStrings.t("en", "error_network")), "common error copy present");
        String missing = UiStrings.t("en", "key_that_does_not_exist");
        assertTrue(missing.contains("key_that_does_not_exist"), "unknown key has a clear fallback");
        assertFalse(UiStrings.t("en", null).isEmpty(), "null key is non-crashing");
    }

    private static void testBatchClientEndToEnd() throws Exception {
        PatientRecord p1 = batchPatient("p1", "01床", "甲患者", "STABLE", false);
        List<PatientRecord> active = Collections.singletonList(p1);
        String modelJson = resultJson(Collections.singletonList(
                entry("p1", "01床", "甲患者", "high", "查房", "生命体征平稳，{{VERIFY:体温}}。")),
                new ArrayList<>());
        Map<String, Object> response = new LinkedHashMap<>();
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("content", modelJson);
        List<Object> choices = new ArrayList<>();
        choices.add(Collections.singletonMap("message", message));
        response.put("choices", choices);
        String responseJson = SimpleJson.toJson(response);

        AtomicReference<String> requestBody = new AtomicReference<>();
        AtomicReference<String> authHeader = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            authHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] bytes = responseJson.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        boolean previousMask = AiMedicalClient.isMaskPhoneAndIdEnabled();
        AiMedicalClient.BatchChatConfig previousConfig = AiMedicalClient.getBatchChatConfig();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            ApiProviderPreset sf = ApiProviderPreset.findById(ApiProviderPreset.ID_SILICONFLOW);
            AiMedicalClient.setMaskPhoneAndIdEnabled(true);
            BatchResult result = AiMedicalClient.generateBatchDailyProgressSync(
                    sf, base, "override-chat", "test-key",
                    "01床甲患者手机13812345678，今日精神好。", active, "zh");
            assertEquals(1, result.entryCount, "client returns validated batch result");
            assertEquals("Bearer test-key", authHeader.get(), "unified single key used for Chat");
            assertTrue(requestBody.get().contains("override-chat") && !requestBody.get().contains(sf.chatModel),
                    "batch request uses the configured Chat model override");
            assertTrue(requestBody.get().contains("138****5678"), "phone redacted before batch prompt");
            assertFalse(requestBody.get().contains("13812345678"), "raw phone absent from network request");
            assertTrue(requestBody.get().contains("unmatchedSegments"), "batch prompt uses shared Chat request");

            AtomicReference<BatchResult> asyncResult = new AtomicReference<>();
            AtomicReference<String> asyncError = new AtomicReference<>();
            CountDownLatch latch = new CountDownLatch(1);
            AiMedicalClient.generateBatchDailyProgress(sf, base, "override-chat", "test-key",
                    "01床甲患者今日稳定。", active, "en", new AiMedicalClient.BatchRoundCallback() {
                        @Override public void onSuccess(BatchResult value) {
                            asyncResult.set(value);
                            latch.countDown();
                        }
                        @Override public void onError(String message) {
                            asyncError.set(message);
                            latch.countDown();
                        }
                    });
            assertTrue(latch.await(5, TimeUnit.SECONDS), "async batch callback completes");
            assertNull(asyncError.get(), "async success has no error");
            assertNotNull(asyncResult.get(), "async result delivered");
            assertEquals(1, asyncResult.get().entryCount, "async result validated");

            AiMedicalClient.setBatchChatConfig(ApiProviderPreset.defaultPreset(), "", "", "");
            AtomicReference<String> missingKeyError = new AtomicReference<>();
            CountDownLatch errorLatch = new CountDownLatch(1);
            AiMedicalClient.generateBatchDailyProgress("01床汇总", active, "zh",
                    new AiMedicalClient.BatchRoundCallback() {
                        @Override public void onSuccess(BatchResult value) {
                            errorLatch.countDown();
                        }
                        @Override public void onError(String message) {
                            missingKeyError.set(message);
                            errorLatch.countDown();
                        }
                    });
            assertTrue(errorLatch.await(5, TimeUnit.SECONDS), "missing-key error path is asynchronous and explicit");
            assertNotNull(missingKeyError.get(), "missing unified key reports callback error");
            assertTrue(missingKeyError.get().contains("API Key"), "missing-key error is actionable");

            AiMedicalClient.setBatchChatConfig(sf, base, "override-chat", "test-key");
            AtomicReference<BatchResult> snapshotResult = new AtomicReference<>();
            AtomicReference<String> snapshotError = new AtomicReference<>();
            CountDownLatch snapshotLatch = new CountDownLatch(1);
            AiMedicalClient.generateBatchDailyProgress("01床甲患者今日稳定。", active, "en",
                    new AiMedicalClient.BatchRoundCallback() {
                        @Override public void onSuccess(BatchResult value) {
                            snapshotResult.set(value);
                            snapshotLatch.countDown();
                        }
                        @Override public void onError(String message) {
                            snapshotError.set(message);
                            snapshotLatch.countDown();
                        }
                    });
            assertTrue(snapshotLatch.await(5, TimeUnit.SECONDS), "four-argument async API uses configured snapshot");
            assertNull(snapshotError.get(), "configured snapshot success has no callback error");
            assertNotNull(snapshotResult.get(), "four-argument async API delivers a validated result");
        } finally {
            AiMedicalClient.setMaskPhoneAndIdEnabled(previousMask);
            AiMedicalClient.setBatchChatConfig(previousConfig.preset, previousConfig.overrideBaseUrl,
                    previousConfig.overrideChatModel, previousConfig.apiKey);
            server.stop(0);
        }
    }

    private static PatientRecord patient(String id, long admission) {
        PatientRecord patient = new PatientRecord();
        patient.id = id;
        patient.name = "患者";
        patient.createdAtMs = admission;
        return patient;
    }

    private static PatientRecord batchPatient(String id, String bed, String name,
                                              String severity, boolean discharged) {
        PatientRecord patient = patient(id, T);
        patient.bedNo = bed;
        patient.name = name;
        patient.diagnosis = "观察诊断";
        patient.severityLevel = severity;
        if (discharged) {
            patient.status = PatientRecord.STATUS_DISCHARGED;
            patient.dischargedAtMs = T + 1000L;
        }
        return patient;
    }

    private static ClinicalDoc record(String id, String docType, String title, String content, long timestamp) {
        return new ClinicalDoc(id, docType, title, content, timestamp, timestamp, 0);
    }

    private static ClinicalDoc titleRecord(String id, String title, String content, long timestamp) {
        return new ClinicalDoc(id, "", title, content, timestamp, timestamp, 0);
    }

    private static ReminderItem findRule(List<ReminderItem> items, String ruleId) {
        for (ReminderItem item : items) {
            if (ruleId.equals(item.ruleId)) return item;
        }
        return null;
    }

    private static Map<String, Object> entry(String patientId, String bed, String name,
                                             String confidence, String excerpt, String noteText) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("patientId", patientId);
        entry.put("mentionedBed", bed);
        entry.put("mentionedName", name);
        entry.put("confidence", confidence);
        entry.put("excerpt", excerpt);
        entry.put("noteText", noteText);
        return entry;
    }

    private static Map<String, Object> unmatched(String excerpt, String reason) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("excerpt", excerpt);
        item.put("reason", reason);
        return item;
    }

    private static String resultJson(List<Object> entries, List<Object> unmatched) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("entries", entries);
        root.put("unmatchedSegments", unmatched);
        return SimpleJson.toJson(root);
    }

    private static String unmatchedText(BatchResult result) {
        StringBuilder sb = new StringBuilder();
        for (UnmatchedSegment segment : result.unmatchedSegments) {
            sb.append(segment.excerpt).append('|').append(segment.reason).append('\n');
        }
        return sb.toString();
    }

    private static String skeletonWithBody(String skeleton, String close, String replacement) {
        return skeleton.replace(close, replacement);
    }

    private static java.util.Set<String> uniqueIds(List<ClinicalDocumentSpec> specs) {
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (ClinicalDocumentSpec spec : specs) ids.add(spec.id);
        return ids;
    }

    private static java.util.Set<String> uniqueGroupIds(List<DocumentGroup> groups) {
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (DocumentGroup group : groups) ids.add(group.id);
        return ids;
    }

    private static List<String> groupIds(List<DocumentGroup> groups) {
        List<String> ids = new ArrayList<>();
        for (DocumentGroup group : groups) ids.add(group.id);
        return ids;
    }

    private static List<Integer> groupSizes(List<DocumentGroup> groups) {
        List<Integer> sizes = new ArrayList<>();
        for (DocumentGroup group : groups) sizes.add(group.getDocumentCount());
        return sizes;
    }

    private static List<String> pinnedIds() {
        List<String> ids = new ArrayList<>();
        for (ClinicalDocumentSpec spec : ClinicalDocCatalog.pinned()) ids.add(spec.id);
        return ids;
    }

    private static List<String> allText(ClinicalDocumentSpec spec) {
        List<String> result = new ArrayList<>();
        result.add(spec.titleZh);
        result.add(spec.titleEn);
        result.add(spec.skeletonZh);
        result.add(spec.skeletonEn);
        result.addAll(spec.inquiryPromptsZh);
        result.addAll(spec.inquiryPromptsEn);
        result.addAll(spec.qcRedlinesZh);
        result.addAll(spec.qcRedlinesEn);
        result.add(spec.timeRuleZh);
        result.add(spec.timeRuleEn);
        return result;
    }

    private static boolean notBlank(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private static <T extends Throwable> void assertThrows(Class<T> expected, Runnable action, String message) {
        try {
            action.run();
        } catch (Throwable actual) {
            if (expected.isInstance(actual)) return;
            throw new AssertionError(message + " | expected " + expected.getSimpleName()
                    + " but got " + actual.getClass().getSimpleName() + ": " + actual.getMessage(), actual);
        }
        fail(message + " | expected " + expected.getSimpleName() + " but nothing was thrown");
    }
}

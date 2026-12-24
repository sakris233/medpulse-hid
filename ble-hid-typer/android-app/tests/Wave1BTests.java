package com.bletyper.app.tests;

import com.bletyper.app.model.ClinicalDoc;
import com.bletyper.app.model.PatientRecord;
import com.bletyper.app.model.YellowMarkEngine;
import com.bletyper.app.store.BackupPayload;
import com.bletyper.app.store.DischargePurgePolicy;
import com.bletyper.app.store.ImportMode;
import com.bletyper.app.store.LocalBackupCodec;
import com.bletyper.app.store.TemplateCatalogLogic;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static com.bletyper.app.tests.TestAssert.assertEquals;
import static com.bletyper.app.tests.TestAssert.assertFalse;
import static com.bletyper.app.tests.TestAssert.assertNotNull;
import static com.bletyper.app.tests.TestAssert.assertNull;
import static com.bletyper.app.tests.TestAssert.assertTrue;
import static com.bletyper.app.tests.TestAssert.fail;

/** High-coverage pure Java tests for Wave 1B storage, retention, backups, templates and yellow marks. */
public final class Wave1BTests {
    private static final long NOW = 1_800_000_000_000L;
    private static final long DAY = 24L * 60L * 60L * 1000L;

    private static int passed;
    private static int failed;

    @FunctionalInterface
    public interface TestRegistrar {
        void register(String name, Runnable test);
    }

    private Wave1BTests() {
    }

    public static void registerAll(TestRegistrar registrar) {
        registrar.register("Wave1B retention boundary and remaining-day rounding", Wave1BTests::testRetentionBoundaries);
        registrar.register("Wave1B discharge lifecycle, cascade deletion and legacy migration", Wave1BTests::testDischargeCascadeAndMigration);
        registrar.register("Wave1B backup full round-trip and credential exclusion", Wave1BTests::testBackupRoundTrip);
        registrar.register("Wave1B backup corrupt/schema validation and atomic failure", Wave1BTests::testBackupValidationAndAtomicFailure);
        registrar.register("Wave1B backup MERGE de-duplication and freshness", Wave1BTests::testBackupMerge);
        registrar.register("Wave1B backup REPLACE and post-import retention", Wave1BTests::testBackupReplace);
        registrar.register("Wave1B yellow engine multiline, adjacent, empty, nested and unclosed", Wave1BTests::testYellowParsingEdges);
        registrar.register("Wave1B yellow typing guard and statistics", Wave1BTests::testTypingGuardAndStatistics);
        registrar.register("Wave1B real fanwen asset exposes five categories and thirty essays", Wave1BTests::testRealBuiltInAssets);
        registrar.register("Wave1B template catalog custom CRUD, validation and compatible persistence", Wave1BTests::testTemplateCrudAndPersistence);
    }

    public static void main(String[] args) {
        registerAll(Wave1BTests::run);

        int total = passed + failed;
        System.out.println("========================================");
        System.out.println("Wave1B Summary: Total=" + total + ", Passed=" + passed + ", Failed=" + failed);
        System.out.println("========================================");
        System.exit(failed > 0 ? 1 : 0);
    }

    private static void run(String name, Runnable test) {
        try {
            test.run();
            passed++;
            System.out.println("[PASS] " + name);
        } catch (Throwable t) {
            failed++;
            System.out.println("[FAIL] " + name + " -> " + t.getMessage());
            t.printStackTrace(System.out);
        }
    }

    private static void testRetentionBoundaries() {
        assertEquals(14L * DAY, DischargePurgePolicy.RETENTION_MS);
        assertEquals(14, DischargePurgePolicy.RETENTION_DAYS);
        assertEquals(1_209_600_000L, DischargePurgePolicy.RETENTION_MS);

        PatientRecord admitted = patient("p_admitted", PatientRecord.STATUS_ADMITTED, NOW);
        assertEquals(-1, DischargePurgePolicy.remainingDays(admitted, NOW + 100L * DAY));
        assertFalse(DischargePurgePolicy.isExpired(admitted, NOW + 100L * DAY));

        PatientRecord boundary = patient("p_boundary", PatientRecord.STATUS_DISCHARGED, NOW);
        assertFalse(DischargePurgePolicy.isExpired(boundary, NOW + DischargePurgePolicy.RETENTION_MS - 1L),
                "One millisecond before fourteen days must remain");
        assertEquals(1, DischargePurgePolicy.remainingDays(
                boundary, NOW + DischargePurgePolicy.RETENTION_MS - 1L));
        assertTrue(DischargePurgePolicy.isExpired(boundary, NOW + DischargePurgePolicy.RETENTION_MS),
                "Exactly fourteen days is expired");
        assertEquals(0, DischargePurgePolicy.remainingDays(
                boundary, NOW + DischargePurgePolicy.RETENTION_MS));

        assertEquals(14, DischargePurgePolicy.remainingDays(boundary, NOW));
        assertEquals(14, DischargePurgePolicy.remainingDays(boundary, NOW + 1L));
        assertEquals(13, DischargePurgePolicy.remainingDays(boundary, NOW + DAY));
        assertEquals(1, DischargePurgePolicy.remainingDays(boundary, NOW + 13L * DAY + 1L));
        assertEquals(14, DischargePurgePolicy.remainingDays(boundary, NOW - 3L * DAY),
                "Future discharge time is clamped to the retention window");
        assertEquals(NOW + DischargePurgePolicy.RETENTION_MS,
                DischargePurgePolicy.retentionDeadlineMs(boundary));

        PatientRecord recalled = patient("p_recall", PatientRecord.STATUS_DISCHARGED, 123L);
        assertTrue(DischargePurgePolicy.recallPatient(recalled));
        assertEquals(PatientRecord.STATUS_ADMITTED, recalled.status);
        assertEquals(0L, recalled.dischargedAtMs);
        assertEquals(-1, DischargePurgePolicy.remainingDays(recalled, NOW));

        PatientRecord newlyDischarged = new PatientRecord();
        assertTrue(DischargePurgePolicy.dischargePatient(newlyDischarged, 987_654_321L));
        assertEquals(PatientRecord.STATUS_DISCHARGED, newlyDischarged.status);
        assertEquals(987_654_321L, newlyDischarged.dischargedAtMs, "Discharge timestamp must be exact");
        assertFalse(DischargePurgePolicy.dischargePatient(null, NOW));
        assertFalse(DischargePurgePolicy.recallPatient(null));
    }

    private static void testDischargeCascadeAndMigration() {
        PatientRecord expired = patient("p_expired", PatientRecord.STATUS_DISCHARGED, NOW - 14L * DAY);
        ClinicalDoc expiredDoc = doc("d_expired", "入院记录", "内容", NOW - 20L * DAY, NOW - 20L * DAY);
        expired.records.add(expiredDoc);
        expired.draftText = "尚未完成的病程";

        PatientRecord retained = patient("p_retained", PatientRecord.STATUS_DISCHARGED,
                NOW - 14L * DAY + 1L);
        retained.records.add(doc("d_retained", "病程", "保留", NOW, NOW));
        PatientRecord legacy = patient("p_legacy", PatientRecord.STATUS_DISCHARGED, 0L);
        PatientRecord admitted = patient("p_active", PatientRecord.STATUS_ADMITTED, 0L);
        List<PatientRecord> patients = new ArrayList<>(Arrays.asList(expired, retained, legacy, admitted));

        DischargePurgePolicy.PurgeResult result = DischargePurgePolicy.scanAndPurge(patients, NOW);
        assertEquals(1, result.deletedCount);
        assertEquals(1, result.getDeletedIds().size());
        assertEquals("p_expired", result.deletedIds.get(0));
        assertEquals(1, result.migratedLegacyCount);
        assertTrue(result.dirty);
        assertEquals(3, patients.size());
        assertEquals(Arrays.asList("p_retained", "p_legacy", "p_active"), ids(patients));
        assertEquals(NOW, legacy.dischargedAtMs, "Legacy timestamp migrates to scan time");
        assertEquals(0, expired.records.size(), "Expired documents must be cascade-cleared");
        assertEquals("", expired.draftText, "Expired draft must be discarded");
        assertEquals("", expiredDoc.content, "Held document references must not retain expired text");
        assertTrue(DischargePurgePolicy.isExpired(legacy, NOW + 14L * DAY));

        PatientRecord freshLegacy = patient("p_fresh_legacy", PatientRecord.STATUS_DISCHARGED, -5L);
        List<PatientRecord> migrationOnly = new ArrayList<>(Collections.singletonList(freshLegacy));
        assertEquals(1, DischargePurgePolicy.migrateLegacyDischargedTimestamps(migrationOnly, NOW));
        assertEquals(NOW, freshLegacy.dischargedAtMs);
        assertEquals(1, migrationOnly.size(), "Migration itself never deletes");
        DischargePurgePolicy.PurgeResult migrationScan = DischargePurgePolicy.scanAndPurge(migrationOnly, NOW);
        assertEquals(0, migrationScan.deletedCount);
        assertEquals(1, migrationOnly.size(), "A record migrated at now cannot expire in that same scan");

        PatientRecord expired2 = patient("p_oldest", PatientRecord.STATUS_DISCHARGED, NOW - 20L * DAY);
        List<PatientRecord> countList = Arrays.asList(expired2, retained);
        assertEquals(1, DischargePurgePolicy.countExpired(countList, NOW));
        assertEquals(Collections.singletonList("p_oldest"),
                DischargePurgePolicy.expiredPatientIds(countList, NOW));
        assertTrue(DischargePurgePolicy.scanAndPurge(null, NOW).deletedIds.isEmpty());
    }

    private static void testBackupRoundTrip() {
        long specialNow = NOW + 123L;
        PatientRecord patient = patient("患者-001", PatientRecord.STATUS_DISCHARGED, NOW - 2L * DAY);
        patient.bedNo = "12床";
        patient.name = "张\"三\\四";
        patient.gender = "男";
        patient.age = "56岁";
        patient.admNo = "ZY-2026-001";
        patient.phone = "13812345678";
        patient.diagnosis = "肺炎\n随访";
        patient.templateId = "tpl_admission";
        patient.createdAtMs = NOW - 10L * DAY;
        patient.draftText = "首行\n引号\"反斜杠\\尾行\t制表";
        ClinicalDoc document = doc("doc-1", "病程记录", "查房\"记录",
                "主诉：胸闷\n第二段：微笑😊，中文\r\n引号\"与反斜杠\\", NOW - 3L * DAY, NOW - DAY);
        document.pendingYellowCount = 2;
        document.date = "12月24日";
        document.time = "09:30";
        document.legacyType = "病程记录";
        patient.records.add(document);

        BackupPayload payload = new BackupPayload();
        payload.exportedAtMs = specialNow;
        payload.patients.add(patient);
        TemplateCatalogLogic.CustomTemplate template = new TemplateCatalogLogic.CustomTemplate(
                "tpl_custom_1", "会诊\"模板", "心内科", "【目的】\n【意见】\\签名",
                NOW - 5L * DAY, NOW - 1000L, false);
        payload.customTemplates.add(template);
        payload.preferences = new BackupPayload.Preferences("teal", true);

        String json = LocalBackupCodec.encode(payload);
        assertTrue(json.contains("\"schemaVersion\":1"));
        assertTrue(json.contains("\"dischargedAtMs\""));
        assertTrue(json.contains("\"draftText\""));
        assertTrue(json.contains("\"customTemplates\""));
        assertTrue(json.contains("\"themeAccentId\":\"teal\""));
        assertTrue(json.contains("\"maskPhoneAndId\":true"));
        assertTrue(json.contains("张\\\"三"), "Quotes are escaped without escaping surrounding Chinese text");
        assertTrue(json.contains("肺炎"), "JSON keeps readable UTF-8 Chinese text");
        assertFalse(json.toLowerCase(Locale.ROOT).contains("apikey"), "Backup must not contain API keys");
        assertFalse(json.contains("mask_phone_and_id"));

        BackupPayload decoded = LocalBackupCodec.decode(json);
        assertEquals(1, decoded.schemaVersion);
        assertEquals(specialNow, decoded.exportedAtMs);
        assertEquals(1, decoded.patients.size());
        PatientRecord restored = decoded.patients.get(0);
        assertEquals(patient.id, restored.id);
        assertEquals(patient.name, restored.name);
        assertEquals(patient.diagnosis, restored.diagnosis);
        assertEquals(patient.dischargedAtMs, restored.dischargedAtMs);
        assertEquals(patient.draftText, restored.draftText);
        assertEquals(patient.createdAtMs, restored.createdAtMs);
        assertEquals(patient.phone, restored.phone);
        assertEquals(patient.templateId, restored.templateId);
        assertEquals(PatientRecord.STATUS_DISCHARGED, restored.status);
        assertEquals(1, restored.records.size());
        ClinicalDoc restoredDoc = restored.records.get(0);
        assertEquals(document.content, restoredDoc.content);
        assertEquals(document.title, restoredDoc.title);
        assertEquals(document.date, restoredDoc.date);
        assertEquals(document.time, restoredDoc.time);
        assertEquals(document.pendingYellowCount, restoredDoc.pendingYellowCount);
        assertEquals(1, decoded.customTemplates.size());
        assertEquals(template.name, decoded.customTemplates.get(0).name);
        assertEquals(template.department, decoded.customTemplates.get(0).department);
        assertEquals(template.content, decoded.customTemplates.get(0).content);
        assertEquals("teal", decoded.preferences.themeAccentId);
        assertTrue(decoded.preferences.maskPhoneAndId);
        assertEquals(json, LocalBackupCodec.encode(decoded), "Canonical encoding must be stable");
    }

    private static void testBackupValidationAndAtomicFailure() {
        LocalBackupCodec.BackupPayload nestedAlias = new LocalBackupCodec.BackupPayload();
        nestedAlias.exportedAtMs = NOW;
        nestedAlias.preferences = new LocalBackupCodec.BackupPayload.Preferences("graphite", true);
        assertEquals(LocalBackupCodec.SCHEMA_VERSION, LocalBackupCodec.decode(
                LocalBackupCodec.encode(nestedAlias)).schemaVersion,
                "Nested compatibility payload alias must round-trip");

        List<String> corrupt = Arrays.asList(
                null,
                "",
                "\"not-an-object\"",
                "{\"schemaVersion\":1",
                "{\"schemaVersion\":1,\"exportedAtMs\":1,\"patients\":[],\"customTemplates\":[],\"preferences\":{\"themeAccentId\":\"teal\",\"maskPhoneAndId\":true},\"extra\":1}",
                "{\"schemaVersion\":\"1\",\"exportedAtMs\":1,\"patients\":[],\"customTemplates\":[],\"preferences\":{\"themeAccentId\":\"teal\",\"maskPhoneAndId\":true}}",
                "{\"schemaVersion\":1,\"exportedAtMs\":1,\"patients\":[],\"customTemplates\":\"bad\",\"preferences\":{\"themeAccentId\":\"teal\",\"maskPhoneAndId\":true}}",
                "{\"schemaVersion\":1,\"exportedAtMs\":1,\"patients\":[],\"customTemplates\":[],\"preferences\":{\"themeAccentId\":\"teal\",\"maskPhoneAndId\":true},\"apiKey\":\"secret\"}"
        );
        for (String json : corrupt) {
            LocalBackupCodec.BackupFormatException error = assertThrows(
                    LocalBackupCodec.BackupFormatException.class,
                    () -> LocalBackupCodec.decode(json), "corrupt backup must throw a typed error");
            assertTrue(error.getMessage().toLowerCase(Locale.ROOT).contains("backup"),
                    "Format error should identify the backup: " + error.getMessage());
        }

        String unsupported = "{\"schemaVersion\":2,\"exportedAtMs\":1,\"patients\":[],"
                + "\"customTemplates\":[],\"preferences\":{\"themeAccentId\":\"teal\",\"maskPhoneAndId\":true}}";
        LocalBackupCodec.UnsupportedSchemaVersionException versionError = assertThrows(
                LocalBackupCodec.UnsupportedSchemaVersionException.class,
                () -> LocalBackupCodec.decode(unsupported), "unsupported schema must be explicit");
        assertEquals(2, versionError.schemaVersion);
        assertTrue(versionError.getMessage().contains("schemaVersion"));

        List<PatientRecord> existing = new ArrayList<>();
        existing.add(patient("keep", PatientRecord.STATUS_ADMITTED, 0L));
        PatientRecord sameReference = existing.get(0);
        assertThrows(LocalBackupCodec.BackupFormatException.class,
                () -> LocalBackupCodec.decode("{\"schemaVersion\":1"), "bad JSON must fail before mutation");
        assertEquals(1, existing.size());
        assertTrue(existing.get(0) == sameReference, "Failed decode must not replace objects");

        BackupPayload invalid = new BackupPayload();
        invalid.preferences = null;
        assertThrows(IllegalArgumentException.class,
                () -> LocalBackupCodec.importPayload(existing, invalid, ImportMode.REPLACE, NOW),
                "Invalid payload must fail before clearing target");
        assertEquals(1, existing.size());
        assertTrue(existing.get(0) == sameReference);

        BackupPayload duplicate = new BackupPayload();
        duplicate.patients.add(patient("dup", PatientRecord.STATUS_ADMITTED, 0L));
        duplicate.patients.add(patient("dup", PatientRecord.STATUS_ADMITTED, 0L));
        assertThrows(IllegalArgumentException.class, () -> LocalBackupCodec.encode(duplicate),
                "Duplicate patient ids must be rejected");
    }

    private static void testBackupMerge() {
        PatientRecord existingA = patient("same-a", PatientRecord.STATUS_ADMITTED, 0L);
        existingA.name = "旧姓名";
        existingA.records.add(doc("doc-older", "病程", "本地旧版", NOW, 300L));
        existingA.records.add(doc("doc-keep", "入院", "仅本地", NOW, 200L));
        existingA.records.add(doc("doc-winner", "病程", "本地待更新", NOW, 200L));
        PatientRecord existingB = patient("same-b", PatientRecord.STATUS_DISCHARGED, NOW - 2L * DAY);
        existingB.name = "更新的本地患者";
        existingB.records.add(doc("doc-newer", "病程", "本地新版", NOW, 900L));
        List<PatientRecord> target = new ArrayList<>(Arrays.asList(existingA, existingB));

        BackupPayload incoming = new BackupPayload();
        incoming.exportedAtMs = NOW;
        incoming.preferences = new BackupPayload.Preferences("clinical_blue", false);
        PatientRecord incomingA = patient("same-a", PatientRecord.STATUS_ADMITTED, 0L);
        incomingA.name = "导入新姓名";
        incomingA.draftText = "导入草稿";
        incomingA.records.add(doc("doc-older", "病程", "导入旧版不应覆盖", NOW, 100L));
        incomingA.records.add(doc("doc-winner", "病程", "导入新版", NOW, 400L));
        incomingA.records.add(doc("doc-added", "出院", "新增", NOW, 50L));
        PatientRecord incomingB = patient("same-b", PatientRecord.STATUS_DISCHARGED, NOW - 5L * DAY);
        incomingB.name = "过旧姓名不应覆盖";
        incomingB.records.add(doc("doc-newer", "病程", "过旧导入", NOW, 500L));
        PatientRecord incomingC = patient("new-c", PatientRecord.STATUS_ADMITTED, 0L);
        incomingC.name = "新患者";
        incomingC.records.add(doc("doc-c", "入院", "新记录", NOW, NOW));
        incoming.patients.addAll(Arrays.asList(incomingA, incomingB, incomingC));

        LocalBackupCodec.ImportResult result = LocalBackupCodec.importPayload(
                target, incoming, ImportMode.MERGE, NOW);
        assertEquals(3, target.size(), "MERGE de-duplicates by patient ID");
        PatientRecord mergedA = find(target, "same-a");
        assertEquals("导入新姓名", mergedA.name);
        assertEquals("导入草稿", mergedA.draftText);
        assertEquals(4, mergedA.records.size());
        assertEquals("本地旧版", findDoc(mergedA.records, "doc-older").content,
                "Older incoming record must not replace newer local");
        assertEquals("导入新版", findDoc(mergedA.records, "doc-winner").content);
        assertEquals("仅本地", findDoc(mergedA.records, "doc-keep").content);
        assertEquals("新增", findDoc(mergedA.records, "doc-added").content);

        PatientRecord mergedB = find(target, "same-b");
        assertEquals("更新的本地患者", mergedB.name, "Older patient snapshot must not replace newer metadata");
        assertEquals("本地新版", findDoc(mergedB.records, "doc-newer").content,
                "Older incoming record must not overwrite newer existing record");
        assertEquals(1, find(target, "new-c").records.size());
        assertEquals(1, result.addedPatients, "Only genuinely new patient is counted as added");
        assertEquals(1, result.updatedPatients, "Only the patient with a newer snapshot/record changed");
        assertEquals(2, result.addedRecords);
        assertEquals(1, result.updatedRecords);

        TemplateCatalogLogic.CustomTemplate localTemplate = new TemplateCatalogLogic.CustomTemplate(
                "tpl_same", "本地新版", "心内科", "本地内容", 10L, 200L, false);
        TemplateCatalogLogic.CustomTemplate staleIncoming = new TemplateCatalogLogic.CustomTemplate(
                "tpl_same", "导入旧版", "心内科", "旧内容", 10L, 100L, false);
        TemplateCatalogLogic.CustomTemplate olderLocal = new TemplateCatalogLogic.CustomTemplate(
                "tpl_other", "本地旧版", "呼吸科", "旧内容", 10L, 100L, false);
        TemplateCatalogLogic.CustomTemplate newerIncoming = new TemplateCatalogLogic.CustomTemplate(
                "tpl_other", "导入新版", "呼吸科", "新内容", 10L, 300L, false);
        TemplateCatalogLogic.CustomTemplate addedTemplate = new TemplateCatalogLogic.CustomTemplate(
                "tpl_added", "新增模板", "外科", "新增内容", 20L, 20L, false);
        List<TemplateCatalogLogic.CustomTemplate> mergedTemplates =
                LocalBackupCodec.mergeCustomTemplates(
                        Arrays.asList(localTemplate, olderLocal),
                        Arrays.asList(staleIncoming, newerIncoming, addedTemplate),
                        ImportMode.MERGE, NOW);
        assertEquals(3, mergedTemplates.size());
        assertEquals("本地新版", findTemplate(mergedTemplates, "tpl_same").name);
        assertEquals("导入新版", findTemplate(mergedTemplates, "tpl_other").name);
        assertEquals("新增模板", findTemplate(mergedTemplates, "tpl_added").name);
        assertEquals("本地新版", localTemplate.name, "Template merge must not mutate existing objects");
    }

    private static void testBackupReplace() {
        List<PatientRecord> target = new ArrayList<>();
        target.add(patient("will-be-removed", PatientRecord.STATUS_ADMITTED, 0L));

        BackupPayload payload = new BackupPayload();
        payload.exportedAtMs = NOW;
        payload.preferences = new BackupPayload.Preferences("indigo", true);
        PatientRecord expired = patient("expired-import", PatientRecord.STATUS_DISCHARGED,
                NOW - DischargePurgePolicy.RETENTION_MS);
        expired.draftText = "应删除草稿";
        expired.records.add(doc("expired-doc", "病程", "应删除", NOW, NOW));
        PatientRecord legacy = patient("legacy-import", PatientRecord.STATUS_DISCHARGED, 0L);
        PatientRecord active = patient("active-import", PatientRecord.STATUS_ADMITTED, 0L);
        payload.patients.addAll(Arrays.asList(expired, legacy, active));

        LocalBackupCodec.ImportResult result = LocalBackupCodec.importPayload(
                target, payload, ImportMode.REPLACE, NOW);
        assertEquals(2, target.size(), "REPLACE removes older local patients and purges expired imports");
        assertNull(findOrNull(target, "will-be-removed"));
        assertNull(findOrNull(target, "expired-import"));
        assertEquals(NOW, find(target, "legacy-import").dischargedAtMs,
                "Legacy dischargedAt fallback runs after import");
        assertNotNull(findOrNull(target, "active-import"));
        assertEquals(1, result.deletedExpiredPatients);
        assertEquals(Collections.singletonList("expired-import"), result.deletedExpiredIds);
        assertEquals(1, expired.records.size(), "Payload object must not be damaged by import");
        assertEquals("应删除草稿", expired.draftText, "Import works on deep copies");
    }

    private static void testYellowParsingEdges() {
        String multiline = "第一段 {{待核:第一行\n第二行}} 结束\n\n第二段 {{待核:跨\n段}}";
        List<YellowMarkEngine.Segment> segments = YellowMarkEngine.parseSegments(multiline);
        assertEquals(4, segments.size());
        assertEquals("第一行\n第二行", segments.get(1).getText());
        assertTrue(segments.get(1).isPending());
        assertEquals("跨\n段", segments.get(3).getText());
        assertEquals(2, YellowMarkEngine.countPending(multiline));
        assertEquals("第一段 第一行\n第二行 结束\n\n第二段 跨\n段",
                YellowMarkEngine.confirmAll(multiline));
        assertEquals(multiline, YellowMarkEngine.confirmOne(multiline, 9));
        assertEquals("第一段 第一行\n第二行 结束\n\n第二段 {{待核:跨\n段}}",
                YellowMarkEngine.confirmOne(multiline, 0));

        String adjacent = "{{待核:甲}}{{待核:乙}}{{待核:丙}}";
        assertEquals(3, YellowMarkEngine.parseSegments(adjacent).size());
        assertEquals(1, YellowMarkEngine.parseSegments(adjacent).get(1).getPendingIndex());
        assertEquals(2, YellowMarkEngine.parseSegments(adjacent).get(2).getPendingIndex());
        assertEquals(3, YellowMarkEngine.countPending(adjacent));
        assertEquals("{{待核:甲}}乙{{待核:丙}}", YellowMarkEngine.confirmOne(adjacent, 1));
        assertEquals("甲{{待核:乙}}{{待核:丙}}", YellowMarkEngine.confirmOne(adjacent, 0));

        String empty = "前{{待核:}}后{{待核:值}}";
        assertEquals(2, YellowMarkEngine.countPending(empty), "Empty marker is still pending verification");
        assertEquals("", YellowMarkEngine.parseSegments(empty).get(1).getText());
        assertEquals("前后值", YellowMarkEngine.confirmAll(empty));
        assertEquals("前{{待核:}}后值", YellowMarkEngine.confirmOne(empty, 1));

        String nested = "前 {{待核:外层 {{待核:内层}} 后";
        assertEquals(1, YellowMarkEngine.countPending(nested));
        assertEquals("前 {{待核:外层 内层 后", YellowMarkEngine.confirmAll(nested));
        String unclosed = "前{{待核:没有结束";
        assertEquals(0, YellowMarkEngine.countPending(unclosed));
        assertEquals(unclosed, YellowMarkEngine.confirmAll(unclosed));
        assertEquals(Collections.emptyList(), YellowMarkEngine.parseSegments(null));
        assertEquals("", YellowMarkEngine.confirmOne(null, 0));
        assertEquals("A", YellowMarkEngine.confirmOne("A", Integer.MAX_VALUE));
        assertEquals("A", YellowMarkEngine.confirmOne("A", -100));
    }

    private static void testTypingGuardAndStatistics() {
        String five = "{{待核:一}}\n{{待核:二}}{{待核:三}} 正文 {{待核:四}}{{待核:五}}";
        YellowMarkEngine.TypingGuardResult guard = YellowMarkEngine.checkBeforeTyping(five);
        assertFalse(guard.canSendDirectly);
        assertFalse(guard.isCanSendDirectly());
        assertEquals(5, guard.pendingCount);
        assertEquals(3, guard.pendingSnippets.size(), "Default guard returns first three snippets");
        assertEquals(Arrays.asList("一", "二", "三"), guard.pendingSnippets);
        assertEquals("一\n二三 正文 四五", guard.cleanText);

        YellowMarkEngine.TypingGuardResult firstOne = YellowMarkEngine.checkBeforeTyping(five, 1);
        assertEquals(Collections.singletonList("一"), firstOne.pendingSnippets);
        assertEquals(5, firstOne.pendingCount);
        assertEquals(0, YellowMarkEngine.checkBeforeTyping(five, 0).pendingSnippets.size());
        assertEquals(0, YellowMarkEngine.checkBeforeTyping(five, -4).pendingSnippets.size());

        YellowMarkEngine.TypingGuardResult clean = YellowMarkEngine.checkBeforeTyping("可直接输入\n第二行");
        assertTrue(clean.canSendDirectly);
        assertEquals(0, clean.pendingCount);
        assertEquals("可直接输入\n第二行", clean.cleanText);
        assertTrue(clean.pendingSnippets.isEmpty());
        YellowMarkEngine.TypingGuardResult nullGuard = YellowMarkEngine.checkBeforeTyping(null);
        assertTrue(nullGuard.canSendDirectly);
        assertEquals("", nullGuard.cleanText);
        assertEquals(0, nullGuard.pendingCount);

        PatientRecord admitted = patient("s1", PatientRecord.STATUS_ADMITTED, 0L);
        ClinicalDoc one = doc("d1", "病程", "病程", "{{待核:A}} {{待核:B}}", 1L, 1L);
        one.pendingYellowCount = 0; // Statistics must recompute rather than trust a stale cache.
        ClinicalDoc cleanDoc = doc("d2", "病程", "病程", "无标记", 1L, 1L);
        ClinicalDoc second = doc("d3", "出院", "出院", "\n{{待核:C}}\n{{待核:D}}", 1L, 1L);
        admitted.records.add(one);
        admitted.records.add(cleanDoc);
        admitted.records.add(second);
        admitted.draftText = "{{待核:E}}";
        PatientRecord discharged = patient("s2", PatientRecord.STATUS_DISCHARGED, NOW);
        discharged.records.add(doc("d4", "病程", "病程", "{{待核:F}}", 1L, 1L));

        YellowMarkEngine.Statistics stats = YellowMarkEngine.aggregateStatistics(Arrays.asList(admitted, null, discharged));
        assertEquals(1, stats.admittedTotal);
        assertEquals(3, stats.docsWithPendingMarks);
        assertEquals(6, stats.totalPendingYellowMarks,
                "Four document marks, one admitted draft mark and one discharged mark");
        assertEquals(stats.admittedTotal, stats.getAdmittedTotal());
        assertEquals(0, YellowMarkEngine.aggregateStatistics(Collections.<PatientRecord>emptyList()).admittedTotal);
    }

    private static void testRealBuiltInAssets() {
        String json = readFanwenAsset();
        TemplateCatalogLogic catalog = TemplateCatalogLogic.fromBuiltInJson(json);
        assertEquals(5, catalog.getBuiltInCategories().size());
        assertEquals(5, catalog.getAllCategories().size());
        assertEquals(30, catalog.getAllBuiltInTemplates().size());
        assertTrue(catalog.getBuiltInCategories().containsAll(Arrays.asList(
                "入院记录", "首次病程记录", "日常病程记录", "主任医师查房记录", "出院记录")));

        Set<String> ids = new HashSet<>();
        for (String category : catalog.getBuiltInCategories()) {
            List<TemplateCatalogLogic.BuiltInTemplate> essays = catalog.getBuiltInTemplates(category);
            assertEquals(6, essays.size(), "Every category must expose all six model essays");
            for (int i = 0; i < essays.size(); i++) {
                TemplateCatalogLogic.BuiltInTemplate essay = catalog.getBuiltInTemplate(category, i);
                assertNotNull(essay);
                assertEquals(essay, catalog.getTemplateByCategoryAndIndex(category, i));
                assertEquals(essay, catalog.getTemplateById(essay.id));
                assertTrue(ids.add(essay.id), "Built-in ids must be unique");
                assertTrue(essay.index == i);
                assertEquals(category, essay.category);
                assertTrue(essay.title != null && !essay.title.trim().isEmpty());
                assertTrue(essay.content != null && essay.content.length() > 100);
                assertEquals(essay.content, essay.getText());
            }
        }
        assertNull(catalog.getBuiltInTemplate("入院记录", -1));
        assertNull(catalog.getBuiltInTemplate("入院记录", 6));
        assertNull(catalog.getBuiltInTemplate("不存在", 0));
        assertNull(catalog.getTemplateById("missing"));
        assertThrows(IllegalArgumentException.class,
                () -> TemplateCatalogLogic.fromBuiltInJson("{\"入院记录\":["),
                "Malformed built-in JSON must fail clearly");
    }

    private static void testTemplateCrudAndPersistence() {
        TemplateCatalogLogic catalog = new TemplateCatalogLogic();
        TemplateCatalogLogic.CustomTemplate created = catalog.createCustomTemplate(
                "  会诊记录  ", "  心内科  ", "【目的】\n【意见】" , 100L);
        assertEquals("会诊记录", created.name);
        assertEquals("心内科", created.department);
        assertEquals("【目的】\n【意见】", created.content);
        assertEquals(created.content, created.format, "Legacy format alias must stay synchronized");
        assertEquals(100L, created.createdAtMs);
        assertEquals(100L, created.updatedAtMs);
        assertNotNull(created.id);
        assertEquals(created.name, catalog.getCustomTemplate(created.id).name);
        assertEquals(1, catalog.getCustomTemplates().size());

        assertThrows(IllegalArgumentException.class,
                () -> catalog.createCustomTemplate(" ", "心内科", "内容", 200L), "name must be non-empty");
        assertThrows(IllegalArgumentException.class,
                () -> catalog.createCustomTemplate("标题", "\t", "内容", 200L), "department must be non-empty");
        assertThrows(IllegalArgumentException.class,
                () -> catalog.createCustomTemplate("标题", "心内科", "\n", 200L), "content must be non-empty");

        TemplateCatalogLogic.CustomTemplate updated = catalog.updateCustomTemplate(
                created.id, "会诊记录（新）", "呼吸内科", "【新内容】", 250L);
        assertNotNull(updated);
        assertEquals("会诊记录（新）", catalog.getCustomTemplate(created.id).name);
        assertEquals("呼吸内科", catalog.getCustomTemplate(created.id).department);
        assertEquals("【新内容】", catalog.getCustomTemplate(created.id).content);
        assertEquals(250L, catalog.getCustomTemplate(created.id).updatedAtMs);
        assertThrows(IllegalArgumentException.class,
                () -> catalog.updateCustomTemplate(created.id, "", "心内科", "内容", 300L));
        assertNull(catalog.updateCustomTemplate("missing", "标题", "科室", "内容", 300L));

        String persisted = TemplateCatalogLogic.encodeCustomTemplates(catalog.getCustomTemplates());
        assertTrue(persisted.contains("\"format\":\"【新内容】\""), "Legacy format field remains readable");
        assertTrue(persisted.contains("\"department\":\"呼吸内科\""));
        assertTrue(persisted.contains("\"content\":\"【新内容】\""));
        List<TemplateCatalogLogic.CustomTemplate> restored =
                TemplateCatalogLogic.decodeCustomTemplates(persisted);
        assertEquals(1, restored.size());
        assertEquals(created.id, restored.get(0).id);
        assertEquals("会诊记录（新）", restored.get(0).name);
        assertEquals("呼吸内科", restored.get(0).department);
        assertEquals("【新内容】", restored.get(0).content);
        assertEquals(250L, restored.get(0).updatedAtMs);

        List<TemplateCatalogLogic.CustomTemplate> legacy = TemplateCatalogLogic.decodeCustomTemplates(
                "[{\"name\":\"旧模板\",\"format\":\"第一行\\n第二行\"}]");
        assertEquals(1, legacy.size());
        assertFalse(legacy.get(0).id.trim().isEmpty());
        assertEquals(TemplateCatalogLogic.DEFAULT_DEPARTMENT, legacy.get(0).department);
        assertEquals("第一行\n第二行", legacy.get(0).content);
        assertEquals(legacy.get(0).content, legacy.get(0).format);
        assertEquals(legacy.size(), TemplateCatalogLogic.decodeCustomTemplates(
                TemplateCatalogLogic.encodeCustomTemplates(legacy)).size());

        assertTrue(catalog.deleteCustomTemplate(created.id));
        assertNull(catalog.getCustomTemplate(created.id));
        assertFalse(catalog.deleteCustomTemplate(created.id));
        assertFalse(catalog.deleteCustomTemplate(null));
        assertThrows(IllegalArgumentException.class,
                () -> TemplateCatalogLogic.decodeCustomTemplates("[{\"name\":\"空\",\"content\":\"   \"}]"),
                "Empty persisted template content must fail validation");
    }

    private static String readFanwenAsset() {
        List<Path> candidates = Arrays.asList(
                Paths.get("android-app", "assets", "kb", "fanwen.json"),
                Paths.get("assets", "kb", "fanwen.json"),
                Paths.get("ble-hid-typer", "android-app", "assets", "kb", "fanwen.json")
        );
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate)) {
                try {
                    return new String(Files.readAllBytes(candidate), StandardCharsets.UTF_8);
                } catch (Exception e) {
                    throw new AssertionError("Cannot read fanwen asset " + candidate, e);
                }
            }
        }
        throw new AssertionError("Real assets/kb/fanwen.json was not found from " + Paths.get("").toAbsolutePath());
    }

    private static PatientRecord patient(String id, String status, long dischargedAtMs) {
        PatientRecord patient = new PatientRecord();
        patient.id = id;
        patient.name = id;
        patient.status = status;
        patient.dischargedAtMs = dischargedAtMs;
        patient.createdAtMs = NOW - 10L * DAY;
        return patient;
    }

    private static ClinicalDoc doc(String id, String type, String content, long created, long updated) {
        return new ClinicalDoc(id, type, type, content, created, updated,
                YellowMarkEngine.countPending(content));
    }

    private static ClinicalDoc doc(String id, String type, String title, String content,
                                   long created, long updated) {
        return new ClinicalDoc(id, type, title, content, created, updated,
                YellowMarkEngine.countPending(content));
    }

    private static List<String> ids(List<PatientRecord> patients) {
        List<String> ids = new ArrayList<>();
        for (PatientRecord patient : patients) ids.add(patient.id);
        return ids;
    }

    private static PatientRecord find(List<PatientRecord> patients, String id) {
        PatientRecord found = findOrNull(patients, id);
        if (found == null) fail("Missing patient " + id);
        return found;
    }

    private static PatientRecord findOrNull(List<PatientRecord> patients, String id) {
        for (PatientRecord patient : patients) {
            if (id.equals(patient.id)) return patient;
        }
        return null;
    }

    private static ClinicalDoc findDoc(List<ClinicalDoc> docs, String id) {
        for (ClinicalDoc doc : docs) {
            if (id.equals(doc.id)) return doc;
        }
        fail("Missing document " + id);
        return null;
    }

    private static TemplateCatalogLogic.CustomTemplate findTemplate(
            List<TemplateCatalogLogic.CustomTemplate> templates, String id) {
        for (TemplateCatalogLogic.CustomTemplate template : templates) {
            if (id.equals(template.id)) return template;
        }
        fail("Missing template " + id);
        return null;
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static <T extends Throwable> T assertThrows(
            Class<T> expected, ThrowingRunnable runnable, String message) {
        try {
            runnable.run();
        } catch (Throwable actual) {
            if (expected.isInstance(actual)) return expected.cast(actual);
            throw new AssertionError((message != null ? message + " | " : "")
                    + "Expected " + expected.getSimpleName() + " but got "
                    + actual.getClass().getSimpleName() + ": " + actual.getMessage(), actual);
        }
        throw new AssertionError(message != null ? message : "Expected " + expected.getSimpleName());
    }

    private static <T extends Throwable> T assertThrows(Class<T> expected, ThrowingRunnable runnable) {
        return assertThrows(expected, runnable, null);
    }
}

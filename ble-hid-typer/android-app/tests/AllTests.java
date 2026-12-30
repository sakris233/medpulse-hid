package com.bletyper.app.tests;

import com.bletyper.app.model.ApiProviderPreset;
import com.bletyper.app.model.ClinicalDoc;
import com.bletyper.app.model.PatientRecord;
import com.bletyper.app.model.TextRedactor;
import com.bletyper.app.model.ThemePalette;
import com.bletyper.app.model.YellowMarkEngine;

import java.util.List;

import static com.bletyper.app.tests.TestAssert.assertEquals;
import static com.bletyper.app.tests.TestAssert.assertFalse;
import static com.bletyper.app.tests.TestAssert.assertNotNull;
import static com.bletyper.app.tests.TestAssert.assertNull;
import static com.bletyper.app.tests.TestAssert.assertTrue;

/**
 * Pure Java unit test suite entry point (zero Android SDK dependency).
 */
public final class AllTests {
    private static int passed = 0;
    private static int failed = 0;

    private AllTests() {
    }

    public static void main(String[] args) {
        run("PatientRecord defaults and helpers", AllTests::testPatientRecordDefaultsAndHelpers);
        run("ClinicalDoc construction and pending refresh", AllTests::testClinicalDocConstructionAndRefresh);
        run("YellowMarkEngine parse and count", AllTests::testYellowMarkEngineParseAndCount);
        run("YellowMarkEngine confirmOne, confirmAll, and strip", AllTests::testYellowMarkEngineConfirmAndStrip);
        run("YellowMarkEngine null, unclosed, and nested safety", AllTests::testYellowMarkEngineEdgeCases);
        run("ApiProviderPreset order, DeepSeek official, and lookup", AllTests::testApiProviderPresetContracts);
        run("TextRedactor preserves clinical identity and toggles masking", AllTests::testTextRedactorContracts);
        run("ThemePalette tokens, accents, and ARGB parsing", AllTests::testThemePaletteContracts);
        int wave0Count = passed + failed;

        Wave1ATests.registerAll(AllTests::run);
        int wave1ACount = (passed + failed) - wave0Count;

        Wave1BTests.registerAll(AllTests::run);
        int wave1BCount = (passed + failed) - wave0Count - wave1ACount;

        Wave4Tests.registerAll(AllTests::run);
        int wave4Count = (passed + failed) - wave0Count - wave1ACount - wave1BCount;

        Wave5Tests.registerAll(AllTests::run);
        int wave5Count = (passed + failed) - wave0Count - wave1ACount - wave1BCount - wave4Count;

        Wave6Tests.registerAll(AllTests::run);
        int wave6Count = (passed + failed) - wave0Count - wave1ACount - wave1BCount
                - wave4Count - wave5Count;

        Wave7Tests.registerAll(AllTests::run);
        int wave7Count = (passed + failed) - wave0Count - wave1ACount - wave1BCount
                - wave4Count - wave5Count - wave6Count;

        int total = passed + failed;
        System.out.println("========================================");
        System.out.println("Summary: Total=" + total + ", Passed=" + passed + ", Failed=" + failed
                + " (Wave0=" + wave0Count + ", Wave1A=" + wave1ACount + ", Wave1B=" + wave1BCount
                + ", Wave4=" + wave4Count + ", Wave5=" + wave5Count + ", Wave6=" + wave6Count
                + ", Wave7=" + wave7Count + ")");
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

    private static void testPatientRecordDefaultsAndHelpers() {
        PatientRecord patient = new PatientRecord();
        assertEquals(PatientRecord.STATUS_ADMITTED, patient.status, "Default status should be admitted");
        assertEquals(0L, patient.dischargedAtMs, "Default dischargedAtMs should be 0");
        assertFalse(patient.isDischarged(), "New patient should not be discharged");
        assertNotNull(patient.records, "Records list should be initialized");
        assertEquals(0, patient.records.size(), "Records list should start empty");
        assertFalse(patient.hasPendingYellow(), "Empty patient has no pending yellow");

        patient.bedNo = "12床";
        patient.name = "张伟";
        patient.gender = "男";
        patient.age = "56岁";
        patient.admNo = "ZY20260012";
        patient.phone = "13812345678";
        patient.draftText = "体温 {{待核:38.2℃}}，余查体未见异常。";

        ClinicalDoc doc = new ClinicalDoc("doc_1", "入院记录", "首次入院", "血压 {{待核:145/90mmHg}}", 100L, 200L, 0);
        doc.refreshPendingYellowCount();
        patient.records.add(doc);

        assertEquals(1, patient.countRecordPendingYellow(), "Record pending count");
        assertEquals(1, patient.countDraftPendingYellow(), "Draft pending count");
        assertEquals(2, patient.totalPendingYellowCount(), "Total pending count");
        assertTrue(patient.hasPendingYellow(), "Patient should have pending yellow");
        assertEquals("12床 张伟（男 56岁）", patient.displayLabel(), "Display label format");

        patient.status = PatientRecord.STATUS_DISCHARGED;
        patient.dischargedAtMs = 1766500000000L;
        assertTrue(patient.isDischarged(), "Status discharged check");
    }

    private static void testClinicalDocConstructionAndRefresh() {
        ClinicalDoc emptyDoc = new ClinicalDoc();
        assertEquals("", emptyDoc.id);
        assertEquals("", emptyDoc.docType);
        assertEquals("", emptyDoc.title);
        assertEquals("", emptyDoc.content);
        assertEquals(0L, emptyDoc.createdAtMs);
        assertEquals(0L, emptyDoc.updatedAtMs);
        assertEquals(0, emptyDoc.pendingYellowCount);
        assertFalse(emptyDoc.hasPendingYellow());

        ClinicalDoc doc = new ClinicalDoc(
                "c1", "病程记录", "首次病程",
                "主诉：{{待核:咳嗽3天}}，辅检：{{待核:白细胞11.2}}",
                1000L, 2000L, 0);
        int count = doc.refreshPendingYellowCount();
        assertEquals(2, count, "Should count 2 pending yellow markers");
        assertEquals(2, doc.pendingYellowCount, "Field should be updated");
        assertTrue(doc.hasPendingYellow(), "Should report pending yellow");
    }

    private static void testYellowMarkEngineParseAndCount() {
        String text = "血压 {{待核:140/90mmHg}}，心率 {{待核:88次/分}}，律齐。";
        List<YellowMarkEngine.Segment> segs = YellowMarkEngine.parseSegments(text);
        assertEquals(5, segs.size(), "Expected 5 segments");

        assertEquals("血压 ", segs.get(0).getText());
        assertFalse(segs.get(0).isPending());
        assertEquals(-1, segs.get(0).getPendingIndex());

        assertEquals("140/90mmHg", segs.get(1).getText());
        assertTrue(segs.get(1).isPending());
        assertEquals(0, segs.get(1).getPendingIndex());

        assertEquals("，心率 ", segs.get(2).getText());
        assertFalse(segs.get(2).isPending());

        assertEquals("88次/分", segs.get(3).getText());
        assertTrue(segs.get(3).isPending());
        assertEquals(1, segs.get(3).getPendingIndex());

        assertEquals("，律齐。", segs.get(4).getText());
        assertFalse(segs.get(4).isPending());

        assertEquals(2, YellowMarkEngine.countPending(text));
        assertTrue(YellowMarkEngine.hasPending(text));
    }

    private static void testYellowMarkEngineConfirmAndStrip() {
        String text = "A {{待核:第一项}} B {{待核:第二项}} C";

        assertEquals("A 第一项 B {{待核:第二项}} C", YellowMarkEngine.confirmOne(text, 0));
        assertEquals("A {{待核:第一项}} B 第二项 C", YellowMarkEngine.confirmOne(text, 1));
        assertEquals(text, YellowMarkEngine.confirmOne(text, -1), "Negative index returns original");
        assertEquals(text, YellowMarkEngine.confirmOne(text, 2), "Out-of-bounds index returns original");

        String confirmedAll = YellowMarkEngine.confirmAll(text);
        assertEquals("A 第一项 B 第二项 C", confirmedAll);
        assertEquals(0, YellowMarkEngine.countPending(confirmedAll));
        assertFalse(YellowMarkEngine.hasPending(confirmedAll));

        assertEquals("A 第一项 B 第二项 C", YellowMarkEngine.stripMarkersForTyping(text));
    }

    private static void testYellowMarkEngineEdgeCases() {
        assertEquals(0, YellowMarkEngine.parseSegments(null).size());
        assertEquals(0, YellowMarkEngine.parseSegments("").size());
        assertEquals(0, YellowMarkEngine.countPending(null));
        assertFalse(YellowMarkEngine.hasPending(null));
        assertEquals("", YellowMarkEngine.confirmOne(null, 0));
        assertEquals("", YellowMarkEngine.confirmAll(null));
        assertEquals("", YellowMarkEngine.stripMarkersForTyping(null));

        String unclosed = "化验提示 {{待核:未闭合内容";
        List<YellowMarkEngine.Segment> unclosedSegs = YellowMarkEngine.parseSegments(unclosed);
        assertEquals(1, unclosedSegs.size(), "Unclosed marker stays single plain segment");
        assertFalse(unclosedSegs.get(0).isPending());
        assertEquals(unclosed, unclosedSegs.get(0).getText());
        assertEquals(0, YellowMarkEngine.countPending(unclosed));
        assertEquals(unclosed, YellowMarkEngine.confirmAll(unclosed));

        String nested = "前 {{待核:外层 {{待核:内层}} 后";
        assertEquals(1, YellowMarkEngine.countPending(nested), "Nested outer prefix kept verbatim, inner parsed");
        assertEquals("前 {{待核:外层 内层 后", YellowMarkEngine.confirmOne(nested, 0));
        assertEquals("前 {{待核:外层 内层 后", YellowMarkEngine.stripMarkersForTyping(nested));
    }

    private static void testApiProviderPresetContracts() {
        List<ApiProviderPreset> presets = ApiProviderPreset.presets();
        assertEquals(5, presets.size(), "Must define exactly 5 presets");

        ApiProviderPreset first = presets.get(0);
        assertEquals(ApiProviderPreset.ID_DEEPSEEK, first.id, "First preset must be DeepSeek Official");
        assertEquals("https://api.deepseek.com", first.baseUrl);
        assertEquals("/v1/chat/completions", first.chatPath);
        assertEquals("deepseek-chat", first.chatModel);
        assertEquals(ApiProviderPreset.AsrMode.DEEPSEEK_TOOLS_ASR, first.asrMode);
        assertEquals("/v1/tools/asr", first.asrPath);
        assertEquals(ApiProviderPreset.OcrMode.DEEPSEEK_TOOLS_OCR, first.ocrMode);
        assertEquals("/v1/tools/ocr", first.ocrPath);

        assertEquals(ApiProviderPreset.ID_SILICONFLOW, presets.get(1).id);
        assertEquals(ApiProviderPreset.AsrMode.OPENAI_AUDIO_TRANSCRIPTIONS, presets.get(1).asrMode);
        assertEquals(ApiProviderPreset.OcrMode.OPENAI_VISION_CHAT, presets.get(1).ocrMode);

        assertEquals(ApiProviderPreset.ID_ZHIPU, presets.get(2).id);
        assertEquals(ApiProviderPreset.ID_DASHSCOPE, presets.get(3).id);
        assertEquals(ApiProviderPreset.ID_CUSTOM, presets.get(4).id);

        assertEquals(first, ApiProviderPreset.findById("deepseek"));
        assertEquals(first, ApiProviderPreset.findById("DEEPSEEK"));
        assertNull(ApiProviderPreset.findById("nonexistent"));
        assertEquals(first, ApiProviderPreset.findByIdOrDefault("nonexistent"));
        assertEquals("https://api.deepseek.com/v1/tools/asr",
                ApiProviderPreset.resolveEndpointUrl(first.baseUrl, first.asrPath));
    }

    private static void testTextRedactorContracts() {
        assertNull(TextRedactor.redact(null, true), "null stays null");
        assertEquals("", TextRedactor.redact("", true), "empty stays empty");

        String sample = "床号：12床，姓名：张伟，住院号：2026041201，日期：2026-12-24，"
                + "手机：13812345678，身份证：11010119900101123X，另一位：31010119880512456x，"
                + "长流水号：1381234567890123456789。";

        assertEquals(sample, TextRedactor.redact(sample, false), "Disabled flag must return verbatim");

        String redacted = TextRedactor.redact(sample, true);
        assertTrue(redacted.contains("床号：12床"), "Bed number must be preserved");
        assertTrue(redacted.contains("姓名：张伟"), "Patient name must be preserved");
        assertTrue(redacted.contains("住院号：2026041201"), "Admission number must be preserved");
        assertTrue(redacted.contains("日期：2026-12-24"), "Date must be preserved");
        assertTrue(redacted.contains("长流水号：1381234567890123456789"), "Overlong number must not be partially masked");

        assertTrue(redacted.contains("手机：138****5678"), "11-digit phone must be masked");
        assertFalse(redacted.contains("13812345678，"), "Raw phone must not remain");
        assertTrue(redacted.contains("身份证：110101********123X"), "18-digit ID ending with X must be masked");
        assertTrue(redacted.contains("另一位：310101********456x"), "18-digit ID ending with x must be masked");
    }

    private static void testThemePaletteContracts() {
        assertEquals("#F5F5F7", ThemePalette.CANVAS);
        assertEquals("#FFFFFF", ThemePalette.CARD);
        assertEquals("#111827", ThemePalette.TEXT_PRIMARY);
        assertEquals("#4B5563", ThemePalette.TEXT_SECONDARY);
        assertEquals("rgba(15,23,42,0.07)", ThemePalette.BORDER_SUBTLE);

        assertEquals(4, ThemePalette.Accent.values().length, "Must have 4 accent presets");
        assertEquals("#2563EB", ThemePalette.Accent.CLINICAL_BLUE.hex);
        assertEquals("#0D9488", ThemePalette.Accent.TEAL.hex);
        assertEquals("#4F46E5", ThemePalette.Accent.INDIGO.hex);
        assertEquals("#27272A", ThemePalette.Accent.GRAPHITE.hex);

        assertEquals(ThemePalette.Accent.TEAL, ThemePalette.Accent.fromId("teal"));
        assertEquals(ThemePalette.Accent.INDIGO, ThemePalette.Accent.fromId("INDIGO"));
        assertEquals(ThemePalette.Accent.CLINICAL_BLUE, ThemePalette.Accent.fromId("unknown"));
        assertEquals(ThemePalette.Accent.CLINICAL_BLUE, ThemePalette.Accent.fromId(null));

        assertEquals(0xFF2563EB, ThemePalette.Accent.CLINICAL_BLUE.argb());
        assertEquals(0x120F172A, ThemePalette.parseColorArgb(ThemePalette.BORDER_SUBTLE));
    }
}

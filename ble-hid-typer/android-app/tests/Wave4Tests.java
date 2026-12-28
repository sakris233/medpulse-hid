package com.bletyper.app.tests;

import com.bletyper.app.AiMedicalClient;
import com.bletyper.app.ai.MedicalPromptBuilder;
import com.bletyper.app.ai.PatientInfoExtractor;
import com.bletyper.app.ai.PatientInfoExtractor.ExtractedPatientInfo;
import com.bletyper.app.ai.SimpleJson;
import com.bletyper.app.model.ApiProviderPreset;
import com.bletyper.app.model.ClinicalDoc;
import com.bletyper.app.model.PatientRecord;
import com.bletyper.app.model.TypingTextSanitizer;
import com.bletyper.app.model.YellowMarkEngine;
import com.bletyper.app.store.LocalBackupCodec;
import com.bletyper.app.store.LocalBackupCodec.BackupPayload;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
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

/** Wave 4 pure-Java core logic tests: extraction, sanitizer, draft isolation, and backup compatibility. */
public final class Wave4Tests {
    private static final String TRANSCRIPT =
            "16床王建军、男、54岁、住院证号2026122806、手机号13812345678、右上腹痛胆囊结石";

    private Wave4Tests() {
    }

    public static void registerAll(BiConsumer<String, Runnable> runner) {
        runner.accept("Wave4 patient extraction prompt contracts", checked(Wave4Tests::testExtractionPrompts));
        runner.accept("Wave4 strict JSON extraction and normalization", checked(Wave4Tests::testStrictJsonExtraction));
        runner.accept("Wave4 fenced/prose JSON tolerance and malformed input", checked(Wave4Tests::testTolerantExtractionParsing));
        runner.accept("Wave4 regex fallback realistic and labeled transcripts", checked(Wave4Tests::testRegexFallback));
        runner.accept("Wave4 regex fallback extracts letter-prefixed beds", checked(Wave4Tests::testLetterPrefixedBedExtraction));
        runner.accept("Wave4 LLM-wins field-by-field fallback merge", checked(Wave4Tests::testExtractionMerge));
        runner.accept("Wave4 typing sanitizer Markdown removal and marker preservation", checked(Wave4Tests::testTypingSanitizer));
        runner.accept("Wave4 typing sanitizer fences inline code and blockquotes", checked(Wave4Tests::testTypingSanitizerBlocksAndInlineCode));
        runner.accept("Wave4 typing sanitizer preserves line-start clinical inequalities",
                checked(Wave4Tests::testTypingSanitizerPreservesClinicalInequalities));
        runner.accept("Wave4 clinical prompt plain-text contract", checked(Wave4Tests::testPlainTextPromptHardening));
        runner.accept("Wave4 PatientRecord per-document-type draft isolation", checked(Wave4Tests::testPatientRecordDrafts));
        runner.accept("Wave4 PatientRecord pending counts include per-document drafts", checked(Wave4Tests::testPatientRecordPendingCountsIncludeDocTypeDrafts));
        runner.accept("Wave4 PatientStore draft bridge source contract", Wave4Tests::testPatientStoreDraftBridgeContract);
        runner.accept("Wave4 backup docTypeDrafts round-trip and old-payload default", checked(Wave4Tests::testBackupDraftRoundTrip));
        runner.accept("Wave4 backup merge and deep-copy draft isolation", checked(Wave4Tests::testBackupDraftIsolation));
        runner.accept("Wave4 AI extraction redaction and malformed fallback seam", checked(Wave4Tests::testAiExtractionRedactionAndFallback));
        runner.accept("Wave4 async extraction callback error path", checked(Wave4Tests::testAiExtractionAsyncError));
        runner.accept("Wave4 pending statistics include admitted drafts and reconcile confirmations", checked(Wave4Tests::testAggregateStatisticsWithDraftTypesAndReconciliation));
    }

    private static void testExtractionPrompts() {
        String system = PatientInfoExtractor.buildExtractionSystemPrompt();
        assertTrue(system.contains("只输出一个严格 JSON 对象"), "strict single JSON instruction");
        assertTrue(system.contains("严禁猜测"), "must prohibit fabrication");
        assertTrue(system.contains("空字符串"), "missing fields must be empty strings");
        for (String key : Arrays.asList("bedNo", "name", "gender", "age", "admNo", "phone",
                "diagnosis", "suggestedTemplateKeyword")) {
            assertTrue(system.contains("\"" + key + "\""), "system prompt must name " + key);
        }
        String user = PatientInfoExtractor.buildExtractionUserPrompt(TRANSCRIPT);
        assertTrue(user.contains(TRANSCRIPT), "user prompt must carry the transcript verbatim");
        assertTrue(user.contains("不得虚构"), "user prompt repeats no-fabrication rule");
        assertTrue(PatientInfoExtractor.buildExtractionUserPrompt(null).contains("【语音转写结束】"));
    }

    private static void testStrictJsonExtraction() {
        String response = "{\"bedNo\":\"16 床\",\"name\":\" 王建军 \",\"gender\":\"男性\","
                + "\"age\":54,\"admNo\":\"2026122806\",\"phone\":\"138 1234 5678\","
                + "\"diagnosis\":\"右上腹痛胆囊结石\",\"suggestedTemplateKeyword\":\"首次病程\"}";
        ExtractedPatientInfo result = PatientInfoExtractor.parseExtractionResponse(response);
        assertEquals("16床", result.bedNo);
        assertEquals("王建军", result.name);
        assertEquals("男", result.gender);
        assertEquals("54", result.age, "numeric age should format without a trailing .0");
        assertEquals("2026122806", result.admNo);
        assertEquals("13812345678", result.phone);
        assertEquals("右上腹痛胆囊结石", result.diagnosis);
        assertEquals("首次病程记录", result.suggestedTemplateKeyword);
        assertFalse(result.usedFallbackRegex);
        assertEquals(response, result.rawResponse);

        String maskedJson = "{\"gender\":\"female\",\"age\":\"54岁\",\"phone\":\"138****5678\"}";
        ExtractedPatientInfo feminine = PatientInfoExtractor.parseExtractionResponse(maskedJson);
        assertEquals("女", feminine.gender);
        assertEquals("54岁", feminine.age);
        assertEquals("", feminine.phone, "masked phone output must never be treated as a complete phone");
        assertEquals("", feminine.bedNo);
        assertEquals("", feminine.diagnosis);
        assertEquals(maskedJson, feminine.rawResponse);
    }

    private static void testTolerantExtractionParsing() {
        String raw = "模型说明：以下为抽取结果。\n```json\n"
                + "{\"bedNo\":\"16床\",\"name\":\"王建军\",\"gender\":\"男\","
                + "\"age\":\"54岁\",\"admNo\":\"2026122806\",\"phone\":\"13812345678\","
                + "\"diagnosis\":\"\",\"suggestedTemplateKeyword\":\"\"}\n```\n请人工核对。";
        ExtractedPatientInfo fenced = PatientInfoExtractor.parseExtractionResponse(raw);
        assertEquals("16床", fenced.bedNo);
        assertEquals("", fenced.diagnosis, "missing diagnosis must stay empty rather than be invented");
        assertEquals("", fenced.suggestedTemplateKeyword);
        assertEquals(raw, fenced.rawResponse, "raw response remains available verbatim");

        String prose = "我先核对转写，结果如下 {\"name\":\"王建军\",\"gender\":\"男\"}，其余未提及。";
        ExtractedPatientInfo parsed = PatientInfoExtractor.parseExtractionResponse(prose);
        assertEquals("王建军", parsed.name);
        assertEquals("", parsed.phone);
        assertEquals("", parsed.age);

        ExtractedPatientInfo afterNoise = PatientInfoExtractor.parseExtractionResponse(
                "说明 {不是JSON}，最终结果 {\"name\":\"王建军\",\"gender\":\"男\"}，其余未提及。");
        assertEquals("王建军", afterNoise.name, "a later balanced object is tried when prose contains braces");
        assertEquals("男", afterNoise.gender);

        assertThrows(IllegalArgumentException.class,
                () -> PatientInfoExtractor.parseExtractionResponse("无法解析为患者 JSON"));
        assertThrows(IllegalArgumentException.class, () -> PatientInfoExtractor.parseExtractionResponse(null));
    }

    private static void testRegexFallback() {
        ExtractedPatientInfo fallback = PatientInfoExtractor.extractByRegexFallback(TRANSCRIPT);
        assertEquals("16床", fallback.bedNo);
        assertEquals("王建军", fallback.name);
        assertEquals("男", fallback.gender);
        assertEquals("54岁", fallback.age);
        assertEquals("2026122806", fallback.admNo);
        assertEquals("13812345678", fallback.phone);
        assertEquals("右上腹痛胆囊结石", fallback.diagnosis);
        assertEquals("", fallback.suggestedTemplateKeyword, "template type was not explicitly spoken");
        assertTrue(fallback.usedFallbackRegex);

        ExtractedPatientInfo labeled = PatientInfoExtractor.extractByRegexFallback(
                "床号：18 床，患者姓名：李娜，性别女，年龄：37岁，住院号 ZY-20260018，"
                        + "联系电话 13987654321，诊断：2型糖尿病");
        assertEquals("18床", labeled.bedNo);
        assertEquals("李娜", labeled.name);
        assertEquals("女", labeled.gender);
        assertEquals("37岁", labeled.age);
        assertEquals("ZY-20260018", labeled.admNo);
        assertEquals("13987654321", labeled.phone);
        assertEquals("2型糖尿病", labeled.diagnosis);

        ExtractedPatientInfo femalePatient = PatientInfoExtractor.extractByRegexFallback(
                "王建军，女患者，45岁");
        assertEquals("王建军", femalePatient.name);
        assertEquals("女", femalePatient.gender);
        assertEquals("45岁", femalePatient.age);
        ExtractedPatientInfo femaleWithLabel = PatientInfoExtractor.extractByRegexFallback(
                "王建军，女性患者，45岁");
        assertEquals("王建军", femaleWithLabel.name);
        assertEquals("女", femaleWithLabel.gender);

        ExtractedPatientInfo labeledNumberAge = PatientInfoExtractor.extractByRegexFallback(
                "12 床、张伟、男性、年龄 46，高血压");
        assertEquals("12床", labeledNumberAge.bedNo);
        assertEquals("张伟", labeledNumberAge.name);
        assertEquals("46", labeledNumberAge.age);
        assertEquals("高血压", labeledNumberAge.diagnosis);

        ExtractedPatientInfo noName = PatientInfoExtractor.extractByRegexFallback(
                "姓名：男，性别：女，年龄：40岁");
        assertEquals("", noName.name, "gender labels/values must not be captured as a patient name");
        assertEquals("女", noName.gender);
        assertEquals("40岁", noName.age);

        ExtractedPatientInfo empty = PatientInfoExtractor.extractByRegexFallback("请稍等，查房马上开始");
        assertEquals("", empty.bedNo);
        assertEquals("", empty.name);
        assertEquals("", empty.phone);
        assertEquals("", empty.diagnosis);
        assertTrue(empty.usedFallbackRegex);
    }

    private static void testExtractionMerge() {
        ExtractedPatientInfo llm = PatientInfoExtractor.parseExtractionResponse(
                "{\"bedNo\":\"16床\",\"name\":\"王建国\",\"gender\":\"\",\"age\":\"\","
                        + "\"admNo\":\"LLM-001\",\"phone\":\"138****5678\","
                        + "\"diagnosis\":\"急性胆囊炎\",\"suggestedTemplateKeyword\":\"\"}");
        ExtractedPatientInfo fallback = PatientInfoExtractor.extractByRegexFallback(TRANSCRIPT);
        ExtractedPatientInfo merged = PatientInfoExtractor.mergeWithFallback(llm, fallback);
        assertEquals("王建国", merged.name, "LLM value wins over fallback");
        assertEquals("LLM-001", merged.admNo, "LLM value wins over fallback");
        assertEquals("急性胆囊炎", merged.diagnosis, "LLM value wins over fallback");
        assertEquals("男", merged.gender, "missing LLM field comes from fallback");
        assertEquals("54岁", merged.age, "missing LLM field comes from fallback");
        assertEquals("13812345678", merged.phone, "masked LLM phone is missing and fills from raw local fallback");
        assertTrue(merged.usedFallbackRegex);
        assertEquals(llm.rawResponse, merged.rawResponse);

        ExtractedPatientInfo complete = new ExtractedPatientInfo(
                "1床", "张三", "男", "30岁", "A-001", "13900001111", "肺炎", "入院记录", false, "{} ");
        ExtractedPatientInfo untouched = PatientInfoExtractor.mergeWithFallback(complete, fallback);
        assertEquals("张三", untouched.name);
        assertEquals("A-001", untouched.admNo);
        assertFalse(untouched.usedFallbackRegex, "fallback is not marked used when LLM supplied every field");

        ExtractedPatientInfo onlyFallback = PatientInfoExtractor.mergeWithFallback(null, fallback);
        assertEquals("王建军", onlyFallback.name);
        assertTrue(onlyFallback.usedFallbackRegex);
        assertEquals("", PatientInfoExtractor.mergeWithFallback(
                new ExtractedPatientInfo("", "", "", "", "", "", "", "", false, "{}"),
                PatientInfoExtractor.extractByRegexFallback("无信息")).phone,
                "absent fields remain empty");
    }

    private static void testTypingSanitizer() {
        String raw = "# 入院记录\r\n**姓名**：王建军\r\n---\r\n## 【主诉】\r\n"
                + "- 右上腹痛\r\n* 恶心\r\n1. 既往体健\r\n\r\n\r\n\r\n"
                + "3*4cm，3×4cm\r\n这是*重点*内容，__内容__，这是_斜体_文字\r\n"
                + "**{{待核:### 保留 **星号**}}**";
        String expected = "入院记录\n姓名：王建军\n\n【主诉】\n· 右上腹痛\n· 恶心\n1. 既往体健\n\n"
                + "3*4cm，3×4cm\n这是重点内容，内容，这是斜体文字\n{{待核:### 保留 **星号**}}";
        assertEquals(expected, TypingTextSanitizer.sanitizeForTyping(raw));
        assertEquals("", TypingTextSanitizer.sanitizeForTyping(null));

        assertEquals("标题\n正文\n标题仍去除\n####### 原样",
                TypingTextSanitizer.sanitizeForTyping("### 标题\n正文\n#### 标题仍去除\n####### 原样"));
        assertEquals("甲\n\n乙", TypingTextSanitizer.sanitizeForTyping("甲\n***\n___\n乙"));

        String marker = "前{{待核:第一行\r\n--- **保留**}}";
        assertEquals(marker, TypingTextSanitizer.sanitizeForTyping(marker),
                "closed marker content, including carriage return and Markdown characters, stays verbatim");
        assertEquals(1, YellowMarkEngine.countPending(TypingTextSanitizer.sanitizeForTyping(marker)));
        String strippedAfter = YellowMarkEngine.stripMarkersForTyping(
                TypingTextSanitizer.sanitizeForTyping("**姓名** {{待核:王建军}}"));
        String strippedBefore = YellowMarkEngine.stripMarkersForTyping("**姓名** {{待核:王建军}}");
        assertEquals(TypingTextSanitizer.sanitizeForTyping(strippedBefore), strippedAfter);
    }

    private static void testPlainTextPromptHardening() {
        String prompt = MedicalPromptBuilder.buildSystemPrompt(
                MedicalPromptBuilder.GenerationMode.ADMISSION_RECORD, false);
        assertTrue(prompt.contains("禁止使用任何 Markdown"), "plain-text prohibition");
        assertTrue(prompt.contains("#、##、###"));
        assertTrue(prompt.contains("**、__"));
        assertTrue(prompt.contains("---、***、___"));
        assertTrue(prompt.contains("入院记录"));
        assertTrue(prompt.contains("姓名：王建军"));
        assertTrue(prompt.contains("【主诉】"));
        assertTrue(prompt.contains(YellowMarkEngine.MARKER_PREFIX),
                "plain-text rule must preserve the existing yellow-mark contract");
    }

    private static void testPatientRecordDrafts() {
        PatientRecord patient = new PatientRecord();
        assertNotNull(patient.docTypeDrafts);
        assertTrue(patient.docTypeDrafts.isEmpty());
        patient.draftText = "legacy draft";

        String[] types = {"入院记录", "首次病程记录", "日常病程记录", "主任医师查房记录", "出院记录"};
        for (int i = 0; i < types.length; i++) {
            patient.setDraftForDocType(types[i], types[i] + "-draft-" + i);
        }
        for (int i = 0; i < types.length; i++) {
            assertEquals(types[i] + "-draft-" + i, patient.getDraftForDocType(types[i]));
        }
        assertEquals("legacy draft", patient.draftText, "legacy draftText remains independent");
        assertEquals("入院记录-draft-0", patient.getDraftForDocType("  入院 记录  "));
        assertEquals("", patient.getDraftForDocType(null));
        assertEquals("", patient.getDraftForDocType("   "));

        patient.setDraftForDocType(null, "ignored");
        patient.setDraftForDocType("首次病程记录", null);
        assertEquals("", patient.getDraftForDocType("首次病程记录"));
        assertEquals("入院记录-draft-0", patient.getDraftForDocType("入院记录"));
        patient.clearDraftForDocType("入院记录");
        assertEquals("", patient.getDraftForDocType("入院记录"));
        assertEquals("日常病程记录-draft-2", patient.getDraftForDocType("日常病程记录"));
        patient.docTypeDrafts = null;
        assertEquals("", patient.getDraftForDocType("出院记录"));
        patient.setDraftForDocType("出院记录", "restored");
        assertEquals("restored", patient.getDraftForDocType("出院记录"));
    }

    private static void testPatientStoreDraftBridgeContract() {
        Path source = findExisting(
                Paths.get("android-app", "src", "com", "bletyper", "app", "PatientStore.java"),
                Paths.get("src", "com", "bletyper", "app", "PatientStore.java"));
        String java;
        try {
            java = new String(Files.readAllBytes(source), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new AssertionError("Cannot read PatientStore.java", e);
        }
        assertTrue(java.contains("public Map<String, String> docTypeDrafts"),
                "legacy Patient exposes per-type draft map");
        assertTrue(java.contains("public String getDraftForDocType(String docType)"));
        assertTrue(java.contains("public void setDraftForDocType(String docType, String draft)"));
        assertTrue(java.contains("public void clearDraftForDocType(String docType)"));
        assertTrue(java.contains("o.optJSONObject(\"docTypeDrafts\")"), "local JSON loads the map");
        assertTrue(java.contains("object.put(\"docTypeDrafts\", docTypeDrafts)"), "local JSON writes the map");
        assertTrue(java.contains("record.docTypeDrafts = copyDocTypeDrafts(patient.docTypeDrafts)"),
                "legacy-to-modern bridge copies drafts");
        assertTrue(java.contains("patient.docTypeDrafts = copyDocTypeDrafts(record.docTypeDrafts)"),
                "modern-to-legacy bridge copies drafts");
        assertTrue(java.contains("PatientRecord.normalizeDocType(docType)"),
                "legacy Patient uses the same pure-Java key normalization");
    }

    private static void testBackupDraftRoundTrip() {
        PatientRecord patient = new PatientRecord();
        patient.id = "p-wave4";
        patient.name = "王建军";
        patient.age = "54岁";
        patient.draftText = "legacy single draft";
        patient.setDraftForDocType("入院记录", "【主诉】右上腹痛 {{待核:性质}}");
        patient.setDraftForDocType("首次病程记录", "首次病程正文");
        patient.setDraftForDocType("日常病程记录", "第一日病程\n第二行");
        patient.setDraftForDocType("主任医师查房记录", "主任查房：稳定");
        patient.setDraftForDocType("出院记录", "出院医嘱：随访");

        BackupPayload payload = new BackupPayload();
        payload.exportedAtMs = 1000L;
        payload.patients.add(patient);
        String json = LocalBackupCodec.encode(payload);
        assertTrue(json.contains("\"docTypeDrafts\""), "new backups include the optional map");
        BackupPayload decoded = LocalBackupCodec.decode(json);
        PatientRecord restored = decoded.patients.get(0);
        assertEquals(patient.draftText, restored.draftText);
        assertEquals(patient.docTypeDrafts, restored.docTypeDrafts, "all per-document drafts round-trip exactly");
        assertEquals("【主诉】右上腹痛 {{待核:性质}}", restored.getDraftForDocType("入院记录"));

        BackupPayload emptyDraftPayload = new BackupPayload();
        emptyDraftPayload.exportedAtMs = 2000L;
        PatientRecord oldPatient = new PatientRecord();
        oldPatient.id = "old-payload";
        oldPatient.draftText = "旧版单草稿";
        emptyDraftPayload.patients.add(oldPatient);
        String newEmptyJson = LocalBackupCodec.encode(emptyDraftPayload);
        String oldJson = newEmptyJson.replace(",\"docTypeDrafts\":{}", "");
        assertFalse(oldJson.contains("docTypeDrafts"), "fixture must model a pre-Wave4 backup");
        PatientRecord oldRestored = LocalBackupCodec.decode(oldJson).patients.get(0);
        assertNotNull(oldRestored.docTypeDrafts);
        assertTrue(oldRestored.docTypeDrafts.isEmpty(), "missing field defaults to empty map");
        assertEquals("旧版单草稿", oldRestored.draftText);
    }

    private static void testBackupDraftIsolation() {
        PatientRecord incoming = new PatientRecord();
        incoming.id = "merge-p";
        incoming.name = "导入";
        incoming.createdAtMs = 200L;
        incoming.setDraftForDocType("入院记录", "导入入院");
        BackupPayload payload = new BackupPayload();
        payload.exportedAtMs = 300L;
        payload.patients.add(incoming);

        List<PatientRecord> target = new ArrayList<>();
        LocalBackupCodec.importPayload(target, payload, LocalBackupCodec.ImportMode.REPLACE, 400L);
        incoming.setDraftForDocType("入院记录", "源对象后续修改");
        assertEquals("导入入院", target.get(0).getDraftForDocType("入院记录"),
                "import must deep-copy draft maps");

        PatientRecord newerLocal = new PatientRecord();
        newerLocal.id = "merge-p";
        newerLocal.name = "本地新版";
        newerLocal.createdAtMs = 500L;
        newerLocal.setDraftForDocType("日常病程记录", "本地日常");
        List<PatientRecord> mergeTarget = new ArrayList<>();
        mergeTarget.add(newerLocal);
        BackupPayload stale = new BackupPayload();
        stale.exportedAtMs = 600L;
        PatientRecord stalePatient = new PatientRecord();
        stalePatient.id = "merge-p";
        stalePatient.name = "导入旧版";
        stalePatient.createdAtMs = 100L;
        stalePatient.setDraftForDocType("日常病程记录", "旧版覆盖值");
        stale.patients.add(stalePatient);
        LocalBackupCodec.importPayload(mergeTarget, stale, LocalBackupCodec.ImportMode.MERGE, 700L);
        assertEquals("本地新版", mergeTarget.get(0).name);
        assertEquals("本地日常", mergeTarget.get(0).getDraftForDocType("日常病程记录"));
    }

    private static void testAiExtractionRedactionAndFallback() throws Exception {
        String llmJson = "{\"bedNo\":\"16床\",\"name\":\"王建军\",\"gender\":\"男\","
                + "\"age\":\"54岁\",\"admNo\":\"2026122806\",\"phone\":\"138****5678\","
                + "\"diagnosis\":\"\",\"suggestedTemplateKeyword\":\"\"}";
        AtomicReference<String> requestBody = new AtomicReference<>();
        HttpServer server = startChatServer(llmJson, requestBody);
        boolean previousMask = AiMedicalClient.isMaskPhoneAndIdEnabled();
        try {
            AiMedicalClient.setMaskPhoneAndIdEnabled(true);
            ExtractedPatientInfo result = AiMedicalClient.extractPatientInfoSync(
                    ApiProviderPreset.findById(ApiProviderPreset.ID_CUSTOM),
                    baseUrl(server), "wave4-model", "test-key", TRANSCRIPT);
            String sent = requestBody.get();
            assertNotNull(sent);
            assertTrue(sent.contains("138****5678"), "masked phone must be present in the outbound request");
            assertFalse(sent.contains("13812345678"), "raw mobile must never leave the device while masking is on");
            assertTrue(sent.contains("王建军"), "TextRedactor preserves patient name");
            assertTrue(sent.contains("2026122806"), "TextRedactor preserves admission number");
            assertEquals("13812345678", result.phone,
                    "masked model phone is rejected and replaced from the local raw transcript");
            assertEquals("右上腹痛胆囊结石", result.diagnosis, "empty LLM diagnosis fills from fallback");
            assertEquals("王建军", result.name, "valid LLM value remains authoritative");
            assertTrue(result.usedFallbackRegex);
        } finally {
            AiMedicalClient.setMaskPhoneAndIdEnabled(previousMask);
            server.stop(0);
        }

        AtomicReference<String> malformedRequest = new AtomicReference<>();
        HttpServer malformedServer = startChatServer("这不是 JSON", malformedRequest);
        try {
            ExtractedPatientInfo syncFallback = AiMedicalClient.extractPatientInfoSync(
                    ApiProviderPreset.findById(ApiProviderPreset.ID_CUSTOM),
                    baseUrl(malformedServer), "wave4-model", "test-key", TRANSCRIPT);
            assertEquals("王建军", syncFallback.name);
            assertEquals("13812345678", syncFallback.phone);
            assertEquals("右上腹痛胆囊结石", syncFallback.diagnosis);
            assertTrue(syncFallback.usedFallbackRegex);
            assertEquals("这不是 JSON", syncFallback.rawResponse, "malformed model output is kept for diagnostics");

            CountDownLatch latch = new CountDownLatch(1);
            AtomicReference<ExtractedPatientInfo> asyncResult = new AtomicReference<>();
            AtomicReference<String> asyncError = new AtomicReference<>();
            AiMedicalClient.extractPatientInfo(
                    ApiProviderPreset.findById(ApiProviderPreset.ID_CUSTOM),
                    baseUrl(malformedServer), "wave4-model", "test-key", TRANSCRIPT,
                    new AiMedicalClient.PatientInfoCallback() {
                        @Override
                        public void onSuccess(ExtractedPatientInfo result) {
                            asyncResult.set(result);
                            latch.countDown();
                        }

                        @Override
                        public void onError(String message) {
                            asyncError.set(message);
                            latch.countDown();
                        }
                    });
            assertTrue(latch.await(5, TimeUnit.SECONDS), "async extraction callback should complete");
            assertNotNull(asyncResult.get(), "usable malformed-response fallback is delivered via onSuccess");
            assertNull(asyncError.get());
            assertEquals("13812345678", asyncResult.get().phone);
            assertTrue(asyncResult.get().usedFallbackRegex);
        } finally {
            malformedServer.stop(0);
        }
    }

    private static void testAiExtractionAsyncError() throws Exception {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<ExtractedPatientInfo> result = new AtomicReference<>();
        AtomicReference<String> error = new AtomicReference<>();
        AiMedicalClient.extractPatientInfo(
                ApiProviderPreset.findById(ApiProviderPreset.ID_CUSTOM),
                "http://127.0.0.1:" + closedPort, "wave4-model", "test-key",
                "请稍等一下，谢谢",
                new AiMedicalClient.PatientInfoCallback() {
                    @Override
                    public void onSuccess(ExtractedPatientInfo extracted) {
                        result.set(extracted);
                        latch.countDown();
                    }

                    @Override
                    public void onError(String message) {
                        error.set(message);
                        latch.countDown();
                    }
                });
        assertTrue(latch.await(5, TimeUnit.SECONDS), "offline error callback should complete promptly");
        assertNull(result.get(), "no fabricated result is sent when offline and regex found nothing");
        assertNotNull(error.get(), "user-facing error path is used when no usable fallback exists");
        assertFalse(error.get().trim().isEmpty());
    }

    private static void testLetterPrefixedBedExtraction() {
        ExtractedPatientInfo lettered = PatientInfoExtractor.extractByRegexFallback(
                "A12床，王建军，男，54岁");
        assertEquals("A12床", lettered.bedNo, "unlabeled bed must retain its single-letter prefix");
        assertEquals("王建军", lettered.name);

        assertEquals("16床", PatientInfoExtractor.extractByRegexFallback("16床，王建军，男，54岁").bedNo);
        assertEquals("16床", PatientInfoExtractor.extractByRegexFallback("16 床，王建军，男，54岁").bedNo);
        assertEquals("B8床", PatientInfoExtractor.extractByRegexFallback(
                "床号：B8 床，患者姓名：李娜，性别女").bedNo);
    }

    private static void testTypingSanitizerBlocksAndInlineCode() {
        String inline = "`WBC 12.5×10^9/L`，`HBsAg_pos`，3*4cm，3×4cm，10^9/L，【主诉】，"
                + "{{待核:复查 **保留**}}";
        assertEquals("WBC 12.5×10^9/L，HBsAg_pos，3*4cm，3×4cm，10^9/L，【主诉】，"
                        + "{{待核:复查 **保留**}}",
                TypingTextSanitizer.sanitizeForTyping(inline),
                "inline-code wrappers are removed while clinical symbols and protected markers survive");

        assertEquals("未闭合 `WBC 12.5", TypingTextSanitizer.sanitizeForTyping("未闭合 `WBC 12.5"),
                "an unmatched inline-code backtick is preserved");
        assertEquals("相邻 `` 反引号", TypingTextSanitizer.sanitizeForTyping("相邻 `` 反引号"),
                "empty backtick pairs are not treated as inline code");

        String fenced = "检查结果：\n  ```text\n**WBC 12.5×10^9/L**\n`HBsAg_pos`\n  ```\n"
                + "~~~text\n【主诉】\n~~~\n结论";
        assertEquals("检查结果：\nWBC 12.5×10^9/L\nHBsAg_pos\n【主诉】\n结论",
                TypingTextSanitizer.sanitizeForTyping(fenced),
                "backtick and tilde fence delimiters disappear while fenced clinical text stays sanitized");

        String indentedFence = "    ```text\n  正文\n    ```";
        assertEquals(indentedFence, TypingTextSanitizer.sanitizeForTyping(indentedFence),
                "four-space-indented backticks are outside the delimiter prefix contract");

        String quoted = "> 注意：患者青霉素过敏\n  >\t第二行\n    > 保留";
        assertEquals("注意：患者青霉素过敏\n第二行\n    > 保留",
                TypingTextSanitizer.sanitizeForTyping(quoted),
                "up to three leading spaces or tabs and a quote marker followed by whitespace are removed only at line start");
    }

    private static void testTypingSanitizerPreservesClinicalInequalities() throws IOException {
        assertEquals(">50ml", TypingTextSanitizer.sanitizeForTyping(">50ml"),
                "line-start >50ml is a clinical inequality and keeps its leading >");
        assertEquals(">38.5℃", TypingTextSanitizer.sanitizeForTyping(">38.5℃"),
                "line-start >38.5℃ is a clinical inequality and keeps its leading >");
        assertEquals(">38.5C", TypingTextSanitizer.sanitizeForTyping(">38.5C"),
                "line-start >38.5C is a clinical inequality and keeps its leading >");
        assertEquals(">140/90mmHg", TypingTextSanitizer.sanitizeForTyping(">140/90mmHg"),
                "line-start >140/90mmHg is a clinical inequality and keeps its leading >");

        String mixed = "> 注意：患者青霉素过敏\n> > 二级引用\n>50ml\n>38.5℃\n>38.5C\n>140/90mmHg";
        assertEquals("注意：患者青霉素过敏\n二级引用\n>50ml\n>38.5℃\n>38.5C\n>140/90mmHg",
                TypingTextSanitizer.sanitizeForTyping(mixed),
                "real quotes strip, including nested markers, while clinical inequalities stay intact");
        assertEquals("", TypingTextSanitizer.sanitizeForTyping(">"),
                "a quote marker followed by end of line still strips");

        String tightenedQuote = "^[ \\t]{0,3}>(?:[ \\t]+|$)";
        Path preview = findExisting(
                Paths.get("android-app", "preview.html"),
                Paths.get("preview.html"));
        String html = new String(Files.readAllBytes(preview), StandardCharsets.UTF_8);
        assertTrue(html.contains("while (/" + tightenedQuote + "/.test(line))"),
                "preview sanitizeForTyping loops with the tightened blockquote expression");
        assertTrue(html.contains("line = line.replace(/" + tightenedQuote + "/, '');"),
                "preview strips only quote markers followed by horizontal whitespace or end of line");
        assertFalse(html.contains("^[ \\t]{0,3}>[ \\t]?"),
                "preview no longer uses the loose optional-space blockquote expression");

        Path javaSource = findExisting(
                Paths.get("android-app", "src", "com", "bletyper", "app", "model", "TypingTextSanitizer.java"),
                Paths.get("src", "com", "bletyper", "app", "model", "TypingTextSanitizer.java"));
        String java = new String(Files.readAllBytes(javaSource), StandardCharsets.UTF_8);
        String javaQuoteLiteral = "^[ \\\\t]{0,3}>(?:[ \\\\t]+|$)";
        assertTrue(java.contains("Pattern.compile(\"" + javaQuoteLiteral + "\")"),
                "Java sanitizer declares the same tightened blockquote expression as preview");
        assertFalse(java.contains("[ \\\\t]?"),
                "Java sanitizer no longer uses the loose optional-space blockquote expression");
    }

    private static void testPatientRecordPendingCountsIncludeDocTypeDrafts() {
        PatientRecord patient = new PatientRecord();
        ClinicalDoc archived = new ClinicalDoc(
                "record-1", "入院记录", "入院记录",
                "{{待核:A}} {{待核:B}}", 1L, 1L, 0);
        patient.records.add(archived);
        patient.records.add(null);
        patient.draftText = "{{待核:C}}";
        patient.setDraftForDocType("入院记录", "{{待核:D}} {{待核:E}}");
        patient.setDraftForDocType("日常病程记录", "无待核内容");
        patient.setDraftForDocType("出院记录", "{{待核:F}}");
        patient.docTypeDrafts.put("空草稿", "");
        patient.docTypeDrafts.put("空值草稿", null);

        assertEquals(2, patient.countRecordPendingYellow(),
                "archived pending marks are recomputed from content instead of a stale cache");
        assertEquals(4, patient.countDraftPendingYellow(),
                "legacy draft plus both pending per-document drafts are counted once");
        assertEquals(6, patient.totalPendingYellowCount());
        assertTrue(patient.hasPendingYellow());

        YellowMarkEngine.Statistics stats = YellowMarkEngine.aggregateStatistics(patient);
        assertEquals(1, stats.admittedTotal);
        assertEquals(4, stats.docsWithPendingMarks,
                "one archived document, legacy draftText, and two pending docTypeDrafts entries");
        assertEquals(patient.totalPendingYellowCount(), stats.totalPendingYellowMarks,
                "PatientRecord total and aggregate total use the same pending-mark semantics");
        assertEquals(patient.countRecordPendingYellow() + patient.countDraftPendingYellow(),
                stats.totalPendingYellowMarks);

        archived.content = YellowMarkEngine.confirmAll(archived.content);
        archived.pendingYellowCount = 7;
        patient.draftText = YellowMarkEngine.confirmAll(patient.draftText);
        patient.setDraftForDocType("入院记录",
                YellowMarkEngine.confirmAll(patient.getDraftForDocType("入院记录")));
        patient.setDraftForDocType("出院记录",
                YellowMarkEngine.confirmAll(patient.getDraftForDocType("出院记录")));

        assertEquals(0, patient.countRecordPendingYellow(), "a stale cached field cannot revive confirmed marks");
        assertEquals(0, patient.countDraftPendingYellow());
        assertEquals(0, patient.totalPendingYellowCount());
        assertFalse(patient.hasPendingYellow());
        YellowMarkEngine.Statistics reconciled = YellowMarkEngine.aggregateStatistics(patient);
        assertEquals(0, reconciled.docsWithPendingMarks);
        assertEquals(0, reconciled.totalPendingYellowMarks);

        PatientRecord nullDraftMap = new PatientRecord();
        nullDraftMap.docTypeDrafts = null;
        nullDraftMap.draftText = "{{待核:遗留}}";
        assertEquals(1, nullDraftMap.countDraftPendingYellow(), "a null docTypeDrafts map is safe");
        assertEquals(1, nullDraftMap.totalPendingYellowCount());
    }

    private static void testAggregateStatisticsWithDraftTypesAndReconciliation() {
        PatientRecord admitted = new PatientRecord();
        admitted.id = "stats-admitted";
        ClinicalDoc archived = new ClinicalDoc(
                "stats-doc", "入院记录", "入院记录",
                "体温 {{待核:38.2℃}}，心率 {{待核:90次/分}}", 1L, 1L, 0);
        ClinicalDoc clean = new ClinicalDoc(
                "stats-clean", "日常病程记录", "日常病程记录",
                "病情平稳", 1L, 1L, 99);
        admitted.records.add(archived);
        admitted.records.add(null);
        admitted.records.add(clean);
        admitted.draftText = "主诉 {{待核:腹痛}}";
        admitted.setDraftForDocType("入院记录", "{{待核:年龄}} {{待核:性别}}");
        admitted.setDraftForDocType("日常病程记录", "病情平稳");
        admitted.setDraftForDocType("出院记录", "{{待核:随访}}");
        admitted.docTypeDrafts.put("空草稿", "");
        admitted.docTypeDrafts.put("空值草稿", null);

        PatientRecord secondAdmitted = new PatientRecord();
        secondAdmitted.id = "stats-admitted-2";
        secondAdmitted.records = null;
        secondAdmitted.setDraftForDocType("病程记录", "{{待核:咳嗽}} {{待核:体温}}");

        PatientRecord discharged = new PatientRecord();
        discharged.id = "stats-discharged";
        discharged.status = PatientRecord.STATUS_DISCHARGED;
        discharged.dischargedAtMs = 2000L;
        ClinicalDoc dischargedDoc = new ClinicalDoc(
                "stats-discharged-doc", "出院记录", "出院记录",
                "{{待核:转归}} {{待核:复诊}}", 1L, 1L, 0);
        discharged.records.add(dischargedDoc);
        discharged.draftText = "{{待核:旧草稿}}";
        discharged.setDraftForDocType("出院记录", "{{待核:新草稿}}");

        List<PatientRecord> patients = Arrays.asList(admitted, null, secondAdmitted, discharged);
        YellowMarkEngine.Statistics stats = YellowMarkEngine.aggregateStatistics(patients);
        assertEquals(2, stats.admittedTotal);
        assertEquals(5, stats.docsWithPendingMarks,
                "admitted archived docs, legacy drafts, and docTypeDrafts each count once");
        assertEquals(11, stats.totalPendingYellowMarks,
                "all admitted marks plus the discharged patient's legacy archived and draftText marks");
        assertEquals(stats.admittedTotal, YellowMarkEngine.statistics(patients).admittedTotal);
        assertEquals(stats.docsWithPendingMarks, YellowMarkEngine.statistics(patients).docsWithPendingMarks);
        assertEquals(stats.totalPendingYellowMarks, YellowMarkEngine.statistics(patients).totalPendingYellowMarks);

        archived.content = YellowMarkEngine.confirmAll(archived.content);
        archived.refreshPendingYellowCount();
        admitted.draftText = YellowMarkEngine.confirmAll(admitted.draftText);
        admitted.setDraftForDocType("入院记录",
                YellowMarkEngine.confirmAll(admitted.getDraftForDocType("入院记录")));
        admitted.setDraftForDocType("出院记录",
                YellowMarkEngine.confirmAll(admitted.getDraftForDocType("出院记录")));
        assertEquals(0, admitted.totalPendingYellowCount());

        YellowMarkEngine.Statistics partial = YellowMarkEngine.aggregateStatistics(patients);
        assertEquals(2, partial.admittedTotal);
        assertEquals(1, partial.docsWithPendingMarks, "the second admitted patient's draft still counts");
        assertEquals(5, partial.totalPendingYellowMarks,
                "two admitted map marks remain plus three legacy discharged-patient marks");

        secondAdmitted.setDraftForDocType("病程记录",
                YellowMarkEngine.confirmAll(secondAdmitted.getDraftForDocType("病程记录")));
        YellowMarkEngine.Statistics admittedReconciled = YellowMarkEngine.aggregateStatistics(patients);
        assertEquals(0, admittedReconciled.docsWithPendingMarks,
                "confirmed admitted documents and drafts no longer count as pending documents");
        assertEquals(3, admittedReconciled.totalPendingYellowMarks,
                "discharged archived records and legacy draftText retain backward-compatible total coverage");
        assertEquals(0, admittedReconciled.docsWithPendingMarks,
                "discharged legacy marks do not inflate the admitted-only document count");

        dischargedDoc.content = YellowMarkEngine.confirmAll(dischargedDoc.content);
        dischargedDoc.refreshPendingYellowCount();
        discharged.draftText = YellowMarkEngine.confirmAll(discharged.draftText);
        discharged.setDraftForDocType("出院记录",
                YellowMarkEngine.confirmAll(discharged.getDraftForDocType("出院记录")));
        YellowMarkEngine.Statistics reconciled = YellowMarkEngine.aggregateStatistics(patients);
        assertEquals(0, reconciled.docsWithPendingMarks);
        assertEquals(0, reconciled.totalPendingYellowMarks);
        assertEquals(0, discharged.totalPendingYellowCount());
    }

    private static HttpServer startChatServer(String assistantContent,
                                              AtomicReference<String> capturedRequest) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            capturedRequest.set(readBody(exchange));
            Map<String, Object> message = new LinkedHashMap<>();
            message.put("role", "assistant");
            message.put("content", assistantContent);
            Map<String, Object> choice = new LinkedHashMap<>();
            choice.put("message", message);
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("choices", Arrays.asList(choice));
            byte[] bytes = SimpleJson.toJson(response).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        return server;
    }

    private static String readBody(HttpExchange exchange) throws IOException {
        byte[] bytes = exchange.getRequestBody().readAllBytes();
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static String baseUrl(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static Path findExisting(Path... candidates) {
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        throw new AssertionError("Required repository file not found: " + Arrays.toString(candidates));
    }

    private interface ThrowingTest {
        void run() throws Exception;
    }

    private static Runnable checked(ThrowingTest test) {
        return () -> {
            try {
                test.run();
            } catch (AssertionError e) {
                throw e;
            } catch (Throwable t) {
                throw new AssertionError(t.getClass().getSimpleName() + ": " + t.getMessage(), t);
            }
        };
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static <T extends Throwable> T assertThrows(Class<T> expected, ThrowingRunnable action) {
        try {
            action.run();
        } catch (Throwable actual) {
            if (expected.isInstance(actual)) {
                return expected.cast(actual);
            }
            throw new AssertionError("Expected " + expected.getSimpleName() + " but got "
                    + actual.getClass().getSimpleName(), actual);
        }
        throw new AssertionError("Expected " + expected.getSimpleName() + " to be thrown");
    }
}

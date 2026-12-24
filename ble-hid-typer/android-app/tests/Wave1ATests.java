package com.bletyper.app.tests;

import com.bletyper.app.ai.AiProtocol;
import com.bletyper.app.ai.AsrResult;
import com.bletyper.app.ai.ConnectionTestResult;
import com.bletyper.app.ai.DiarizedSegment;
import com.bletyper.app.ai.MedicalPromptBuilder;
import com.bletyper.app.ai.OcrResult;
import com.bletyper.app.ai.SimpleJson;
import com.bletyper.app.ble.WorkSessionState;
import com.bletyper.app.media.WavSplitter;
import com.bletyper.app.model.ApiProviderPreset;
import com.bletyper.app.model.TextRedactor;
import com.bletyper.app.model.YellowMarkEngine;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static com.bletyper.app.tests.TestAssert.assertEquals;
import static com.bletyper.app.tests.TestAssert.assertFalse;
import static com.bletyper.app.tests.TestAssert.assertNotNull;
import static com.bletyper.app.tests.TestAssert.assertTrue;
import static com.bletyper.app.tests.TestAssert.fail;

/**
 * Wave 1A pure-Java unit tests covering WavSplitter, AiProtocol (ASR/OCR/Diarization/Prompts/Errors),
 * TextRedactor integration, and WorkSessionState. Zero Android SDK dependencies.
 */
public final class Wave1ATests {

    @FunctionalInterface
    public interface TestRegistrar {
        void register(String name, Runnable test);
    }

    private Wave1ATests() {
    }

    public static void registerAll(TestRegistrar registrar) {
        registrar.register("Wave1A WavSplitter short audio stays unsplit", Wave1ATests::testWavSplitterShortAudio);
        registrar.register("Wave1A WavSplitter >110s auto-split, headers, and byte-exact PCM rebuild", Wave1ATests::testWavSplitterLongAudioAndReassembly);
        registrar.register("Wave1A WavSplitter splitFile on disk and extra RIFF chunks", Wave1ATests::testWavSplitterFileAndExtraChunks);
        registrar.register("Wave1A WavSplitter invalid/truncated headers throw clear exceptions", Wave1ATests::testWavSplitterInvalidInputs);
        registrar.register("Wave1A AiProtocol DeepSeek ASR & OCR request/response", Wave1ATests::testDeepSeekAsrAndOcr);
        registrar.register("Wave1A AiProtocol SiliconFlow/Zhipu OpenAI ASR & Vision OCR", Wave1ATests::testOpenAiCompatAsrAndVisionOcr);
        registrar.register("Wave1A AiProtocol diarization JSON parsing and fallback", Wave1ATests::testDiarizationParsingAndFallback);
        registrar.register("Wave1A MedicalPromptBuilder yellow-mark contract and generation modes", Wave1ATests::testYellowMarkPromptContract);
        registrar.register("Wave1A AiProtocol connectivity probe and Chinese error mapping", Wave1ATests::testProbeAndErrorMapping);
        registrar.register("Wave1A TextRedactor preserves name/admNo/bedNo and toggles phone/ID", Wave1ATests::testRedactorIntegration);
        registrar.register("Wave1A WorkSessionState draft and material lifecycle", Wave1ATests::testWorkSessionStateLifecycle);
    }

    private static void testWavSplitterShortAudio() {
        int seconds = 15;
        byte[] pcm = buildDeterministicPcm(seconds * WavSplitter.BYTES_PER_SECOND);
        byte[] wav = WavSplitter.wrapPcmAsWav(pcm);

        assertEquals(WavSplitter.WAV_HEADER_SIZE + pcm.length, wav.length, "WAV total length");
        assertEquals(seconds * 1000L, WavSplitter.getDurationMs(wav), "Duration should be 15000ms");

        List<byte[]> chunks = WavSplitter.splitBytes(wav);
        assertEquals(1, chunks.size(), "Short audio (<110s) must not be split");
        byte[] only = chunks.get(0);
        assertEquals(wav.length, only.length, "Single chunk length matches original");
        assertTrue(Arrays.equals(wav, only), "Single chunk bytes must match original");
        assertValidWavHeader(only, pcm.length);
    }

    private static void testWavSplitterLongAudioAndReassembly() {
        // 225 seconds = 110s + 110s + 5s (3 chunks)
        int totalSeconds = 225;
        int totalPcmBytes = totalSeconds * WavSplitter.BYTES_PER_SECOND;
        byte[] originalPcm = buildDeterministicPcm(totalPcmBytes);
        byte[] wav = WavSplitter.wrapPcmAsWav(originalPcm);

        assertEquals(totalSeconds * 1000L, WavSplitter.getDurationMs(wav));

        List<byte[]> chunks = WavSplitter.splitBytes(wav);
        assertEquals(3, chunks.size(), "225s audio should split into 3 chunks (110s + 110s + 5s)");

        ByteArrayOutputStream reassembled = new ByteArrayOutputStream(totalPcmBytes);
        int[] expectedPcmLens = new int[] {
                110 * WavSplitter.BYTES_PER_SECOND,
                110 * WavSplitter.BYTES_PER_SECOND,
                5 * WavSplitter.BYTES_PER_SECOND
        };
        for (int i = 0; i < chunks.size(); i++) {
            byte[] chunk = chunks.get(i);
            int expectedPcm = expectedPcmLens[i];
            assertEquals(WavSplitter.WAV_HEADER_SIZE + expectedPcm, chunk.length, "Chunk " + i + " byte length");
            assertTrue(chunk.length <= WavSplitter.MAX_CHUNK_FILE_BYTES, "Chunk must be <= 7.5 MiB");
            assertTrue(WavSplitter.getDurationMs(chunk) <= WavSplitter.MAX_CHUNK_DURATION_SECONDS * 1000L,
                    "Chunk duration must be <= 110s");
            assertValidWavHeader(chunk, expectedPcm);

            WavSplitter.PcmRange range = WavSplitter.validateAndFindPcmRange(chunk);
            assertEquals(WavSplitter.WAV_HEADER_SIZE, range.dataOffset);
            assertEquals(expectedPcm, range.dataLength);
            reassembled.write(chunk, (int) range.dataOffset, (int) range.dataLength);
        }

        byte[] rebuiltPcm = reassembled.toByteArray();
        assertEquals(originalPcm.length, rebuiltPcm.length, "Reassembled PCM byte length must match");
        assertTrue(Arrays.equals(originalPcm, rebuiltPcm), "Reassembled PCM must match original byte-for-byte");

        String joined = WavSplitter.joinTranscripts(Arrays.asList("患者咳嗽三天。", "伴发热38.5℃", " ", "CT示右下肺斑片影"));
        assertEquals("患者咳嗽三天。伴发热38.5℃CT示右下肺斑片影", joined);
        assertEquals("BP 120/80mmHg HR 76bpm", WavSplitter.joinTranscripts(Arrays.asList("BP 120/80mmHg", "HR 76bpm")));
    }

    private static void testWavSplitterFileAndExtraChunks() {
        File tempDir = null;
        try {
            tempDir = Files.createTempDirectory("wave1a_wav_test_").toFile();
            // Build a WAV containing an extra JUNK sub-chunk before data
            byte[] pcm = buildDeterministicPcm(6 * WavSplitter.BYTES_PER_SECOND); // 6 seconds
            byte[] wavWithJunk = buildWavWithJunkChunk(pcm, "BLETYPER");

            WavSplitter.PcmRange range = WavSplitter.validateAndFindPcmRange(wavWithJunk);
            assertEquals(pcm.length, range.dataLength, "Should locate data chunk after JUNK");

            File srcFile = new File(tempDir, "ward_round.wav");
            try (FileOutputStream fos = new FileOutputStream(srcFile)) {
                fos.write(wavWithJunk);
            }
            assertEquals(6000L, WavSplitter.getDurationMs(srcFile));

            // Split with custom 2.5s cap (80,000 bytes) -> 3 files: 80000 + 80000 + 32000
            File outDir = new File(tempDir, "parts");
            List<File> parts = WavSplitter.splitFile(srcFile, outDir, 80000);
            assertEquals(3, parts.size(), "6s split by 2.5s should yield 3 part files");

            ByteArrayOutputStream rebuilt = new ByteArrayOutputStream(pcm.length);
            for (File part : parts) {
                byte[] bytes = Files.readAllBytes(part.toPath());
                WavSplitter.PcmRange partRange = WavSplitter.validateAndFindPcmRange(bytes);
                assertEquals(WavSplitter.WAV_HEADER_SIZE, partRange.dataOffset);
                assertValidWavHeader(bytes, (int) partRange.dataLength);
                rebuilt.write(bytes, (int) partRange.dataOffset, (int) partRange.dataLength);
            }
            assertTrue(Arrays.equals(pcm, rebuilt.toByteArray()), "Disk split parts must reassemble byte-exact");
        } catch (IOException e) {
            fail("Unexpected IO error: " + e.getMessage());
        } finally {
            deleteRecursively(tempDir);
        }
    }

    private static void testWavSplitterInvalidInputs() {
        assertThrowsIllegalArg(() -> WavSplitter.splitBytes(null), "null buffer");
        assertThrowsIllegalArg(() -> WavSplitter.splitBytes(new byte[20]), "short buffer <44B");

        byte[] badMagic = WavSplitter.createWavHeader(64);
        badMagic[0] = 'X';
        assertThrowsIllegalArg(() -> WavSplitter.validateAndFindPcmRange(badMagic), "bad RIFF signature");

        byte[] truncated = WavSplitter.wrapPcmAsWav(new byte[100]);
        byte[] cut = Arrays.copyOf(truncated, truncated.length - 10);
        assertThrowsIllegalArg(() -> WavSplitter.validateAndFindPcmRange(cut), "truncated PCM payload");

        // Wrong sample rate (44100 instead of 16000)
        byte[] wrongRate = WavSplitter.wrapPcmAsWav(new byte[64]);
        writeIntLE(wrongRate, 24, 44100);
        writeIntLE(wrongRate, 28, 88200);
        assertThrowsIllegalArg(() -> WavSplitter.validateAndFindPcmRange(wrongRate), "44100Hz must be rejected");

        // Stereo (2 channels instead of 1)
        byte[] stereo = WavSplitter.wrapPcmAsWav(new byte[64]);
        stereo[22] = 2;
        assertThrowsIllegalArg(() -> WavSplitter.validateAndFindPcmRange(stereo), "stereo must be rejected");

        // Odd PCM length not aligned to 2-byte frames
        assertThrowsIllegalArg(() -> WavSplitter.createWavHeader(13), "unaligned odd PCM length");
    }

    private static void testDeepSeekAsrAndOcr() {
        ApiProviderPreset deepseek = ApiProviderPreset.defaultPreset();
        assertEquals(ApiProviderPreset.ID_DEEPSEEK, deepseek.id);

        // DeepSeek ASR request
        byte[] fakeWav = WavSplitter.wrapPcmAsWav(new byte[3200]);
        AiProtocol.HttpRequestSpec asrReq = AiProtocol.buildAsrRequest(
                deepseek, "https://api.deepseek.com", null, fakeWav, "round.wav", "BOUNDARY_DS_ASR");
        assertEquals("POST", asrReq.method);
        assertEquals("https://api.deepseek.com/v1/tools/asr", asrReq.url);
        assertEquals("multipart/form-data; boundary=BOUNDARY_DS_ASR", asrReq.contentType);
        String asrBody = asrReq.bodyAsUtf8();
        assertTrue(asrBody.contains("name=\"file\"; filename=\"round.wav\""), "ASR multipart must carry file field");
        assertTrue(asrBody.contains("Content-Type: audio/wav"), "ASR multipart must set audio/wav MIME");
        assertFalse(asrBody.contains("name=\"model\""), "DeepSeek tools ASR should not require model form field");

        // Deduplicated legacy /v1 base URL check
        assertEquals("https://api.deepseek.com/v1/tools/asr",
                AiProtocol.resolveAsrUrl(deepseek, "https://api.deepseek.com/v1"));
        assertEquals("https://api.deepseek.com/v1/tools/ocr",
                AiProtocol.resolveOcrUrl(deepseek, "https://api.deepseek.com/v1"));

        // DeepSeek ASR response parsing (integer, float, missing duration_ms, error)
        AsrResult r1 = AiProtocol.parseAsrResponse("{\"text\":\"患者昨夜发热38.6度\",\"duration_ms\":12450}");
        assertEquals("患者昨夜发热38.6度", r1.text);
        assertEquals(12450L, r1.durationMs);

        AsrResult r2 = AiProtocol.parseAsrResponse("{\"text\":\"查体双肺清\",\"duration_ms\":4321.6}");
        assertEquals("查体双肺清", r2.text);
        assertEquals(4322L, r2.durationMs);

        AsrResult r3 = AiProtocol.parseAsrResponse("{\"text\":\"无明显胸痛\"}");
        assertEquals("无明显胸痛", r3.text);
        assertEquals(-1L, r3.durationMs);

        boolean threwAsrErr = false;
        try {
            AiProtocol.parseAsrResponse("{\"error\":{\"message\":\"audio file invalid\"}}");
        } catch (IllegalStateException e) {
            threwAsrErr = e.getMessage().contains("audio file invalid");
        }
        assertTrue(threwAsrErr, "Error JSON should surface error.message");

        // DeepSeek OCR request
        byte[] fakeJpeg = new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x01, 0x02 };
        AiProtocol.HttpRequestSpec ocrReq = AiProtocol.buildOcrRequest(
                deepseek, null, "deepseek-chat", "数值检验单", fakeJpeg, "lab.jpg", "BOUNDARY_DS_OCR");
        assertEquals("POST", ocrReq.method);
        assertEquals("https://api.deepseek.com/v1/tools/ocr", ocrReq.url);
        String ocrBody = ocrReq.bodyAsUtf8();
        assertTrue(ocrBody.contains("name=\"purpose\""), "DeepSeek OCR must include purpose field");
        assertTrue(ocrBody.contains("rich_layout_recognition"), "DeepSeek OCR purpose must be rich_layout_recognition");
        assertTrue(ocrBody.contains("name=\"file\"; filename=\"lab.jpg\""), "DeepSeek OCR must carry file field");
        assertTrue(ocrBody.contains("Content-Type: image/jpeg"), "DeepSeek OCR must set image/jpeg MIME");

        // DeepSeek OCR response variants
        OcrResult oDirect = AiProtocol.parseOcrResponse(
                ApiProviderPreset.OcrMode.DEEPSEEK_TOOLS_OCR, "{\"text\":\"WBC 12.4x10^9/L ↑\"}");
        assertEquals("WBC 12.4x10^9/L ↑", oDirect.text);

        OcrResult oPages = AiProtocol.parseOcrResponse(
                ApiProviderPreset.OcrMode.DEEPSEEK_TOOLS_OCR,
                "{\"pages\":[{\"markdown\":\"第一页：CRP 45 mg/L\"},{\"text\":\"第二页：PCT 0.8 ng/mL\"}]}");
        assertEquals(2, oPages.pageCount);
        assertTrue(oPages.text.contains("CRP 45 mg/L") && oPages.text.contains("PCT 0.8 ng/mL"));

        OcrResult oData = AiProtocol.parseOcrResponse(
                ApiProviderPreset.OcrMode.DEEPSEEK_TOOLS_OCR,
                "{\"data\":{\"content\":\"胸片示右下肺纹理增粗\"}}");
        assertEquals("胸片示右下肺纹理增粗", oData.text);
    }

    private static void testOpenAiCompatAsrAndVisionOcr() {
        ApiProviderPreset sf = ApiProviderPreset.findById(ApiProviderPreset.ID_SILICONFLOW);
        ApiProviderPreset zhipu = ApiProviderPreset.findById(ApiProviderPreset.ID_ZHIPU);
        assertNotNull(sf);
        assertNotNull(zhipu);

        byte[] fakeWav = WavSplitter.wrapPcmAsWav(new byte[1600]);
        AiProtocol.HttpRequestSpec sfAsr = AiProtocol.buildAsrRequest(
                sf, null, null, fakeWav, "sf.wav", "BOUND_SF");
        assertEquals("https://api.siliconflow.cn/v1/audio/transcriptions", sfAsr.url);
        String sfAsrBody = sfAsr.bodyAsUtf8();
        assertTrue(sfAsrBody.contains("name=\"model\""), "OpenAI ASR must include model field");
        assertTrue(sfAsrBody.contains("FunAudioLLM/SenseVoiceSmall"), "SiliconFlow default ASR model");

        AiProtocol.HttpRequestSpec zpAsr = AiProtocol.buildAsrRequest(
                zhipu, null, "glm-asr-2512", fakeWav, "zp.wav", "BOUND_ZP");
        assertEquals("https://open.bigmodel.cn/api/paas/v4/audio/transcriptions", zpAsr.url);
        assertTrue(zpAsr.bodyAsUtf8().contains("glm-asr-2512"), "Zhipu custom ASR model override");

        AsrResult openaiAsrRes = AiProtocol.parseAsrResponse("{\"text\":\"血压140/90\",\"duration\":8.5}");
        assertEquals("血压140/90", openaiAsrRes.text);
        assertEquals(8500L, openaiAsrRes.durationMs, "duration seconds should convert to ms");

        // OpenAI Vision OCR request & Base64 Data URL
        byte[] fakeJpeg = "JPEGDATA".getBytes(StandardCharsets.US_ASCII);
        AiProtocol.HttpRequestSpec zpOcr = AiProtocol.buildOcrRequest(
                zhipu, null, "deepseek-chat", "数值检验单", fakeJpeg, "lab.jpg", null);
        assertEquals("https://open.bigmodel.cn/api/paas/v4/chat/completions", zpOcr.url);
        assertEquals("application/json; charset=utf-8", zpOcr.contentType);
        Map<String, Object> reqJson = SimpleJson.parseObject(zpOcr.bodyAsUtf8());
        // Legacy misconfigured deepseek-chat should auto-correct to Zhipu's vision model (glm-4v-plus)
        assertEquals("glm-4v-plus", SimpleJson.getString(reqJson, "model"),
                "Misconfigured deepseek-chat must not be sent as vision model");
        assertTrue(zpOcr.bodyAsUtf8().contains("data:image/jpeg;base64,SlBFR0RBVEE="),
                "Vision request must embed Base64 Data URL");

        // Custom OpenAI vision with no fallback vision model rejects deepseek-chat explicitly
        ApiProviderPreset badCustom = new ApiProviderPreset(
                "custom", "自定义", "https://example.com", "/v1/chat/completions", "deepseek-chat",
                ApiProviderPreset.AsrMode.OPENAI_AUDIO_TRANSCRIPTIONS, "/v1/audio/transcriptions", "whisper-1",
                ApiProviderPreset.OcrMode.OPENAI_VISION_CHAT, "/v1/chat/completions", "deepseek-chat");
        assertThrowsIllegalArg(() -> AiProtocol.resolveVisionModel(badCustom, "deepseek-chat"),
                "Text-only deepseek-chat must be rejected when no vision model is configured");

        OcrResult visionRes = AiProtocol.parseOcrResponse(
                ApiProviderPreset.OcrMode.OPENAI_VISION_CHAT,
                "{\"choices\":[{\"message\":{\"content\":\"血红蛋白 112 g/L ↓\"}}]}");
        assertEquals("血红蛋白 112 g/L ↓", visionRes.text);
    }

    private static void testDiarizationParsingAndFallback() {
        // 1. Standard JSON array
        String arrJson = "[{\"role\":\"doctor\",\"text\":\"哪里不舒服？\"},"
                + "{\"role\":\"patient_or_other\",\"text\":\"咳嗽三天，有点发烧。\"},"
                + "{\"role\":\"uncertain\",\"text\":\"嗯，好的。\"}]";
        List<DiarizedSegment> s1 = AiProtocol.parseDiarizationResponse(arrJson, "原文");
        assertEquals(3, s1.size());
        assertEquals(DiarizedSegment.Role.DOCTOR, s1.get(0).role);
        assertEquals("哪里不舒服？", s1.get(0).text);
        assertEquals(DiarizedSegment.Role.PATIENT_OR_OTHER, s1.get(1).role);
        assertEquals(DiarizedSegment.Role.UNCERTAIN, s1.get(2).role);
        assertTrue(DiarizedSegment.formatTranscript(s1).contains("[医生] 哪里不舒服？"));

        // 2. Wrapped { "segments": [...] }
        String wrappedJson = "{\"segments\":[{\"role\":\"医生\",\"text\":\"量过体温吗\"},{\"role\":\"患者\",\"text\":\"38度5\"}]}";
        List<DiarizedSegment> s2 = AiProtocol.parseDiarizationResponse(wrappedJson, "原文");
        assertEquals(2, s2.size());
        assertEquals(DiarizedSegment.Role.DOCTOR, s2.get(0).role);
        assertEquals(DiarizedSegment.Role.PATIENT_OR_OTHER, s2.get(1).role);

        // 3. Markdown ```json fenced block with prose
        String fenced = "整理结果如下：\n```json\n"
                + "[{\"speaker\":\"doctor\",\"content\":\"有没有药物过敏史？\"},"
                + "{\"speaker\":\"patient\",\"content\":\"青霉素过敏。\"}]\n```";
        List<DiarizedSegment> s3 = AiProtocol.parseDiarizationResponse(fenced, "原文");
        assertEquals(2, s3.size());
        assertEquals("青霉素过敏。", s3.get(1).text);

        // 4. Malformed / garbage response falls back cleanly to single UNCERTAIN preserving full text
        String original = "患者自述胸闷气促两小时，伴大汗。";
        List<DiarizedSegment> fallback = AiProtocol.parseDiarizationResponse("抱歉，我无法解析该格式{{{", original);
        assertEquals(1, fallback.size(), "Malformed JSON must fall back to 1 UNCERTAIN segment");
        assertEquals(DiarizedSegment.Role.UNCERTAIN, fallback.get(0).role);
        assertEquals(original, fallback.get(0).text, "Original text must be preserved verbatim on fallback");

        // 5. Empty segments array also falls back without losing text
        List<DiarizedSegment> emptyFallback = AiProtocol.parseDiarizationResponse("{\"segments\":[]}", original);
        assertEquals(1, emptyFallback.size());
        assertEquals(DiarizedSegment.Role.UNCERTAIN, emptyFallback.get(0).role);
        assertEquals(original, emptyFallback.get(0).text);
    }

    private static void testYellowMarkPromptContract() {
        String admissionSys = MedicalPromptBuilder.buildSystemPrompt(
                MedicalPromptBuilder.GenerationMode.ADMISSION_RECORD, false);
        assertTrue(admissionSys.contains(YellowMarkEngine.MARKER_PREFIX), "Must require {{待核: marker");
        assertTrue(admissionSys.contains(YellowMarkEngine.MARKER_SUFFIX), "Must close }} marker");
        assertTrue(admissionSys.contains("严禁使用「待补充」「XXX」"), "Must ban legacy 待补充/XXX placeholders");
        assertTrue(admissionSys.contains("入院记录"), "Admission mode should mention 入院记录");

        String withFirstCourseSys = MedicalPromptBuilder.buildSystemPrompt(
                MedicalPromptBuilder.GenerationMode.ADMISSION_RECORD, true);
        assertTrue(withFirstCourseSys.contains("首次病程记录"), "includeFirstCourse=true must include 首次病程记录");

        String dualModeSys = MedicalPromptBuilder.buildSystemPrompt(
                MedicalPromptBuilder.GenerationMode.ADMISSION_WITH_FIRST_COURSE, false);
        assertTrue(dualModeSys.contains("入院记录") && dualModeSys.contains("首次病程记录"),
                "ADMISSION_WITH_FIRST_COURSE must mention both records");

        String contSys = MedicalPromptBuilder.buildSystemPrompt(
                MedicalPromptBuilder.GenerationMode.COURSE_CONTINUATION, false);
        assertTrue(contSys.contains("续写") && contSys.contains("历史病程"),
                "COURSE_CONTINUATION must instruct chronological continuation");
    }

    private static void testProbeAndErrorMapping() {
        ApiProviderPreset deepseek = ApiProviderPreset.defaultPreset();
        AiProtocol.HttpRequestSpec probe = AiProtocol.buildModelsProbeRequest(deepseek, null);
        assertEquals("GET", probe.method);
        assertEquals("https://api.deepseek.com/v1/models", probe.url);

        ApiProviderPreset zhipu = ApiProviderPreset.findById(ApiProviderPreset.ID_ZHIPU);
        assertEquals("https://open.bigmodel.cn/api/paas/v4/models",
                AiProtocol.buildModelsProbeRequest(zhipu, null).url);

        AiProtocol.HttpRequestSpec chatProbe = AiProtocol.buildChatProbeRequest(deepseek, null, null);
        assertEquals("POST", chatProbe.method);
        assertEquals("https://api.deepseek.com/v1/chat/completions", chatProbe.url);
        Map<String, Object> probeBody = SimpleJson.parseObject(chatProbe.bodyAsUtf8());
        assertEquals(1L, SimpleJson.asLong(probeBody.get("max_tokens"), -1L));

        ConnectionTestResult okRes = ConnectionTestResult.ok(180, 200, probe.url, "ok");
        assertTrue(okRes.success);
        assertEquals(180L, okRes.latencyMs);
        assertEquals(200, okRes.httpCode);

        // Chinese HTTP error mappings
        assertTrue(AiProtocol.formatHttpError(401, "{\"error\":{\"message\":\"invalid_api_key\"}}").contains("Key 无效"));
        assertTrue(AiProtocol.formatHttpError(403, "").contains("无权限"));
        assertTrue(AiProtocol.formatHttpError(404, "").contains("不可用"));
        assertTrue(AiProtocol.formatHttpError(429, "").contains("限流"));
        assertTrue(AiProtocol.formatHttpError(503, "").contains("服务端异常"));

        // Chinese network error mappings
        assertTrue(AiProtocol.formatNetworkError(new SocketTimeoutException("read timed out")).contains("超时"));
        assertTrue(AiProtocol.formatNetworkError(new UnknownHostException("api.deepseek.com")).contains("网络不可达"));
        assertTrue(AiProtocol.formatNetworkError(new ConnectException("refused")).contains("网络不可达"));

        // SSE delta parsing
        String sse = "{\"choices\":[{\"delta\":{\"content\":\"{{待核:无发热}}\"}}]}";
        assertEquals("{{待核:无发热}}", AiProtocol.parseSseDelta(sse));
        assertEquals("", AiProtocol.parseSseDelta("[DONE]"));
    }

    private static void testRedactorIntegration() {
        String clinicalText = "床号：12床，姓名：张伟，住院号：ZY2026041201，"
                + "联系电话：13912345678，身份证号：11010119900101123X，家属身份证：31010119850505456x。";

        String masked = TextRedactor.redact(clinicalText, true);
        assertTrue(masked.contains("床号：12床"), "Bed number must remain verbatim");
        assertTrue(masked.contains("姓名：张伟"), "Patient name must remain verbatim");
        assertTrue(masked.contains("住院号：ZY2026041201"), "Admission number must remain verbatim");
        assertTrue(masked.contains("139****5678"), "11-digit mobile must be masked");
        assertFalse(masked.contains("13912345678"), "Raw mobile must be masked");
        assertTrue(masked.contains("110101********123X"), "18-digit ID with uppercase X must be masked");
        assertTrue(masked.contains("310101********456x"), "18-digit ID with lowercase x must be masked");

        String unmasked = TextRedactor.redact(clinicalText, false);
        assertEquals(clinicalText, unmasked, "maskPhoneAndId=false must keep everything verbatim");

        // Verify MedicalPromptBuilder applies TextRedactor without touching name/bed/admNo
        String promptMasked = MedicalPromptBuilder.buildUserPrompt(
                "入院记录", "【主诉】\n【现病史】",
                MedicalPromptBuilder.GenerationMode.ADMISSION_RECORD, false,
                clinicalText, null, true);
        assertTrue(promptMasked.contains("姓名：张伟") && promptMasked.contains("12床") && promptMasked.contains("ZY2026041201"));
        assertTrue(promptMasked.contains("139****5678") && promptMasked.contains("110101********123X"));

        String promptRaw = MedicalPromptBuilder.buildUserPrompt(
                "入院记录", "【主诉】",
                MedicalPromptBuilder.GenerationMode.ADMISSION_RECORD, false,
                clinicalText, null, false);
        assertTrue(promptRaw.contains("13912345678") && promptRaw.contains("11010119900101123X"));
    }

    private static void testWorkSessionStateLifecycle() {
        WorkSessionState state = WorkSessionState.getInstance();
        state.clearAll();

        state.setActivePatientId("p_001");
        state.addPendingAudioPath("/cache/audio/rec_1.wav");
        state.appendTranscriptText("患者咳嗽三天");
        state.addPendingPhotoPath("/cache/photos/ocr_1.jpg");
        state.addPendingOcrText("WBC 12.1 ↑");
        state.setDraftText("【主诉】咳嗽3天。");
        state.setGenerationMode(MedicalPromptBuilder.GenerationMode.COURSE_CONTINUATION);

        assertTrue(state.isDirty());
        assertTrue(state.hasPendingMaterials());
        assertEquals("p_001", state.getActivePatientId());
        assertEquals(1, state.getPendingAudioPaths().size());
        assertEquals(1, state.getPendingPhotoPaths().size());
        assertEquals(1, state.getPendingOcrTexts().size());

        state.clearPatientDraft();
        assertEquals("p_001", state.getActivePatientId(), "clearPatientDraft keeps activePatientId");
        assertFalse(state.isDirty());
        assertFalse(state.hasPendingMaterials());

        state.clearAll();
        assertEquals("", state.getActivePatientId());
        assertEquals(MedicalPromptBuilder.GenerationMode.ADMISSION_RECORD, state.getGenerationMode());
    }

    private static byte[] buildDeterministicPcm(int length) {
        byte[] pcm = new byte[length];
        for (int i = 0; i < length; i++) {
            pcm[i] = (byte) ((i * 31 + 17) & 0xFF);
        }
        return pcm;
    }

    private static byte[] buildWavWithJunkChunk(byte[] pcm, String junkPayload) {
        byte[] junkBytes = junkPayload.getBytes(StandardCharsets.US_ASCII);
        int junkChunkLen = 8 + junkBytes.length + (junkBytes.length % 2);
        int riffSize = 4 + (8 + 16) + junkChunkLen + (8 + pcm.length);
        ByteArrayOutputStream out = new ByteArrayOutputStream(8 + riffSize);
        byte[] stdHeader = WavSplitter.createWavHeader(pcm.length);
        // RIFF + new riffSize + WAVE + fmt (bytes 0..35)
        byte[] prefix = Arrays.copyOf(stdHeader, 36);
        writeIntLE(prefix, 4, riffSize);
        out.write(prefix, 0, prefix.length);
        // JUNK chunk
        byte[] junkHead = new byte[8];
        junkHead[0] = 'J'; junkHead[1] = 'U'; junkHead[2] = 'N'; junkHead[3] = 'K';
        writeIntLE(junkHead, 4, junkBytes.length);
        out.write(junkHead, 0, 8);
        out.write(junkBytes, 0, junkBytes.length);
        if ((junkBytes.length & 1) != 0) {
            out.write(0);
        }
        // data chunk
        out.write(stdHeader, 36, 8);
        out.write(pcm, 0, pcm.length);
        return out.toByteArray();
    }

    private static void assertValidWavHeader(byte[] wav, int expectedPcmLen) {
        assertTrue(wav.length == WavSplitter.WAV_HEADER_SIZE + expectedPcmLen);
        assertEquals("RIFF", new String(wav, 0, 4, StandardCharsets.US_ASCII));
        assertEquals(36L + expectedPcmLen, readUIntLE(wav, 4), "RIFF chunk size must be 36 + pcmLen");
        assertEquals("WAVE", new String(wav, 8, 4, StandardCharsets.US_ASCII));
        assertEquals("fmt ", new String(wav, 12, 4, StandardCharsets.US_ASCII));
        assertEquals(16L, readUIntLE(wav, 16));
        assertEquals(1, readUShortLE(wav, 20), "PCM format = 1");
        assertEquals(1, readUShortLE(wav, 22), "Mono = 1");
        assertEquals(16000L, readUIntLE(wav, 24), "16000 Hz");
        assertEquals(32000L, readUIntLE(wav, 28), "32000 byteRate");
        assertEquals(2, readUShortLE(wav, 32), "blockAlign = 2");
        assertEquals(16, readUShortLE(wav, 34), "16-bit");
        assertEquals("data", new String(wav, 36, 4, StandardCharsets.US_ASCII));
        assertEquals((long) expectedPcmLen, readUIntLE(wav, 40), "data chunk size must match pcmLen");
    }

    private static void assertThrowsIllegalArg(Runnable action, String desc) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        fail("Expected IllegalArgumentException for: " + desc);
    }

    private static int readUShortLE(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8);
    }

    private static long readUIntLE(byte[] b, int off) {
        return (b[off] & 0xFFL)
                | ((b[off + 1] & 0xFFL) << 8)
                | ((b[off + 2] & 0xFFL) << 16)
                | ((b[off + 3] & 0xFFL) << 24);
    }

    private static void writeIntLE(byte[] buf, int offset, int value) {
        buf[offset] = (byte) (value & 0xFF);
        buf[offset + 1] = (byte) ((value >>> 8) & 0xFF);
        buf[offset + 2] = (byte) ((value >>> 16) & 0xFF);
        buf[offset + 3] = (byte) ((value >>> 24) & 0xFF);
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursively(child);
                }
            }
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}

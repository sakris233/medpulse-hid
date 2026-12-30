package com.bletyper.app;

import com.bletyper.app.ai.AiProtocol;
import com.bletyper.app.ai.AsrResult;
import com.bletyper.app.ai.BatchRoundSplitter;
import com.bletyper.app.ai.ConnectionTestResult;
import com.bletyper.app.ai.DiarizedSegment;
import com.bletyper.app.ai.MedicalPromptBuilder;
import com.bletyper.app.ai.OcrResult;
import com.bletyper.app.ai.PatientInfoExtractor;
import com.bletyper.app.ai.PatientInfoExtractor.ExtractedPatientInfo;
import com.bletyper.app.media.WavSplitter;
import com.bletyper.app.model.ApiProviderPreset;
import com.bletyper.app.model.PatientRecord;
import com.bletyper.app.model.TextRedactor;
import com.bletyper.app.model.UiStrings;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Multi-provider clinical AI client supporting:
 * - DeepSeek official Chat / ASR ({@code /v1/tools/asr}) / OCR ({@code /v1/tools/ocr})
 * - OpenAI-compatible Chat / ASR ({@code /audio/transcriptions}) / Vision OCR ({@code /chat/completions})
 * - One-click connectivity probe ({@link #testConnection})
 * - LLM speaker diarization ({@link #diarizeTranscript})
 * - Wave 0 {@link TextRedactor} privacy rules and {@code {{待核:...}}} yellow-mark contract
 * - Full backward compatibility with existing {@code MainActivity} callers.
 */
public class AiMedicalClient {

    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 90000;
    private static final int PROBE_CONNECT_TIMEOUT_MS = 10000;
    private static final int PROBE_READ_TIMEOUT_MS = 15000;

    private static volatile boolean maskPhoneAndIdDefault = true;
    private static volatile BatchChatConfig batchChatConfig = new BatchChatConfig(
            ApiProviderPreset.defaultPreset(), "", "", "");

    public interface StreamCallback {
        void onDelta(String chunk);
        void onComplete(String fullText);
        void onError(String message);
    }

    public interface OcrCallback {
        void onSuccess(String extractedText);
        void onError(String message);
    }

    public interface AsrCallback {
        void onSuccess(AsrResult result);
        void onError(String message);
    }

    public interface MultiChunkAsrCallback {
        void onChunkProgress(int completedChunks, int totalChunks, String chunkText);
        void onSuccess(String fullTranscript, long totalDurationMs);
        void onError(String message);
    }

    public interface DiarizationCallback {
        void onSuccess(List<DiarizedSegment> segments, String formattedText);
        void onError(String message);
    }

    public interface ConnectionTestCallback {
        void onResult(ConnectionTestResult result);
    }

    /**
     * Callback for admission-modal patient extraction. A usable regex fallback is delivered to
     * {@link #onSuccess(ExtractedPatientInfo)} with {@code usedFallbackRegex=true}; {@link #onError}
     * is used when no usable local information can be returned.
     */
    public interface PatientInfoCallback {
        void onSuccess(ExtractedPatientInfo result);
        void onError(String message);
    }

    /** Callback for the validated, anti-misattributed multi-patient ward-round result. */
    public interface BatchRoundCallback {
        void onSuccess(BatchRoundSplitter.BatchResult result);
        void onError(String message);
    }

    /**
     * Snapshot of the unified single-key Chat configuration used by the four-argument batch
     * method. Frontend settings should call {@link #setBatchChatConfig} when the existing API
     * configuration changes; the explicit-config overloads bypass this snapshot.
     */
    public static final class BatchChatConfig {
        public final ApiProviderPreset preset;
        public final String overrideBaseUrl;
        public final String overrideChatModel;
        public final String apiKey;

        public BatchChatConfig(ApiProviderPreset preset, String overrideBaseUrl,
                               String overrideChatModel, String apiKey) {
            this.preset = preset != null ? preset : ApiProviderPreset.defaultPreset();
            this.overrideBaseUrl = overrideBaseUrl != null ? overrideBaseUrl.trim() : "";
            this.overrideChatModel = overrideChatModel != null ? overrideChatModel.trim() : "";
            this.apiKey = apiKey != null ? apiKey.trim() : "";
        }

        public ApiProviderPreset getPreset() { return preset; }
        public String getOverrideBaseUrl() { return overrideBaseUrl; }
        public String getOverrideChatModel() { return overrideChatModel; }
        public String getApiKey() { return apiKey; }
    }

    public static boolean isMaskPhoneAndIdEnabled() {
        return maskPhoneAndIdDefault;
    }

    public static void setMaskPhoneAndIdEnabled(boolean enabled) {
        maskPhoneAndIdDefault = enabled;
    }

    /**
     * Updates the in-memory unified Chat snapshot used by
     * {@link #generateBatchDailyProgress(String, List, String, BatchRoundCallback)}. The key stays
     * in memory and is never included in backups or batch results.
     */
    public static void setBatchChatConfig(ApiProviderPreset preset, String overrideBaseUrl,
                                          String overrideChatModel, String apiKey) {
        batchChatConfig = new BatchChatConfig(preset, overrideBaseUrl, overrideChatModel, apiKey);
    }

    public static BatchChatConfig getBatchChatConfig() {
        return batchChatConfig;
    }

    /**
     * Applies Wave 0 {@link TextRedactor} rules using the current global {@code maskPhoneAndId} toggle.
     * Patient name, bed number, and admission number are ALWAYS preserved verbatim.
     */
    public static String deidentify(String text) {
        return deidentify(text, maskPhoneAndIdDefault);
    }

    public static String deidentify(String text, boolean maskPhoneAndId) {
        if (text == null) {
            return "";
        }
        return TextRedactor.redact(text, maskPhoneAndId);
    }

    /**
     * Backward-compatible prompt builder delegating to {@link MedicalPromptBuilder}.
     */
    public static String buildCustomPrompt(
            String templateName,
            String templateFormat,
            String genMode,
            String combinedNotes) {
        return MedicalPromptBuilder.buildCustomPrompt(
                templateName, templateFormat, genMode, combinedNotes, maskPhoneAndIdDefault);
    }

    // ==================== Connectivity Test ====================

    public static void testConnection(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideChatModel,
            String apiKey,
            ConnectionTestCallback cb) {
        new Thread(() -> {
            ConnectionTestResult result = testConnectionSync(preset, overrideBaseUrl, overrideChatModel, apiKey);
            if (cb != null) {
                cb.onResult(result);
            }
        }, "AiConnTest").start();
    }

    public static ConnectionTestResult testConnectionSync(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideChatModel,
            String apiKey) {
        long startNs = System.nanoTime();
        ApiProviderPreset p = preset != null ? preset : ApiProviderPreset.defaultPreset();
        String trimmedKey = apiKey == null ? "" : apiKey.trim();
        if (trimmedKey.isEmpty()) {
            return ConnectionTestResult.fail(0L, 0, "", "请先填写 API Key");
        }
        AiProtocol.HttpRequestSpec modelsReq = AiProtocol.buildModelsProbeRequest(p, overrideBaseUrl);
        if (modelsReq.url.isEmpty() || !modelsReq.url.startsWith("http")) {
            return ConnectionTestResult.fail(0L, 0, modelsReq.url, "请先填写有效的 API Base URL");
        }

        try {
            HttpResponse modelsResp = executeHttp(modelsReq, trimmedKey, PROBE_CONNECT_TIMEOUT_MS, PROBE_READ_TIMEOUT_MS);
            long latencyMs = elapsedMs(startNs);
            if (modelsResp.code >= 200 && modelsResp.code < 300) {
                return ConnectionTestResult.ok(
                        latencyMs,
                        modelsResp.code,
                        modelsReq.url,
                        "连接成功（" + p.displayName + " · " + latencyMs + " ms）");
            }
            if (modelsResp.code == 404 || modelsResp.code == 405) {
                // Fallback to minimal max_tokens=1 chat completion probe for endpoints without /models
                AiProtocol.HttpRequestSpec chatReq = AiProtocol.buildChatProbeRequest(p, overrideBaseUrl, overrideChatModel);
                long chatStartNs = System.nanoTime();
                HttpResponse chatResp = executeHttp(chatReq, trimmedKey, PROBE_CONNECT_TIMEOUT_MS, PROBE_READ_TIMEOUT_MS);
                long chatLatencyMs = elapsedMs(chatStartNs);
                if (chatResp.code >= 200 && chatResp.code < 300) {
                    return ConnectionTestResult.ok(
                            chatLatencyMs,
                            chatResp.code,
                            chatReq.url,
                            "连接成功（" + p.displayName + " · " + chatLatencyMs + " ms）");
                }
                return ConnectionTestResult.fail(
                        chatLatencyMs,
                        chatResp.code,
                        chatReq.url,
                        AiProtocol.formatHttpError(chatResp.code, chatResp.body));
            }
            return ConnectionTestResult.fail(
                    latencyMs,
                    modelsResp.code,
                    modelsReq.url,
                    AiProtocol.formatHttpError(modelsResp.code, modelsResp.body));
        } catch (Exception e) {
            return ConnectionTestResult.fail(elapsedMs(startNs), 0, modelsReq.url, AiProtocol.formatNetworkError(e));
        }
    }

    // ==================== ASR (DeepSeek / OpenAI-compatible) ====================

    public static void transcribeAudio(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideAsrModel,
            String apiKey,
            byte[] wavBytes,
            AsrCallback cb) {
        new Thread(() -> {
            try {
                AsrResult result = transcribeAudioSync(preset, overrideBaseUrl, overrideAsrModel, apiKey, wavBytes);
                if (cb != null) {
                    cb.onSuccess(result);
                }
            } catch (Exception e) {
                if (cb != null) {
                    cb.onError(e.getMessage() != null ? e.getMessage() : "语音转写失败");
                }
            }
        }, "AiAsr").start();
    }

    public static AsrResult transcribeAudioSync(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideAsrModel,
            String apiKey,
            byte[] wavBytes) throws IOException {
        ApiProviderPreset p = preset != null ? preset : ApiProviderPreset.defaultPreset();
        String trimmedKey = requireApiKey(apiKey);
        List<byte[]> chunks = WavSplitter.splitBytes(wavBytes);
        List<String> texts = new ArrayList<>();
        long totalDurationMs = 0L;
        boolean hasDuration = false;
        String lastRaw = "";

        for (int i = 0; i < chunks.size(); i++) {
            String filename = chunks.size() == 1 ? "recording.wav" : String.format("recording_part%02d.wav", i + 1);
            AiProtocol.HttpRequestSpec req = AiProtocol.buildAsrRequest(
                    p, overrideBaseUrl, overrideAsrModel, chunks.get(i), filename, null);
            HttpResponse resp = executeHttp(req, trimmedKey, CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS);
            if (resp.code < 200 || resp.code >= 300) {
                throw new IOException(AiProtocol.formatHttpError(resp.code, resp.body));
            }
            AsrResult chunkRes = AiProtocol.parseAsrResponse(resp.body);
            texts.add(chunkRes.text);
            lastRaw = chunkRes.rawResponse;
            if (chunkRes.durationMs >= 0) {
                totalDurationMs += chunkRes.durationMs;
                hasDuration = true;
            }
        }
        String joined = WavSplitter.joinTranscripts(texts);
        return new AsrResult(joined, hasDuration ? totalDurationMs : WavSplitter.getDurationMs(wavBytes), lastRaw);
    }

    /**
     * Automatically splits a local 16kHz PCM WAV file (strictly &lt;= 110s / 7.5 MiB per chunk),
     * transcribes chunks sequentially with progress callbacks, and cleans up temporary split parts.
     */
    public static void transcribeAudioFile(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideAsrModel,
            String apiKey,
            File wavFile,
            MultiChunkAsrCallback cb) {
        new Thread(() -> {
            File tempSplitDir = null;
            List<File> partFiles = null;
            try {
                if (wavFile == null || !wavFile.exists()) {
                    throw new IOException("录音文件不存在");
                }
                ApiProviderPreset p = preset != null ? preset : ApiProviderPreset.defaultPreset();
                String trimmedKey = requireApiKey(apiKey);

                tempSplitDir = new File(wavFile.getParentFile(), "chunks_" + System.currentTimeMillis());
                partFiles = WavSplitter.splitFile(wavFile, tempSplitDir);
                int total = partFiles.size();
                List<String> transcripts = new ArrayList<>(total);
                long totalDurationMs = 0L;

                for (int i = 0; i < total; i++) {
                    File part = partFiles.get(i);
                    byte[] partBytes = readAllBytes(part);
                    AiProtocol.HttpRequestSpec req = AiProtocol.buildAsrRequest(
                            p, overrideBaseUrl, overrideAsrModel, partBytes, part.getName(), null);
                    HttpResponse resp = executeHttp(req, trimmedKey, CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS);
                    if (resp.code < 200 || resp.code >= 300) {
                        throw new IOException(AiProtocol.formatHttpError(resp.code, resp.body));
                    }
                    AsrResult chunkRes = AiProtocol.parseAsrResponse(resp.body);
                    transcripts.add(chunkRes.text);
                    long dur = chunkRes.durationMs >= 0 ? chunkRes.durationMs : WavSplitter.getDurationMs(part);
                    totalDurationMs += dur;
                    if (cb != null) {
                        cb.onChunkProgress(i + 1, total, chunkRes.text);
                    }
                }
                String full = WavSplitter.joinTranscripts(transcripts);
                if (cb != null) {
                    cb.onSuccess(full, totalDurationMs);
                }
            } catch (Exception e) {
                if (cb != null) {
                    cb.onError(e instanceof IOException ? e.getMessage() : AiProtocol.formatNetworkError(e));
                }
            } finally {
                if (partFiles != null) {
                    for (File f : partFiles) {
                        if (f != null && f.exists()) {
                            //noinspection ResultOfMethodCallIgnored
                            f.delete();
                        }
                    }
                }
                if (tempSplitDir != null && tempSplitDir.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    tempSplitDir.delete();
                }
            }
        }, "AiAsrFile").start();
    }

    // ==================== Speaker Diarization ====================

    public static void diarizeTranscript(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideChatModel,
            String apiKey,
            String rawTranscript,
            DiarizationCallback cb) {
        new Thread(() -> {
            try {
                List<DiarizedSegment> segments = diarizeTranscriptSync(
                        preset, overrideBaseUrl, overrideChatModel, apiKey, rawTranscript);
                if (cb != null) {
                    cb.onSuccess(segments, DiarizedSegment.formatTranscript(segments));
                }
            } catch (Exception e) {
                if (cb != null) {
                    cb.onError(e.getMessage() != null ? e.getMessage() : "医患角色标注失败");
                }
            }
        }, "AiDiarize").start();
    }

    public static List<DiarizedSegment> diarizeTranscriptSync(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideChatModel,
            String apiKey,
            String rawTranscript) throws IOException {
        if (rawTranscript == null || rawTranscript.trim().isEmpty()) {
            return new ArrayList<>();
        }
        ApiProviderPreset p = preset != null ? preset : ApiProviderPreset.defaultPreset();
        String trimmedKey = requireApiKey(apiKey);
        String url = requireChatUrl(p, overrideBaseUrl);
        String model = ApiProviderPreset.resolveEffectiveChatModel(p, overrideChatModel);

        String bodyJson = AiProtocol.buildChatRequestBody(
                model,
                MedicalPromptBuilder.buildDiarizationSystemPrompt(),
                MedicalPromptBuilder.buildDiarizationUserPrompt(rawTranscript, maskPhoneAndIdDefault),
                false,
                0.1,
                null);
        AiProtocol.HttpRequestSpec req = new AiProtocol.HttpRequestSpec(
                "POST", url, "application/json; charset=utf-8", bodyJson.getBytes(StandardCharsets.UTF_8));
        HttpResponse resp = executeHttp(req, trimmedKey, CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS);
        if (resp.code < 200 || resp.code >= 300) {
            throw new IOException(AiProtocol.formatHttpError(resp.code, resp.body));
        }
        String content = AiProtocol.parseChatCompletionContent(resp.body);
        return AiProtocol.parseDiarizationResponse(content, rawTranscript);
    }

    // ==================== Speech Transcript Patient Extraction ====================

    /**
     * Extracts patient information with an OpenAI-compatible chat model and merges any missing
     * fields from a conservative local regex fallback. The {@code maskPhoneAndIdDefault} switch is
     * applied to the transcript before it leaves the device. Transport, configuration, HTTP, and
     * malformed-response failures return the local fallback instead of failing the caller.
     */
    public static ExtractedPatientInfo extractPatientInfoSync(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideChatModel,
            String apiKey,
            String transcript) throws IOException {
        return extractPatientInfoAttempt(
                preset, overrideBaseUrl, overrideChatModel, apiKey, transcript).result;
    }

    /** Asynchronous counterpart to {@link #extractPatientInfoSync}; work runs on a worker thread. */
    public static void extractPatientInfo(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideChatModel,
            String apiKey,
            String transcript,
            PatientInfoCallback cb) {
        new Thread(() -> {
            PatientInfoAttempt attempt = extractPatientInfoAttempt(
                    preset, overrideBaseUrl, overrideChatModel, apiKey, transcript);
            if (cb == null) {
                return;
            }
            if (attempt.errorMessage != null && !attempt.result.hasAnyData()) {
                cb.onError(attempt.errorMessage);
            } else {
                cb.onSuccess(attempt.result);
            }
        }, "AiPatientInfo").start();
    }

    /** Legacy base-URL/model overload for callers that already hold flattened API settings. */
    public static ExtractedPatientInfo extractPatientInfoSync(
            String baseUrl,
            String model,
            String apiKey,
            String transcript) throws IOException {
        return extractPatientInfoSync(AiProtocol.inferPresetByBaseUrl(baseUrl),
                baseUrl, model, apiKey, transcript);
    }

    /** Legacy base-URL/model async overload. */
    public static void extractPatientInfo(
            String baseUrl,
            String model,
            String apiKey,
            String transcript,
            PatientInfoCallback cb) {
        ApiProviderPreset preset = AiProtocol.inferPresetByBaseUrl(baseUrl);
        extractPatientInfo(preset, baseUrl, model, apiKey, transcript, cb);
    }

    private static PatientInfoAttempt extractPatientInfoAttempt(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideChatModel,
            String apiKey,
            String transcript) {
        String rawTranscript = transcript != null ? transcript : "";
        ExtractedPatientInfo fallback = PatientInfoExtractor.extractByRegexFallback(rawTranscript);
        if (rawTranscript.trim().isEmpty()) {
            return new PatientInfoAttempt(fallback, "转写文本为空，无法提取患者信息");
        }

        String modelContent = "";
        try {
            ApiProviderPreset p = preset != null ? preset : ApiProviderPreset.defaultPreset();
            String trimmedKey = requireApiKey(apiKey);
            String url = requireChatUrl(p, overrideBaseUrl);
            String model = ApiProviderPreset.resolveEffectiveChatModel(p, overrideChatModel);
            if (model == null || model.trim().isEmpty()) {
                throw new IOException("请先在「设置」中填写患者信息提取模型名");
            }

            String safeTranscript = TextRedactor.redact(rawTranscript, maskPhoneAndIdDefault);
            String systemPrompt = PatientInfoExtractor.buildExtractionSystemPrompt();
            String userPrompt = PatientInfoExtractor.buildExtractionUserPrompt(safeTranscript);
            String bodyJson = AiProtocol.buildChatRequestBody(
                    model, systemPrompt, userPrompt, false, 0.0, null);
            AiProtocol.HttpRequestSpec request = new AiProtocol.HttpRequestSpec(
                    "POST", url, "application/json; charset=utf-8",
                    bodyJson.getBytes(StandardCharsets.UTF_8));
            HttpResponse response = executeHttp(request, trimmedKey, CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS);
            if (response.code < 200 || response.code >= 300) {
                throw new IOException(AiProtocol.formatHttpError(response.code, response.body));
            }

            modelContent = AiProtocol.parseChatCompletionContent(response.body);
            ExtractedPatientInfo llmResult = PatientInfoExtractor.parseExtractionResponse(modelContent);
            return new PatientInfoAttempt(
                    PatientInfoExtractor.mergeWithFallback(llmResult, fallback), null);
        } catch (IOException | RuntimeException e) {
            String message = e instanceof IOException
                    ? (e.getMessage() != null ? e.getMessage() : "患者信息提取失败")
                    : AiProtocol.formatNetworkError(e);
            ExtractedPatientInfo safeFallback = new ExtractedPatientInfo(
                    fallback.bedNo, fallback.name, fallback.gender, fallback.age,
                    fallback.admNo, fallback.phone, fallback.diagnosis,
                    fallback.suggestedTemplateKeyword, true, modelContent);
            return new PatientInfoAttempt(safeFallback, message);
        }
    }

    private static final class PatientInfoAttempt {
        final ExtractedPatientInfo result;
        final String errorMessage;

        PatientInfoAttempt(ExtractedPatientInfo result, String errorMessage) {
            this.result = result;
            this.errorMessage = errorMessage;
        }
    }

    // ==================== Medical Record Streaming Generation ====================

    /**
     * Provider-aware clinical record SSE streaming generator enforcing the {@code {{待核:...}}} contract,
     * Wave 0 {@link TextRedactor}, and explicit admission/first-course/course-continuation modes.
     */
    public static void generateRecordStream(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideChatModel,
            String apiKey,
            String templateName,
            String templateFormat,
            MedicalPromptBuilder.GenerationMode generationMode,
            boolean includeFirstCourse,
            String combinedNotes,
            String historyContext,
            boolean maskPhoneAndId,
            StreamCallback cb) {
        generateRecordStream(preset, overrideBaseUrl, overrideChatModel, apiKey,
                templateName, templateFormat, generationMode, includeFirstCourse,
                combinedNotes, historyContext, maskPhoneAndId, 0L, cb);
    }

    public static void generateRecordStream(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideChatModel,
            String apiKey,
            String templateName,
            String templateFormat,
            MedicalPromptBuilder.GenerationMode generationMode,
            boolean includeFirstCourse,
            String combinedNotes,
            String historyContext,
            boolean maskPhoneAndId,
            long recordTimeMillis,
            StreamCallback cb) {
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                ApiProviderPreset p = preset != null ? preset : ApiProviderPreset.defaultPreset();
                String trimmedKey = apiKey == null ? "" : apiKey.trim();
                String urlStr = AiProtocol.resolveChatUrl(p, overrideBaseUrl);
                if (urlStr.isEmpty() || !urlStr.startsWith("http")) {
                    if (cb != null) cb.onError("请先在「设置」中填写 API Base URL");
                    return;
                }
                if (trimmedKey.isEmpty()) {
                    if (cb != null) cb.onError("请先在「设置」中填写你的 API Key");
                    return;
                }
                String model = ApiProviderPreset.resolveEffectiveChatModel(p, overrideChatModel);
                if (model == null || model.trim().isEmpty()) {
                    if (cb != null) cb.onError("请先在「设置」中填写病历生成模型名");
                    return;
                }

                String systemPrompt = MedicalPromptBuilder.buildSystemPrompt(generationMode, includeFirstCourse);
                String userPrompt = MedicalPromptBuilder.buildUserPrompt(
                        templateName, templateFormat, generationMode, includeFirstCourse,
                        combinedNotes, historyContext, maskPhoneAndId, recordTimeMillis);
                String bodyJson = AiProtocol.buildChatRequestBody(model, systemPrompt, userPrompt, true, 0.25, null);

                URL url = new URL(urlStr);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
                conn.setReadTimeout(READ_TIMEOUT_MS);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setRequestProperty("Authorization", "Bearer " + trimmedKey);

                byte[] payload = bodyJson.getBytes(StandardCharsets.UTF_8);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload);
                    os.flush();
                }

                int code = conn.getResponseCode();
                InputStream is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
                if (code < 200 || code >= 300) {
                    if (cb != null) cb.onError(AiProtocol.formatHttpError(code, readSmallStream(is)));
                    return;
                }

                StringBuilder full = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        String trimmed = line.trim();
                        if (!trimmed.startsWith("data:")) {
                            continue;
                        }
                        String data = trimmed.substring(5).trim();
                        if ("[DONE]".equals(data)) {
                            break;
                        }
                        String delta = AiProtocol.parseSseDelta(data);
                        if (!delta.isEmpty()) {
                            full.append(delta);
                            if (cb != null) cb.onDelta(delta);
                        }
                    }
                }
                if (full.length() == 0) {
                    if (cb != null) cb.onError("模型未返回文本，请检查模型名或额度");
                } else {
                    if (cb != null) cb.onComplete(full.toString());
                }
            } catch (Exception e) {
                if (cb != null) cb.onError(AiProtocol.formatNetworkError(e));
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }, "AiGenerateStream").start();
    }

    /**
     * Backward-compatible streaming entry point kept for existing {@code MainActivity} callers.
     */
    public static void generateStream(
            String baseUrl,
            String model,
            String apiKey,
            String templateName,
            String templateFormat,
            String genMode,
            String combinedNotes,
            StreamCallback cb) {
        ApiProviderPreset preset = AiProtocol.inferPresetByBaseUrl(baseUrl);
        MedicalPromptBuilder.GenerationMode mode = MedicalPromptBuilder.GenerationMode.fromLegacy(genMode, templateName);
        generateRecordStream(
                preset,
                baseUrl,
                model,
                apiKey,
                templateName,
                templateFormat,
                mode,
                false,
                combinedNotes,
                null,
                maskPhoneAndIdDefault,
                cb);
    }

    /**
     * Asynchronously splits one multi-patient ward-round transcript and validates every attribution
     * before delivering structured daily-progress notes. Uses the unified Chat snapshot configured
     * through {@link #setBatchChatConfig}; with no snapshot key it reports a clear callback error.
     */
    public static void generateBatchDailyProgress(
            String transcript,
            List<PatientRecord> activePatients,
            String lang,
            BatchRoundCallback cb) {
        BatchChatConfig config = batchChatConfig;
        generateBatchDailyProgress(config.preset, config.overrideBaseUrl, config.overrideChatModel,
                config.apiKey, transcript, activePatients, lang, cb);
    }

    /** Explicit-config asynchronous overload for callers that already hold the existing Chat config. */
    public static void generateBatchDailyProgress(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideChatModel,
            String apiKey,
            String transcript,
            List<PatientRecord> activePatients,
            String lang,
            BatchRoundCallback cb) {
        new Thread(() -> {
            try {
                BatchRoundSplitter.BatchResult result = generateBatchDailyProgressSync(
                        preset, overrideBaseUrl, overrideChatModel, apiKey,
                        transcript, activePatients, lang);
                if (cb != null) cb.onSuccess(result);
            } catch (Exception e) {
                if (cb != null) cb.onError(batchErrorMessage(e, lang));
            }
        }, "AiBatchRound").start();
    }

    /**
     * Synchronous unified-Chat implementation behind the async callback API. The transcript is
     * redacted with the same global phone/identity toggle as other clinical generation calls; the
     * active roster is included so patient names and bed numbers remain available for attribution.
     */
    public static BatchRoundSplitter.BatchResult generateBatchDailyProgressSync(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideChatModel,
            String apiKey,
            String transcript,
            List<PatientRecord> activePatients,
            String lang) throws IOException {
        String emptyMessage = UiStrings.t(lang, "error_empty_transcript");
        if (transcript == null || transcript.trim().isEmpty()) {
            throw new IllegalArgumentException(emptyMessage);
        }
        ApiProviderPreset p = preset != null ? preset : ApiProviderPreset.defaultPreset();
        String trimmedKey = requireApiKey(apiKey);
        requireChatUrl(p, overrideBaseUrl);
        String model = ApiProviderPreset.resolveEffectiveChatModel(p, overrideChatModel);
        if (model == null || model.trim().isEmpty()) {
            throw new IOException(UiStrings.t(lang, "error_model"));
        }

        String safeTranscript = TextRedactor.redact(transcript.trim(), maskPhoneAndIdDefault);
        BatchRoundSplitter.BatchPrompt prompt = BatchRoundSplitter.buildPrompt(
                safeTranscript, activePatients, lang);
        AiProtocol.HttpRequestSpec request = AiProtocol.buildChatRequest(
                p, overrideBaseUrl, overrideChatModel, prompt.systemPrompt, prompt.userPrompt,
                false, 0.1, null);
        HttpResponse response = executeHttp(request, trimmedKey, CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS);
        if (response.code < 200 || response.code >= 300) {
            throw new IOException(AiProtocol.formatHttpError(response.code, response.body));
        }
        String rawModelOutput = AiProtocol.parseChatCompletionContent(response.body);
        return BatchRoundSplitter.parseAndValidate(rawModelOutput, activePatients, lang);
    }

    private static String batchErrorMessage(Exception error, String lang) {
        if (error instanceof BatchRoundSplitter.BatchRoundParseException) {
            return UiStrings.t(lang, "error_batch_malformed") + "：" + error.getMessage();
        }
        if (error instanceof IllegalArgumentException) {
            String message = error.getMessage();
            return message != null && !message.trim().isEmpty()
                    ? message : UiStrings.t(lang, "error_batch_malformed");
        }
        String formatted = AiProtocol.formatNetworkError(error);
        return formatted != null && !formatted.trim().isEmpty()
                ? formatted : UiStrings.t(lang, "error_network");
    }

    // ==================== OCR (DeepSeek /v1/tools/ocr & OpenAI Vision Chat) ====================

    public static void recognizeImageOcr(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideVisionModel,
            String apiKey,
            String ocrType,
            byte[] jpegBytes,
            OcrCallback cb) {
        new Thread(() -> {
            try {
                OcrResult res = recognizeImageOcrSync(
                        preset, overrideBaseUrl, overrideVisionModel, apiKey, ocrType, jpegBytes);
                String prefix = (ocrType != null && !ocrType.trim().isEmpty()) ? ("【" + ocrType.trim() + "】") : "";
                if (cb != null) {
                    cb.onSuccess(prefix + res.text);
                }
            } catch (Exception e) {
                if (cb != null) {
                    cb.onError(e.getMessage() != null ? e.getMessage() : "OCR 识别失败");
                }
            }
        }, "AiOcr").start();
    }

    public static OcrResult recognizeImageOcrSync(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideVisionModel,
            String apiKey,
            String ocrType,
            byte[] jpegBytes) throws IOException {
        ApiProviderPreset p = preset != null ? preset : ApiProviderPreset.defaultPreset();
        String trimmedKey = requireApiKey(apiKey);
        AiProtocol.HttpRequestSpec req;
        try {
            req = AiProtocol.buildOcrRequest(p, overrideBaseUrl, overrideVisionModel, ocrType, jpegBytes, "capture.jpg", null);
        } catch (IllegalArgumentException e) {
            throw new IOException(e.getMessage(), e);
        }
        HttpResponse resp = executeHttp(req, trimmedKey, CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS);
        if (resp.code < 200 || resp.code >= 300) {
            throw new IOException(AiProtocol.formatHttpError(resp.code, resp.body));
        }
        try {
            return AiProtocol.parseOcrResponse(p.ocrMode, resp.body);
        } catch (IllegalStateException e) {
            throw new IOException(e.getMessage(), e);
        }
    }

    /**
     * Backward-compatible OCR entry point kept for existing {@code MainActivity} callers.
     * Automatically routes DeepSeek URLs to {@code POST /v1/tools/ocr} and validates vision models for OpenAI mode.
     */
    public static void recognizeImageOcr(
            String baseUrl,
            String visionModel,
            String apiKey,
            String ocrType,
            byte[] jpegBytes,
            OcrCallback cb) {
        ApiProviderPreset preset = AiProtocol.inferPresetByBaseUrl(baseUrl);
        recognizeImageOcr(preset, baseUrl, visionModel, apiKey, ocrType, jpegBytes, cb);
    }

    // ==================== Template Extraction ====================

    public static void extractTemplateFromText(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideModel,
            String apiKey,
            String sampleText,
            OcrCallback cb) {
        new Thread(() -> {
            try {
                ApiProviderPreset p = preset != null ? preset : ApiProviderPreset.defaultPreset();
                String trimmedKey = requireApiKey(apiKey);
                String url = requireChatUrl(p, overrideBaseUrl);
                String model = ApiProviderPreset.resolveEffectiveChatModel(p, overrideModel);
                String prompt = MedicalPromptBuilder.buildTemplateExtractionFromTextPrompt(
                        sampleText, maskPhoneAndIdDefault);
                String bodyJson = AiProtocol.buildChatRequestBody(model, null, prompt, false, 0.1, null);
                AiProtocol.HttpRequestSpec req = new AiProtocol.HttpRequestSpec(
                        "POST", url, "application/json; charset=utf-8", bodyJson.getBytes(StandardCharsets.UTF_8));
                HttpResponse resp = executeHttp(req, trimmedKey, CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS);
                if (resp.code < 200 || resp.code >= 300) {
                    throw new IOException(AiProtocol.formatHttpError(resp.code, resp.body));
                }
                String text = AiProtocol.parseChatCompletionContent(resp.body).trim();
                if (text.isEmpty()) {
                    throw new IOException("未能提取出模板结构");
                }
                if (cb != null) cb.onSuccess(text);
            } catch (Exception e) {
                if (cb != null) cb.onError(e instanceof IOException ? e.getMessage() : AiProtocol.formatNetworkError(e));
            }
        }, "AiExtractTplText").start();
    }

    public static void extractTemplateFromText(
            String baseUrl,
            String model,
            String apiKey,
            String sampleText,
            OcrCallback cb) {
        ApiProviderPreset preset = AiProtocol.inferPresetByBaseUrl(baseUrl);
        extractTemplateFromText(preset, baseUrl, model, apiKey, sampleText, cb);
    }

    public static void extractTemplateFromImage(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideVisionModel,
            String overrideChatModel,
            String apiKey,
            byte[] jpegBytes,
            OcrCallback cb) {
        new Thread(() -> {
            try {
                ApiProviderPreset p = preset != null ? preset : ApiProviderPreset.defaultPreset();
                if (p.ocrMode == ApiProviderPreset.OcrMode.DEEPSEEK_TOOLS_OCR) {
                    OcrResult ocr = recognizeImageOcrSync(p, overrideBaseUrl, overrideVisionModel, apiKey, "模板提取", jpegBytes);
                    extractTemplateFromText(p, overrideBaseUrl, overrideChatModel, apiKey, ocr.text, cb);
                    return;
                }
                OcrResult res = recognizeImageOcrSync(p, overrideBaseUrl, overrideVisionModel, apiKey, "模板提取", jpegBytes);
                if (cb != null) cb.onSuccess(res.text);
            } catch (Exception e) {
                if (cb != null) cb.onError(e instanceof IOException ? e.getMessage() : AiProtocol.formatNetworkError(e));
            }
        }, "AiExtractTplImg").start();
    }

    public static void extractTemplateFromImage(
            String baseUrl,
            String visionModel,
            String apiKey,
            byte[] jpegBytes,
            OcrCallback cb) {
        ApiProviderPreset preset = AiProtocol.inferPresetByBaseUrl(baseUrl);
        extractTemplateFromImage(preset, baseUrl, visionModel, preset.chatModel, apiKey, jpegBytes, cb);
    }

    // ==================== Internal HTTP Helpers ====================

    private static final class HttpResponse {
        final int code;
        final String body;

        HttpResponse(int code, String body) {
            this.code = code;
            this.body = body != null ? body : "";
        }
    }

    private static HttpResponse executeHttp(
            AiProtocol.HttpRequestSpec req,
            String apiKey,
            int connectTimeoutMs,
            int readTimeoutMs) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(req.url);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod(req.method);
            conn.setConnectTimeout(connectTimeoutMs);
            conn.setReadTimeout(readTimeoutMs);
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);
            if (req.contentType != null && !req.contentType.isEmpty()) {
                conn.setRequestProperty("Content-Type", req.contentType);
            }
            if ("POST".equalsIgnoreCase(req.method) || "PUT".equalsIgnoreCase(req.method)) {
                conn.setDoOutput(true);
                conn.setFixedLengthStreamingMode(req.body.length);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(req.body);
                    os.flush();
                }
            }
            int code = conn.getResponseCode();
            InputStream is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
            return new HttpResponse(code, readStream(is, 256 * 1024));
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String requireApiKey(String apiKey) throws IOException {
        String trimmed = apiKey == null ? "" : apiKey.trim();
        if (trimmed.isEmpty()) {
            throw new IOException("请先在「设置」中填写 API Key");
        }
        return trimmed;
    }

    private static String requireChatUrl(ApiProviderPreset preset, String overrideBaseUrl)
            throws IOException {
        String url = AiProtocol.resolveChatUrl(preset, overrideBaseUrl);
        if (url == null || url.trim().isEmpty() || !url.startsWith("http")) {
            throw new IOException("请先在「设置」中填写有效的 API Base URL");
        }
        return url;
    }

    private static long elapsedMs(long startNs) {
        return Math.max(0L, (System.nanoTime() - startNs) / 1_000_000L);
    }

    private static String readSmallStream(InputStream is) {
        return readStream(is, 8192);
    }

    private static String readStream(InputStream is, int maxChars) {
        if (is == null) {
            return "";
        }
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[2048];
            int n;
            while ((n = br.read(buf)) >= 0 && sb.length() < maxChars) {
                int toAppend = Math.min(n, maxChars - sb.length());
                sb.append(buf, 0, toAppend);
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static byte[] readAllBytes(File file) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream((int) Math.min(file.length(), 16 * 1024 * 1024));
        byte[] buf = new byte[16 * 1024];
        try (FileInputStream fis = new FileInputStream(file)) {
            int n;
            while ((n = fis.read(buf)) >= 0) {
                baos.write(buf, 0, n);
            }
        }
        return baos.toByteArray();
    }
}

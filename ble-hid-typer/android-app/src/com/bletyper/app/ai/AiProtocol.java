package com.bletyper.app.ai;

import com.bletyper.app.model.ApiProviderPreset;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.net.ssl.SSLException;

/**
 * Pure-Java protocol layer for multi-provider AI Chat, ASR, OCR, connectivity probing,
 * diarization parsing, and Chinese error mapping.
 * Strictly zero Android SDK and zero org.json dependencies.
 */
public final class AiProtocol {

    public static final String DEEPSEEK_OCR_PURPOSE = "rich_layout_recognition";

    private AiProtocol() {
    }

    /**
     * Encapsulates a constructed HTTP request payload for pure-Java unit testing and execution.
     */
    public static final class HttpRequestSpec {
        public final String method;
        public final String url;
        public final String contentType;
        public final byte[] body;

        public HttpRequestSpec(String method, String url, String contentType, byte[] body) {
            this.method = method;
            this.url = url;
            this.contentType = contentType;
            this.body = body != null ? body : new byte[0];
        }

        public String bodyAsUtf8() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    /**
     * Resolves an endpoint URL using {@link ApiProviderPreset#resolveEndpointUrl(String, String)},
     * deduplicating overlapping {@code /v1} segments when a user-configured base URL already ends with {@code /v1}.
     */
    public static String resolveEndpoint(String baseUrl, String path) {
        String cleanBase = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
        String cleanPath = path == null ? "" : path.trim();
        if (!cleanPath.isEmpty() && !cleanPath.startsWith("/")) {
            cleanPath = "/" + cleanPath;
        }
        if (cleanBase.endsWith("/v1") && cleanPath.startsWith("/v1/")) {
            cleanPath = cleanPath.substring(3);
        }
        return ApiProviderPreset.resolveEndpointUrl(cleanBase, cleanPath);
    }

    public static String resolveChatUrl(ApiProviderPreset preset, String overrideBaseUrl) {
        ApiProviderPreset p = preset != null ? preset : ApiProviderPreset.defaultPreset();
        String base = ApiProviderPreset.resolveEffectiveBaseUrl(p, overrideBaseUrl);
        if (base.isEmpty()) {
            return "";
        }
        String path = firstNonBlank(p.chatPath, "/v1/chat/completions");
        return resolveEndpoint(base, path);
    }

    public static String resolveAsrUrl(ApiProviderPreset preset, String overrideBaseUrl) {
        ApiProviderPreset p = preset != null ? preset : ApiProviderPreset.defaultPreset();
        String base = ApiProviderPreset.resolveEffectiveBaseUrl(p, overrideBaseUrl);
        if (base.isEmpty()) {
            return "";
        }
        String defaultPath = (p.asrMode == ApiProviderPreset.AsrMode.DEEPSEEK_TOOLS_ASR)
                ? "/v1/tools/asr"
                : "/audio/transcriptions";
        String path = firstNonBlank(p.asrPath, defaultPath);
        return resolveEndpoint(base, path);
    }

    public static String resolveOcrUrl(ApiProviderPreset preset, String overrideBaseUrl) {
        ApiProviderPreset p = preset != null ? preset : ApiProviderPreset.defaultPreset();
        String base = ApiProviderPreset.resolveEffectiveBaseUrl(p, overrideBaseUrl);
        if (base.isEmpty()) {
            return "";
        }
        String defaultPath = (p.ocrMode == ApiProviderPreset.OcrMode.DEEPSEEK_TOOLS_OCR)
                ? "/v1/tools/ocr"
                : "/chat/completions";
        String path = firstNonBlank(p.ocrPath, defaultPath);
        return resolveEndpoint(base, path);
    }

    public static String resolveModelsUrl(ApiProviderPreset preset, String overrideBaseUrl) {
        ApiProviderPreset p = preset != null ? preset : ApiProviderPreset.defaultPreset();
        String base = ApiProviderPreset.resolveEffectiveBaseUrl(p, overrideBaseUrl);
        if (base.isEmpty()) {
            return "";
        }
        String chatPath = firstNonBlank(p.chatPath, "/v1/chat/completions");
        String modelsPath;
        if (chatPath.endsWith("/chat/completions")) {
            modelsPath = chatPath.substring(0, chatPath.length() - "/chat/completions".length()) + "/models";
        } else {
            modelsPath = "/models";
        }
        return resolveEndpoint(base, modelsPath);
    }

    /**
     * Infers the best matching preset from a legacy saved base URL.
     */
    public static ApiProviderPreset inferPresetByBaseUrl(String baseUrl) {
        if (baseUrl == null || baseUrl.trim().isEmpty()) {
            return ApiProviderPreset.defaultPreset();
        }
        String lower = baseUrl.trim().toLowerCase(Locale.ROOT);
        if (lower.contains("deepseek.com")) {
            return ApiProviderPreset.findByIdOrDefault(ApiProviderPreset.ID_DEEPSEEK);
        }
        if (lower.contains("siliconflow.cn") || lower.contains("siliconflow.com")) {
            return ApiProviderPreset.findByIdOrDefault(ApiProviderPreset.ID_SILICONFLOW);
        }
        if (lower.contains("bigmodel.cn")) {
            return ApiProviderPreset.findByIdOrDefault(ApiProviderPreset.ID_ZHIPU);
        }
        if (lower.contains("dashscope.aliyuncs.com")) {
            return ApiProviderPreset.findByIdOrDefault(ApiProviderPreset.ID_DASHSCOPE);
        }
        return ApiProviderPreset.findByIdOrDefault(ApiProviderPreset.ID_CUSTOM);
    }

    /**
     * Validates and resolves the vision model name for {@link ApiProviderPreset.OcrMode#OPENAI_VISION_CHAT}.
     * Prevents legacy misconfiguration where text-only {@code deepseek-chat} was passed to vision OCR.
     */
    public static String resolveVisionModel(ApiProviderPreset preset, String configuredVisionModel) {
        ApiProviderPreset p = preset != null ? preset : ApiProviderPreset.defaultPreset();
        if (p.ocrMode == ApiProviderPreset.OcrMode.DEEPSEEK_TOOLS_OCR) {
            String toolsModel = ApiProviderPreset.resolveEffectiveOcrModel(p, null);
            if (toolsModel.isEmpty()
                    && ApiProviderPreset.ID_DEEPSEEK.equalsIgnoreCase(p.id)) {
                return "deepseek-ocr";
            }
            return toolsModel;
        }
        String candidate = ApiProviderPreset.resolveEffectiveOcrModel(p, configuredVisionModel);
        if (isKnownTextOnlyModel(candidate)) {
            String presetDefault = ApiProviderPreset.resolveEffectiveOcrModel(p, null);
            if (!presetDefault.equals(candidate)
                    && !presetDefault.isEmpty()
                    && !isKnownTextOnlyModel(presetDefault)) {
                return presetDefault;
            }
            throw new IllegalArgumentException(
                    "视觉 OCR 模型不能使用纯文本模型（" + candidate + "），请切换为 DeepSeek 工具 OCR 或配置支持视觉的模型");
        }
        if (candidate.isEmpty()) {
            throw new IllegalArgumentException("请配置有效的视觉 OCR 模型名");
        }
        return candidate;
    }

    public static boolean isKnownTextOnlyModel(String model) {
        if (model == null) {
            return false;
        }
        String lower = model.trim().toLowerCase(Locale.ROOT);
        return "deepseek-chat".equals(lower) || "deepseek-reasoner".equals(lower);
    }

    /**
     * Builds a multipart/form-data ASR request supporting both {@code DEEPSEEK_TOOLS_ASR}
     * ({@code POST /v1/tools/asr}, field {@code file}) and {@code OPENAI_AUDIO_TRANSCRIPTIONS}
     * ({@code POST /audio/transcriptions}, fields {@code model} + {@code file}).
     */
    public static HttpRequestSpec buildAsrRequest(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideAsrModel,
            byte[] wavBytes,
            String filename,
            String boundary) {
        if (wavBytes == null || wavBytes.length == 0) {
            throw new IllegalArgumentException("WAV audio bytes must not be empty");
        }
        ApiProviderPreset p = preset != null ? preset : ApiProviderPreset.defaultPreset();
        String url = resolveAsrUrl(p, overrideBaseUrl);
        if (url.isEmpty()) {
            throw new IllegalArgumentException("请先填写有效的 API Base URL");
        }
        String safeBoundary = firstNonBlank(boundary, "----BleTyperBoundary" + System.currentTimeMillis());
        String safeFilename = firstNonBlank(filename, "recording.wav");

        Map<String, String> fields = new LinkedHashMap<>();
        if (p.asrMode == ApiProviderPreset.AsrMode.OPENAI_AUDIO_TRANSCRIPTIONS) {
            String model = ApiProviderPreset.resolveEffectiveAsrModel(p, overrideAsrModel);
            if (model.isEmpty()) {
                throw new IllegalArgumentException("OpenAI 兼容 ASR 需要指定模型名");
            }
            fields.put("model", model);
        }

        byte[] body = buildMultipartBody(safeBoundary, fields, "file", safeFilename, "audio/wav", wavBytes);
        return new HttpRequestSpec("POST", url, "multipart/form-data; boundary=" + safeBoundary, body);
    }

    /**
     * Builds an OCR request supporting both {@code DEEPSEEK_TOOLS_OCR}
     * ({@code POST /v1/tools/ocr}, multipart {@code file} + {@code purpose=rich_layout_recognition})
     * and {@code OPENAI_VISION_CHAT} ({@code POST /chat/completions}, JSON with Base64 Data URL).
     */
    public static HttpRequestSpec buildOcrRequest(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideVisionModel,
            String ocrType,
            byte[] jpegBytes,
            String filename,
            String boundary) {
        if (jpegBytes == null || jpegBytes.length == 0) {
            throw new IllegalArgumentException("JPEG image bytes must not be empty");
        }
        ApiProviderPreset p = preset != null ? preset : ApiProviderPreset.defaultPreset();
        String url = resolveOcrUrl(p, overrideBaseUrl);
        if (url.isEmpty()) {
            throw new IllegalArgumentException("请先填写有效的 API Base URL");
        }

        if (p.ocrMode == ApiProviderPreset.OcrMode.DEEPSEEK_TOOLS_OCR) {
            String safeBoundary = firstNonBlank(boundary, "----BleTyperBoundary" + System.currentTimeMillis());
            String safeFilename = firstNonBlank(filename, "capture.jpg");
            Map<String, String> fields = new LinkedHashMap<>();
            fields.put("purpose", DEEPSEEK_OCR_PURPOSE);
            byte[] body = buildMultipartBody(safeBoundary, fields, "file", safeFilename, "image/jpeg", jpegBytes);
            return new HttpRequestSpec("POST", url, "multipart/form-data; boundary=" + safeBoundary, body);
        }

        String visionModel = resolveVisionModel(p, overrideVisionModel);
        String prompt = MedicalPromptBuilder.buildOcrPrompt(ocrType);
        String b64 = Base64.getEncoder().encodeToString(jpegBytes);

        Map<String, Object> textPart = new LinkedHashMap<>();
        textPart.put("type", "text");
        textPart.put("text", prompt);

        Map<String, Object> imgUrlObj = new LinkedHashMap<>();
        imgUrlObj.put("url", "data:image/jpeg;base64," + b64);

        Map<String, Object> imgPart = new LinkedHashMap<>();
        imgPart.put("type", "image_url");
        imgPart.put("image_url", imgUrlObj);

        List<Object> contentParts = new ArrayList<>();
        contentParts.add(textPart);
        contentParts.add(imgPart);

        Map<String, Object> userMsg = new LinkedHashMap<>();
        userMsg.put("role", "user");
        userMsg.put("content", contentParts);

        List<Object> messages = new ArrayList<>();
        messages.add(userMsg);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", visionModel);
        payload.put("temperature", 0.1);
        payload.put("messages", messages);

        byte[] body = SimpleJson.toJson(payload).getBytes(StandardCharsets.UTF_8);
        return new HttpRequestSpec("POST", url, "application/json; charset=utf-8", body);
    }

    /**
     * Builds a JSON request body for OpenAI-compatible {@code /chat/completions}.
     */
    public static String buildChatRequestBody(
            String model,
            String systemPrompt,
            String userPrompt,
            boolean stream,
            double temperature,
            Integer maxTokens) {
        if (model == null || model.trim().isEmpty()) {
            throw new IllegalArgumentException("Chat model must not be empty");
        }
        List<Object> messages = new ArrayList<>();
        if (systemPrompt != null && !systemPrompt.trim().isEmpty()) {
            Map<String, Object> sysMsg = new LinkedHashMap<>();
            sysMsg.put("role", "system");
            sysMsg.put("content", systemPrompt);
            messages.add(sysMsg);
        }
        Map<String, Object> usrMsg = new LinkedHashMap<>();
        usrMsg.put("role", "user");
        usrMsg.put("content", userPrompt != null ? userPrompt : "");
        messages.add(usrMsg);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model.trim());
        body.put("stream", stream);
        body.put("temperature", temperature);
        if (maxTokens != null && maxTokens > 0) {
            body.put("max_tokens", maxTokens);
        }
        body.put("messages", messages);
        return SimpleJson.toJson(body);
    }

    /**
     * Builds a provider-aware chat completion request using only the selected preset's effective
     * endpoint and chat model. This is the pure-Java dispatch seam shared by client callers/tests.
     */
    public static HttpRequestSpec buildChatRequest(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideChatModel,
            String systemPrompt,
            String userPrompt,
            boolean stream,
            double temperature,
            Integer maxTokens) {
        ApiProviderPreset p = preset != null ? preset : ApiProviderPreset.defaultPreset();
        String url = resolveChatUrl(p, overrideBaseUrl);
        if (url.isEmpty()) {
            throw new IllegalArgumentException("请先填写有效的 API Base URL");
        }
        String model = ApiProviderPreset.resolveEffectiveChatModel(p, overrideChatModel);
        if (model.isEmpty()) {
            throw new IllegalArgumentException("Chat model must not be empty");
        }
        String json = buildChatRequestBody(
                model, systemPrompt, userPrompt, stream, temperature, maxTokens);
        return new HttpRequestSpec(
                "POST", url, "application/json; charset=utf-8", json.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Builds the primary connectivity test request ({@code GET /models}).
     */
    public static HttpRequestSpec buildModelsProbeRequest(ApiProviderPreset preset, String overrideBaseUrl) {
        String url = resolveModelsUrl(preset, overrideBaseUrl);
        return new HttpRequestSpec("GET", url, "application/json", new byte[0]);
    }

    /**
     * Builds the fallback connectivity test request ({@code POST /chat/completions} with {@code max_tokens=1}).
     */
    public static HttpRequestSpec buildChatProbeRequest(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideChatModel) {
        ApiProviderPreset p = preset != null ? preset : ApiProviderPreset.defaultPreset();
        String url = resolveChatUrl(p, overrideBaseUrl);
        String model = ApiProviderPreset.resolveEffectiveChatModel(p, overrideChatModel);
        String json = buildChatRequestBody(model, null, "ping", false, 0.0, 1);
        return new HttpRequestSpec("POST", url, "application/json; charset=utf-8", json.getBytes(StandardCharsets.UTF_8));
    }

    public static byte[] buildMultipartBody(
            String boundary,
            Map<String, String> textFields,
            String fileFieldName,
            String filename,
            String fileContentType,
            byte[] fileBytes) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            if (textFields != null) {
                for (Map.Entry<String, String> entry : textFields.entrySet()) {
                    String key = entry.getKey();
                    String val = entry.getValue() != null ? entry.getValue() : "";
                    out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
                    out.write(("Content-Disposition: form-data; name=\"" + sanitizeHeaderToken(key) + "\"\r\n\r\n")
                            .getBytes(StandardCharsets.UTF_8));
                    out.write(val.getBytes(StandardCharsets.UTF_8));
                    out.write("\r\n".getBytes(StandardCharsets.UTF_8));
                }
            }
            if (fileFieldName != null && fileBytes != null) {
                out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
                out.write(("Content-Disposition: form-data; name=\"" + sanitizeHeaderToken(fileFieldName)
                        + "\"; filename=\"" + sanitizeHeaderToken(filename) + "\"\r\n").getBytes(StandardCharsets.UTF_8));
                out.write(("Content-Type: " + firstNonBlank(fileContentType, "application/octet-stream") + "\r\n\r\n")
                        .getBytes(StandardCharsets.UTF_8));
                out.write(fileBytes);
                out.write("\r\n".getBytes(StandardCharsets.UTF_8));
            }
            out.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("Failed to build multipart payload", e);
        }
        return out.toByteArray();
    }

    /**
     * Parses ASR JSON responses from both DeepSeek {@code /v1/tools/asr} ({@code text}, {@code duration_ms})
     * and OpenAI-compatible {@code /audio/transcriptions} ({@code text}, optional {@code duration}).
     */
    public static AsrResult parseAsrResponse(String responseBody) {
        if (responseBody == null || responseBody.trim().isEmpty()) {
            throw new IllegalStateException("语音识别接口返回为空");
        }
        Map<String, Object> root;
        try {
            root = SimpleJson.parseObject(responseBody);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("语音识别响应不是合法 JSON：" + e.getMessage(), e);
        }

        String text = extractTextField(root);
        if (text == null) {
            Map<String, Object> data = SimpleJson.asMap(root.get("data"));
            if (data != null) {
                text = extractTextField(data);
            }
        }
        if (text == null) {
            Map<String, Object> result = SimpleJson.asMap(root.get("result"));
            if (result != null) {
                text = extractTextField(result);
            }
        }

        if (text == null) {
            String errMsg = extractServerErrorMessageFromMap(root);
            if (!errMsg.isEmpty()) {
                throw new IllegalStateException("语音识别失败：" + errMsg);
            }
            throw new IllegalStateException("语音识别响应缺少 text 字段");
        }

        long durationMs = extractDurationMs(root);
        if (durationMs < 0) {
            Map<String, Object> data = SimpleJson.asMap(root.get("data"));
            if (data != null) {
                durationMs = extractDurationMs(data);
            }
        }

        return new AsrResult(text.trim(), durationMs, responseBody);
    }

    /**
     * Parses OCR JSON responses for both {@code DEEPSEEK_TOOLS_OCR} (supports {@code text}, {@code content},
     * {@code markdown}, {@code pages[].text|markdown|content}, {@code data.*}, {@code result.*})
     * and {@code OPENAI_VISION_CHAT} ({@code choices[0].message.content}).
     */
    public static OcrResult parseOcrResponse(ApiProviderPreset.OcrMode mode, String responseBody) {
        if (responseBody == null || responseBody.trim().isEmpty()) {
            throw new IllegalStateException("OCR 接口返回为空");
        }
        Map<String, Object> root;
        try {
            root = SimpleJson.parseObject(responseBody);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("OCR 响应不是合法 JSON：" + e.getMessage(), e);
        }

        if (mode == ApiProviderPreset.OcrMode.OPENAI_VISION_CHAT) {
            String chatText = extractChatContentFromMap(root);
            if (chatText != null && !chatText.trim().isEmpty()) {
                return new OcrResult(chatText.trim(), 1, responseBody);
            }
            String errMsg = extractServerErrorMessageFromMap(root);
            if (!errMsg.isEmpty()) {
                throw new IllegalStateException("视觉 OCR 识别失败：" + errMsg);
            }
            throw new IllegalStateException("未识别出有效文字，请拍清晰一点重试");
        }

        OcrResult direct = extractDeepSeekOcrFromMap(root, responseBody);
        if (direct != null) {
            return direct;
        }
        Map<String, Object> data = SimpleJson.asMap(root.get("data"));
        if (data != null) {
            OcrResult fromData = extractDeepSeekOcrFromMap(data, responseBody);
            if (fromData != null) {
                return fromData;
            }
        }
        Map<String, Object> result = SimpleJson.asMap(root.get("result"));
        if (result != null) {
            OcrResult fromResult = extractDeepSeekOcrFromMap(result, responseBody);
            if (fromResult != null) {
                return fromResult;
            }
        }
        String chatFallback = extractChatContentFromMap(root);
        if (chatFallback != null && !chatFallback.trim().isEmpty()) {
            return new OcrResult(chatFallback.trim(), 1, responseBody);
        }

        String errMsg = extractServerErrorMessageFromMap(root);
        if (!errMsg.isEmpty()) {
            throw new IllegalStateException("OCR 识别失败：" + errMsg);
        }
        throw new IllegalStateException("未从 OCR 响应中解析出有效文本");
    }

    public static String parseChatCompletionContent(String responseBody) {
        if (responseBody == null || responseBody.trim().isEmpty()) {
            throw new IllegalStateException("大模型返回为空");
        }
        Map<String, Object> root = SimpleJson.parseObject(responseBody);
        String content = extractChatContentFromMap(root);
        if (content != null) {
            return content;
        }
        String err = extractServerErrorMessageFromMap(root);
        if (!err.isEmpty()) {
            throw new IllegalStateException(err);
        }
        throw new IllegalStateException("大模型响应缺少有效内容");
    }

    /**
     * Parses a single SSE {@code data:} JSON chunk and returns the incremental delta text (or empty string).
     */
    public static String parseSseDelta(String dataPayload) {
        if (dataPayload == null) {
            return "";
        }
        String trimmed = dataPayload.trim();
        if (trimmed.isEmpty() || "[DONE]".equals(trimmed)) {
            return "";
        }
        try {
            Map<String, Object> root = SimpleJson.parseObject(trimmed);
            List<Object> choices = SimpleJson.asList(root.get("choices"));
            if (choices == null || choices.isEmpty()) {
                return "";
            }
            Map<String, Object> choice0 = SimpleJson.asMap(choices.get(0));
            if (choice0 == null) {
                return "";
            }
            Map<String, Object> delta = SimpleJson.asMap(choice0.get("delta"));
            if (delta != null) {
                String content = SimpleJson.getString(delta, "content");
                if (content != null) {
                    return content;
                }
            }
            Map<String, Object> msg = SimpleJson.asMap(choice0.get("message"));
            if (msg != null) {
                String content = SimpleJson.getString(msg, "content");
                if (content != null) {
                    return content;
                }
            }
        } catch (Exception ignored) {
            return "";
        }
        return "";
    }

    /**
     * Parses LLM speaker-diarization output into {@link DiarizedSegment} items.
     * Supports raw JSON array, wrapped {@code {"segments":[...]}} objects, and Markdown fenced JSON.
     * On malformed output, gracefully falls back to a single {@link DiarizedSegment.Role#UNCERTAIN}
     * segment containing {@code originalTranscript} without losing text or throwing.
     */
    public static List<DiarizedSegment> parseDiarizationResponse(String rawResponse, String originalTranscript) {
        String fallbackText = originalTranscript == null ? "" : originalTranscript.trim();
        if (rawResponse != null && !rawResponse.trim().isEmpty()) {
            String block = SimpleJson.extractJsonBlock(rawResponse);
            if (block != null) {
                try {
                    Object parsed = SimpleJson.parse(block);
                    List<Object> rawItems = null;
                    if (parsed instanceof List) {
                        rawItems = SimpleJson.asList(parsed);
                    } else if (parsed instanceof Map) {
                        Map<String, Object> map = SimpleJson.asMap(parsed);
                        rawItems = firstNonNullList(map, "segments", "items", "dialogue", "dialogues", "data", "result");
                    }
                    if (rawItems != null && !rawItems.isEmpty()) {
                        List<DiarizedSegment> out = new ArrayList<>();
                        for (Object item : rawItems) {
                            Map<String, Object> obj = SimpleJson.asMap(item);
                            if (obj == null) {
                                continue;
                            }
                            String roleStr = firstNonBlank(
                                    SimpleJson.getString(obj, "role"),
                                    SimpleJson.getString(obj, "speaker"));
                            String textStr = firstNonBlank(
                                    SimpleJson.getString(obj, "text"),
                                    SimpleJson.getString(obj, "content"),
                                    SimpleJson.getString(obj, "utterance"));
                            if (!textStr.isEmpty()) {
                                out.add(new DiarizedSegment(DiarizedSegment.Role.fromString(roleStr), textStr));
                            }
                        }
                        if (!out.isEmpty()) {
                            return Collections.unmodifiableList(out);
                        }
                    }
                } catch (Exception ignored) {
                    // Fall through to safe fallback
                }
            }
        }
        if (fallbackText.isEmpty()) {
            return Collections.emptyList();
        }
        return Collections.singletonList(new DiarizedSegment(DiarizedSegment.Role.UNCERTAIN, fallbackText));
    }

    public static String extractServerErrorMessage(String responseBody) {
        if (responseBody == null || responseBody.trim().isEmpty()) {
            return "";
        }
        try {
            Map<String, Object> map = SimpleJson.parseObject(responseBody);
            String parsed = extractServerErrorMessageFromMap(map);
            if (!parsed.isEmpty()) {
                return parsed;
            }
        } catch (Exception ignored) {
            // Raw non-JSON response
        }
        String trimmed = responseBody.trim();
        return trimmed.length() > 200 ? trimmed.substring(0, 200) + "..." : trimmed;
    }

    public static String formatHttpError(int httpCode, String responseBody) {
        String base;
        switch (httpCode) {
            case 400:
                base = "请求参数有误 (HTTP 400)";
                break;
            case 401:
                base = "API Key 无效或已过期，请检查设置 (HTTP 401)";
                break;
            case 403:
                base = "当前 API Key 无权限访问该接口或模型 (HTTP 403)";
                break;
            case 404:
                base = "接口端点或模型不可用，请检查 Base URL 与模型名 (HTTP 404)";
                break;
            case 413:
                base = "上传的音频或图片体积超出限制 (HTTP 413)";
                break;
            case 429:
                base = "请求过于频繁或账号余额不足，已触发限流 (HTTP 429)";
                break;
            case 500:
            case 502:
            case 503:
            case 504:
                base = "AI 服务商服务端异常，请稍后重试 (HTTP " + httpCode + ")";
                break;
            default:
                base = "接口请求失败 (HTTP " + httpCode + ")";
                break;
        }
        String detail = extractServerErrorMessage(responseBody);
        if (!detail.isEmpty()) {
            return base + "：" + detail;
        }
        return base;
    }

    public static String formatNetworkError(Throwable error) {
        if (error == null) {
            return "未知网络错误";
        }
        if (error instanceof SocketTimeoutException) {
            return "请求超时，请检查网络连接或稍后重试";
        }
        if (error instanceof UnknownHostException) {
            return "无法解析服务器域名，网络不可达或 Base URL 配置有误";
        }
        if (error instanceof ConnectException) {
            return "无法连接到服务器，网络不可达或服务拒绝连接";
        }
        if (error instanceof SSLException) {
            return "HTTPS 安全连接失败，请检查系统时间或网络代理";
        }
        String msg = error.getMessage();
        return (msg == null || msg.trim().isEmpty())
                ? ("网络请求异常：" + error.getClass().getSimpleName())
                : ("请求失败：" + msg.trim());
    }

    private static OcrResult extractDeepSeekOcrFromMap(Map<String, Object> map, String rawResponse) {
        if (map == null) {
            return null;
        }
        String direct = firstNonBlank(
                SimpleJson.getString(map, "markdown"),
                SimpleJson.getString(map, "text"),
                SimpleJson.getString(map, "content"));
        if (!direct.isEmpty()) {
            int pages = 1;
            List<Object> pageList = SimpleJson.asList(map.get("pages"));
            if (pageList != null && !pageList.isEmpty()) {
                pages = pageList.size();
            }
            return new OcrResult(direct, pages, rawResponse);
        }

        List<Object> pages = SimpleJson.asList(map.get("pages"));
        if (pages != null && !pages.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            int validPages = 0;
            for (Object pageObj : pages) {
                String pageText = null;
                if (pageObj instanceof String) {
                    pageText = ((String) pageObj).trim();
                } else {
                    Map<String, Object> pageMap = SimpleJson.asMap(pageObj);
                    if (pageMap != null) {
                        pageText = firstNonBlank(
                                SimpleJson.getString(pageMap, "markdown"),
                                SimpleJson.getString(pageMap, "text"),
                                SimpleJson.getString(pageMap, "content"));
                    }
                }
                if (pageText != null && !pageText.isEmpty()) {
                    if (sb.length() > 0) {
                        sb.append("\n\n");
                    }
                    sb.append(pageText);
                    validPages++;
                }
            }
            if (sb.length() > 0) {
                return new OcrResult(sb.toString(), validPages, rawResponse);
            }
        }
        return null;
    }

    private static String extractTextField(Map<String, Object> map) {
        if (map == null) {
            return null;
        }
        if (map.get("text") instanceof String) {
            return (String) map.get("text");
        }
        if (map.get("transcript") instanceof String) {
            return (String) map.get("transcript");
        }
        return null;
    }

    private static long extractDurationMs(Map<String, Object> map) {
        if (map == null) {
            return -1L;
        }
        if (map.containsKey("duration_ms") && map.get("duration_ms") != null) {
            long ms = SimpleJson.asLong(map.get("duration_ms"), -1L);
            if (ms >= 0) {
                return ms;
            }
        }
        if (map.containsKey("duration") && map.get("duration") != null) {
            double sec = SimpleJson.asDouble(map.get("duration"), -1.0);
            if (sec >= 0.0) {
                return Math.round(sec * 1000.0);
            }
        }
        return -1L;
    }

    private static String extractChatContentFromMap(Map<String, Object> root) {
        if (root == null) {
            return null;
        }
        List<Object> choices = SimpleJson.asList(root.get("choices"));
        if (choices == null || choices.isEmpty()) {
            return null;
        }
        Map<String, Object> first = SimpleJson.asMap(choices.get(0));
        if (first == null) {
            return null;
        }
        Map<String, Object> message = SimpleJson.asMap(first.get("message"));
        if (message == null) {
            return null;
        }
        Object contentObj = message.get("content");
        if (contentObj instanceof String) {
            return (String) contentObj;
        }
        if (contentObj instanceof List) {
            StringBuilder sb = new StringBuilder();
            for (Object part : SimpleJson.asList(contentObj)) {
                Map<String, Object> partMap = SimpleJson.asMap(part);
                if (partMap != null) {
                    String t = SimpleJson.getString(partMap, "text");
                    if (t != null && !t.isEmpty()) {
                        if (sb.length() > 0) sb.append('\n');
                        sb.append(t);
                    }
                }
            }
            return sb.length() > 0 ? sb.toString() : null;
        }
        return null;
    }

    private static String extractServerErrorMessageFromMap(Map<String, Object> map) {
        if (map == null) {
            return "";
        }
        Object errObj = map.get("error");
        if (errObj instanceof Map) {
            Map<String, Object> errMap = SimpleJson.asMap(errObj);
            String m = firstNonBlank(
                    SimpleJson.getString(errMap, "message"),
                    SimpleJson.getString(errMap, "msg"),
                    SimpleJson.getString(errMap, "code"));
            if (!m.isEmpty()) {
                return m;
            }
        } else if (errObj instanceof String && !((String) errObj).trim().isEmpty()) {
            return ((String) errObj).trim();
        }
        return firstNonBlank(
                SimpleJson.getString(map, "message"),
                SimpleJson.getString(map, "msg"),
                SimpleJson.getString(map, "detail"),
                SimpleJson.getString(map, "error_msg"));
    }

    private static List<Object> firstNonNullList(Map<String, Object> map, String... keys) {
        for (String key : keys) {
            List<Object> list = SimpleJson.asList(map.get(key));
            if (list != null) {
                return list;
            }
        }
        return null;
    }

    private static String sanitizeHeaderToken(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\r", "").replace("\n", "").replace("\"", "_");
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return "";
        }
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) {
                return v.trim();
            }
        }
        return "";
    }
}

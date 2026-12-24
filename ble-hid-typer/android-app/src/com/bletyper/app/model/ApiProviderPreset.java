package com.bletyper.app.model;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Provider preset contract for Chat, ASR, and OCR endpoints.
 * Index 0 is always DeepSeek Official.
 * Pure Java contract with zero Android framework dependencies.
 */
public final class ApiProviderPreset {

    public enum AsrMode {
        DEEPSEEK_TOOLS_ASR,
        OPENAI_AUDIO_TRANSCRIPTIONS
    }

    public enum OcrMode {
        DEEPSEEK_TOOLS_OCR,
        OPENAI_VISION_CHAT
    }

    public static final String ID_DEEPSEEK = "deepseek";
    public static final String ID_SILICONFLOW = "siliconflow";
    public static final String ID_ZHIPU = "zhipu";
    public static final String ID_DASHSCOPE = "dashscope";
    public static final String ID_CUSTOM = "custom";

    public final String id;
    public final String displayName;
    public final String baseUrl;
    public final String chatPath;
    public final String chatModel;
    public final AsrMode asrMode;
    public final String asrPath;
    public final String asrModel;
    public final OcrMode ocrMode;
    public final String ocrPath;
    public final String ocrModel;

    private static final List<ApiProviderPreset> PRESETS = Collections.unmodifiableList(Arrays.asList(
            new ApiProviderPreset(
                    ID_DEEPSEEK,
                    "DeepSeek 官方",
                    "https://api.deepseek.com",
                    "/v1/chat/completions",
                    "deepseek-chat",
                    AsrMode.DEEPSEEK_TOOLS_ASR,
                    "/v1/tools/asr",
                    "deepseek-asr",
                    OcrMode.DEEPSEEK_TOOLS_OCR,
                    "/v1/tools/ocr",
                    "deepseek-ocr"
            ),
            new ApiProviderPreset(
                    ID_SILICONFLOW,
                    "硅基流动 (SiliconFlow)",
                    "https://api.siliconflow.cn",
                    "/v1/chat/completions",
                    "deepseek-ai/DeepSeek-V3",
                    AsrMode.OPENAI_AUDIO_TRANSCRIPTIONS,
                    "/v1/audio/transcriptions",
                    "FunAudioLLM/SenseVoiceSmall",
                    OcrMode.OPENAI_VISION_CHAT,
                    "/v1/chat/completions",
                    "Qwen/Qwen2.5-VL-72B-Instruct"
            ),
            new ApiProviderPreset(
                    ID_ZHIPU,
                    "智谱 AI (GLM)",
                    "https://open.bigmodel.cn/api/paas/v4",
                    "/chat/completions",
                    "glm-4-plus",
                    AsrMode.OPENAI_AUDIO_TRANSCRIPTIONS,
                    "/audio/transcriptions",
                    "glm-asr",
                    OcrMode.OPENAI_VISION_CHAT,
                    "/chat/completions",
                    "glm-4v-plus"
            ),
            new ApiProviderPreset(
                    ID_DASHSCOPE,
                    "阿里云百炼 (Qwen)",
                    "https://dashscope.aliyuncs.com/compatible-mode/v1",
                    "/chat/completions",
                    "qwen-plus",
                    AsrMode.OPENAI_AUDIO_TRANSCRIPTIONS,
                    "/audio/transcriptions",
                    "paraformer-v2",
                    OcrMode.OPENAI_VISION_CHAT,
                    "/chat/completions",
                    "qwen-vl-max"
            ),
            new ApiProviderPreset(
                    ID_CUSTOM,
                    "自定义 (OpenAI 兼容)",
                    "",
                    "/v1/chat/completions",
                    "gpt-4o-mini",
                    AsrMode.OPENAI_AUDIO_TRANSCRIPTIONS,
                    "/v1/audio/transcriptions",
                    "whisper-1",
                    OcrMode.OPENAI_VISION_CHAT,
                    "/v1/chat/completions",
                    "gpt-4o-mini"
            )
    ));

    public ApiProviderPreset(
            String id,
            String displayName,
            String baseUrl,
            String chatPath,
            String chatModel,
            AsrMode asrMode,
            String asrPath,
            String asrModel,
            OcrMode ocrMode,
            String ocrPath,
            String ocrModel) {
        this.id = id != null ? id : "";
        this.displayName = displayName != null ? displayName : "";
        this.baseUrl = baseUrl != null ? baseUrl : "";
        this.chatPath = chatPath != null ? chatPath : "";
        this.chatModel = chatModel != null ? chatModel : "";
        this.asrMode = asrMode != null ? asrMode : AsrMode.OPENAI_AUDIO_TRANSCRIPTIONS;
        this.asrPath = asrPath != null ? asrPath : "";
        this.asrModel = asrModel != null ? asrModel : "";
        this.ocrMode = ocrMode != null ? ocrMode : OcrMode.OPENAI_VISION_CHAT;
        this.ocrPath = ocrPath != null ? ocrPath : "";
        this.ocrModel = ocrModel != null ? ocrModel : "";
    }

    public static List<ApiProviderPreset> presets() {
        return PRESETS;
    }

    public static ApiProviderPreset defaultPreset() {
        return PRESETS.get(0);
    }

    /**
     * Finds a preset by its {@link #id} (case-insensitive), or returns {@code null} if not found.
     */
    public static ApiProviderPreset findById(String id) {
        if (id == null || id.trim().isEmpty()) {
            return null;
        }
        String needle = id.trim();
        for (ApiProviderPreset preset : PRESETS) {
            if (preset.id.equalsIgnoreCase(needle)) {
                return preset;
            }
        }
        return null;
    }

    public static ApiProviderPreset findByIdOrDefault(String id) {
        ApiProviderPreset found = findById(id);
        return found != null ? found : defaultPreset();
    }

    public static String resolveEndpointUrl(String baseUrl, String path) {
        String cleanBase = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
        String cleanPath = path == null ? "" : path.trim();
        if (cleanPath.isEmpty()) {
            return cleanBase;
        }
        if (!cleanPath.startsWith("/")) {
            cleanPath = "/" + cleanPath;
        }
        return cleanBase + cleanPath;
    }
}

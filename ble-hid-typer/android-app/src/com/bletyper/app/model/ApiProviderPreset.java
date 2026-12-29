package com.bletyper.app.model;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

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
    public static final String UNIFIED_CAPABILITY_BADGE =
            "一把 Key 自动覆盖：语音 ASR · 高清 OCR · 病历生成";
    public static final String CUSTOM_CAPABILITY_BADGE =
            "自定义兼容端点：手动配置 Chat、ASR 与 OCR 能力";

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
    /** True for presets whose Chat, ASR, and OCR modalities share one vendor key. */
    public final boolean unifiedSingleKey;
    /** Short, non-empty description suitable for a provider picker badge. */
    public final String capabilityBadge;
    /** Only the custom preset requires an explicit endpoint rather than a vendor default. */
    public final boolean requiresCustomEndpoint;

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
        String normalizedId = this.id.trim().toLowerCase(Locale.ROOT);
        this.unifiedSingleKey = ID_DEEPSEEK.equals(normalizedId)
                || ID_SILICONFLOW.equals(normalizedId)
                || ID_ZHIPU.equals(normalizedId)
                || ID_DASHSCOPE.equals(normalizedId);
        this.capabilityBadge = unifiedSingleKey
                ? UNIFIED_CAPABILITY_BADGE
                : (ID_CUSTOM.equals(normalizedId)
                        ? CUSTOM_CAPABILITY_BADGE
                        : "兼容端点：请核对 Chat、ASR 与 OCR 模型能力");
        this.requiresCustomEndpoint = ID_CUSTOM.equals(normalizedId);
    }

    public boolean isUnifiedSingleKey() {
        return unifiedSingleKey;
    }

    public String getCapabilityBadge() {
        return capabilityBadge;
    }

    public boolean doesRequireCustomEndpoint() {
        return requiresCustomEndpoint;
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

    /** Returns the trimmed non-blank override, or the selected preset's own default. */
    public static String resolveEffectiveBaseUrl(ApiProviderPreset preset, String overrideBaseUrl) {
        return resolveEffectiveBaseUrl(preset, overrideBaseUrl, true);
    }

    /**
     * Resolves a base URL. When {@code overrideEnabled} is false, a non-blank override is ignored.
     * Custom presets never fall back to another vendor; a missing custom URL resolves to "".
     */
    public static String resolveEffectiveBaseUrl(
            ApiProviderPreset preset, String overrideBaseUrl, boolean overrideEnabled) {
        ApiProviderPreset selected = preset != null ? preset : defaultPreset();
        return effectiveValue(selected.baseUrl, overrideBaseUrl, overrideEnabled);
    }

    /** Returns the trimmed non-blank chat override, or the selected preset's own chat model. */
    public static String resolveEffectiveChatModel(ApiProviderPreset preset, String overrideChatModel) {
        return resolveEffectiveChatModel(preset, overrideChatModel, true);
    }

    public static String resolveEffectiveChatModel(
            ApiProviderPreset preset, String overrideChatModel, boolean overrideEnabled) {
        ApiProviderPreset selected = preset != null ? preset : defaultPreset();
        return effectiveValue(selected.chatModel, overrideChatModel, overrideEnabled);
    }

    /** Returns the trimmed non-blank ASR override, or the selected preset's own ASR model. */
    public static String resolveEffectiveAsrModel(ApiProviderPreset preset, String overrideAsrModel) {
        return resolveEffectiveAsrModel(preset, overrideAsrModel, true);
    }

    public static String resolveEffectiveAsrModel(
            ApiProviderPreset preset, String overrideAsrModel, boolean overrideEnabled) {
        ApiProviderPreset selected = preset != null ? preset : defaultPreset();
        return effectiveValue(selected.asrModel, overrideAsrModel, overrideEnabled);
    }

    /** Returns the trimmed non-blank OCR override, or the selected preset's own OCR model. */
    public static String resolveEffectiveOcrModel(ApiProviderPreset preset, String overrideOcrModel) {
        return resolveEffectiveOcrModel(preset, overrideOcrModel, true);
    }

    public static String resolveEffectiveOcrModel(
            ApiProviderPreset preset, String overrideOcrModel, boolean overrideEnabled) {
        ApiProviderPreset selected = preset != null ? preset : defaultPreset();
        return effectiveValue(selected.ocrModel, overrideOcrModel, overrideEnabled);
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

    private static String effectiveValue(String presetDefault, String override, boolean overrideEnabled) {
        if (overrideEnabled && override != null && !override.trim().isEmpty()) {
            return override.trim();
        }
        return presetDefault != null ? presetDefault.trim() : "";
    }
}

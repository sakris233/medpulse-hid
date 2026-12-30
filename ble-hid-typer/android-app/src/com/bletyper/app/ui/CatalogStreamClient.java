package com.bletyper.app.ui;

import com.bletyper.app.AiMedicalClient;
import com.bletyper.app.ai.AiProtocol;
import com.bletyper.app.ai.MedicalPromptBuilder;
import com.bletyper.app.model.ApiProviderPreset;
import com.bletyper.app.model.ClinicalDocCatalog;
import com.bletyper.app.model.UiStrings;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Streaming SSE helper for catalog-driven bilingual clinical record generation using
 * {@link MedicalPromptBuilder#buildPrompt(String, String, String, String, boolean)} and
 * {@link AiProtocol}, without modifying forbidden Track 1A core files.
 */
final class CatalogStreamClient {

    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 90000;

    private CatalogStreamClient() {
    }

    static void generateCatalogRecordStream(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideChatModel,
            String apiKey,
            String docTypeId,
            String lang,
            String combinedNotes,
            String historyContext,
            boolean maskPhoneAndId,
            AiMedicalClient.StreamCallback cb) {
        generateCatalogRecordStream(preset, overrideBaseUrl, overrideChatModel, apiKey,
                docTypeId, lang, combinedNotes, historyContext, maskPhoneAndId, 0L, cb);
    }

    static void generateCatalogRecordStream(
            ApiProviderPreset preset,
            String overrideBaseUrl,
            String overrideChatModel,
            String apiKey,
            String docTypeId,
            String lang,
            String combinedNotes,
            String historyContext,
            boolean maskPhoneAndId,
            long recordTimeMillis,
            AiMedicalClient.StreamCallback cb) {
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                ApiProviderPreset p = preset != null ? preset : ApiProviderPreset.defaultPreset();
                String trimmedKey = apiKey == null ? "" : apiKey.trim();
                String urlStr = AiProtocol.resolveChatUrl(p, overrideBaseUrl);
                if (urlStr.isEmpty() || !urlStr.startsWith("http")) {
                    if (cb != null) cb.onError(UiStrings.t(lang, "error_base_url"));
                    return;
                }
                if (trimmedKey.isEmpty()) {
                    if (cb != null) cb.onError(UiStrings.t(lang, "error_api_key"));
                    return;
                }
                String model = ApiProviderPreset.resolveEffectiveChatModel(p, overrideChatModel);
                if (model == null || model.trim().isEmpty()) {
                    if (cb != null) cb.onError(UiStrings.t(lang, "error_model"));
                    return;
                }

                ClinicalDocCatalog.ClinicalDocumentSpec spec = ClinicalDocCatalog.resolve(docTypeId);
                String targetId = spec != null ? spec.id : "admission_record";
                MedicalPromptBuilder.BuiltPrompt built = MedicalPromptBuilder.buildPrompt(
                        targetId, lang, combinedNotes, historyContext, maskPhoneAndId, recordTimeMillis);

                String bodyJson = AiProtocol.buildChatRequestBody(
                        model, built.systemPrompt, built.userPrompt, true, 0.25, null);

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
                        if (!trimmed.startsWith("data:")) continue;
                        String data = trimmed.substring(5).trim();
                        if ("[DONE]".equals(data)) break;
                        String delta = AiProtocol.parseSseDelta(data);
                        if (!delta.isEmpty()) {
                            full.append(delta);
                            if (cb != null) cb.onDelta(delta);
                        }
                    }
                }
                if (full.length() == 0) {
                    if (cb != null) {
                        cb.onError(UiI18n.pick(lang,
                                "模型未返回文本，请检查模型名或额度",
                                "No text returned from model. Check model name or quota."));
                    }
                } else {
                    if (cb != null) cb.onComplete(full.toString());
                }
            } catch (Exception e) {
                if (cb != null) cb.onError(AiProtocol.formatNetworkError(e));
            } finally {
                if (conn != null) conn.disconnect();
            }
        }, "AiCatalogStream").start();
    }

    private static String readSmallStream(InputStream is) {
        if (is == null) return "";
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[1024];
            int n;
            while ((n = br.read(buf)) >= 0 && sb.length() < 8192) {
                sb.append(buf, 0, Math.min(n, 8192 - sb.length()));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }
}

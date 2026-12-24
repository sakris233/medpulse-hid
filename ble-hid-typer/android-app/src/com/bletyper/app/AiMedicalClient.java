package com.bletyper.app;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Local privacy de-identification + OpenAI-compatible SSE medical record generator + Vision OCR client.
 */
public class AiMedicalClient {

    public interface StreamCallback {
        void onDelta(String chunk);
        void onComplete(String fullText);
        void onError(String message);
    }

    public interface OcrCallback {
        void onSuccess(String extractedText);
        void onError(String message);
    }

    public static String deidentify(String text) {
        if (text == null) return "";
        String out = text;
        out = out.replaceAll("(?<!\\d)1[3-9]\\d{9}(?!\\d)", "[手机号已脱敏]");
        out = out.replaceAll("(?<!\\d)\\d{17}[\\dXx](?!\\d)", "[身份证已脱敏]");
        out = out.replaceAll("(患者|姓名[:：]?)([\\u4e00-\\u9fa5]{2,4})(?=[，,。\\s男女人])", "$1XXX");
        return out;
    }

    public static String buildCustomPrompt(String templateName, String templateFormat,
                                           String genMode, String combinedNotes) {
        String safeNotes = deidentify(combinedNotes);
        String modeHint;
        if ("润色纠错".equals(genMode)) {
            modeHint = "请对以下病历草稿进行医学术语规范化润色与逻辑纠错，保持原意不编造数值，并按下方模板标题整理输出：";
        } else if ("模板填空".equals(genMode)) {
            modeHint = "请严格逐项按照下方自定义模板的结构进行填空，未提及的项目保留「待补充」或「未查」，不要增删模板标题：";
        } else {
            modeHint = "请根据医生口述、检验检查 OCR 与补充要点，按《病历书写基本规范》展开成完整流畅的医疗文书，并严格遵循下方模板段落格式，不要虚构未提供的检查数值：";
        }
        return "你是一名三级医院资深住院医师，正在书写《" + templateName + "》。\n"
                + modeHint + "\n"
                + "如提供了本患者已归档的历史病历（如入院记录或近期病程），必须保持诊断、病史时间线与诊疗口径高度一致，不得前后矛盾。\n\n"
                + "【目标模板格式】\n" + templateFormat + "\n\n"
                + "【临床素材（已脱敏）】\n" + safeNotes;
    }

    public static void generateStream(
            String baseUrl,
            String model,
            String apiKey,
            String templateName,
            String templateFormat,
            String genMode,
            String combinedNotes,
            StreamCallback cb) {
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                String cleanBase = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
                if (cleanBase.isEmpty()) { cb.onError("请先在「设置」中填写 API Base URL"); return; }
                if (apiKey == null || apiKey.trim().isEmpty()) { cb.onError("请先在「设置」中填写你的 API Key"); return; }

                URL url = new URL(cleanBase + "/chat/completions");
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(90000);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setRequestProperty("Authorization", "Bearer " + apiKey.trim());

                JSONObject body = new JSONObject();
                body.put("model", model.trim());
                body.put("stream", true);
                body.put("temperature", 0.25);
                JSONArray msgs = new JSONArray();
                JSONObject userMsg = new JSONObject();
                userMsg.put("role", "user");
                userMsg.put("content", buildCustomPrompt(templateName, templateFormat, genMode, combinedNotes));
                msgs.put(userMsg);
                body.put("messages", msgs);

                byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload);
                    os.flush();
                }

                int code = conn.getResponseCode();
                InputStream is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
                if (code < 200 || code >= 300) {
                    cb.onError("接口返回 HTTP " + code + "：" + readSmallStream(is));
                    return;
                }

                StringBuilder full = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        line = line.trim();
                        if (!line.startsWith("data:")) continue;
                        String data = line.substring(5).trim();
                        if (data.equals("[DONE]")) break;
                        try {
                            JSONObject j = new JSONObject(data);
                            JSONArray choices = j.optJSONArray("choices");
                            if (choices != null && choices.length() > 0) {
                                JSONObject delta = choices.getJSONObject(0).optJSONObject("delta");
                                if (delta != null) {
                                    String content = delta.optString("content", "");
                                    if (!content.isEmpty()) {
                                        full.append(content);
                                        cb.onDelta(content);
                                    }
                                }
                            }
                        } catch (Exception ignored) {}
                    }
                }
                if (full.length() == 0) cb.onError("模型未返回文本，请检查模型名或额度");
                else cb.onComplete(full.toString());
            } catch (Exception e) {
                cb.onError("请求失败：" + e.getMessage());
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }

    /**
     * Multimodal Vision OCR for lab reports, imaging reports, or external medical records.
     */
    public static void recognizeImageOcr(
            String baseUrl,
            String visionModel,
            String apiKey,
            String ocrType,
            byte[] jpegBytes,
            OcrCallback cb) {
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                String cleanBase = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
                if (cleanBase.isEmpty() || apiKey == null || apiKey.trim().isEmpty()) {
                    cb.onError("请先在「设置」中填写 API Key（智谱 glm-4v-flash 免费支持拍单 OCR）");
                    return;
                }
                String b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP);
                String ocrPrompt;
                if ("数值检验单".equals(ocrType)) {
                    ocrPrompt = "请精准识别这张医院化验/检验单上的所有项目名称、数值、单位及异常箭头(↑/↓)，"
                            + "自动忽略患者姓名/住院号等个人隐私，按简洁的一行医学摘要格式输出（重点突出异常项）。";
                } else if ("图文检查报告".equals(ocrType)) {
                    ocrPrompt = "请识别这张医学影像/心电图/超声等检查报告的「检查所见」与「检查提示/印象」，"
                            + "忽略患者隐私信息，输出规范简洁的辅助检查摘要。";
                } else {
                    ocrPrompt = "请识别这张外院病历或带药清单中的核心诊断、病史要点与用药名称/剂量，"
                            + "忽略患者姓名和联系方式，整理为简洁的临床要点。";
                }

                JSONArray contentArr = new JSONArray();
                JSONObject textPart = new JSONObject();
                textPart.put("type", "text");
                textPart.put("text", ocrPrompt);
                contentArr.put(textPart);

                JSONObject imgPart = new JSONObject();
                imgPart.put("type", "image_url");
                JSONObject imgUrl = new JSONObject();
                imgUrl.put("url", "data:image/jpeg;base64," + b64);
                imgPart.put("image_url", imgUrl);
                contentArr.put(imgPart);

                JSONObject userMsg = new JSONObject();
                userMsg.put("role", "user");
                userMsg.put("content", contentArr);

                JSONObject body = new JSONObject();
                body.put("model", visionModel.trim());
                body.put("temperature", 0.1);
                body.put("messages", new JSONArray().put(userMsg));

                URL url = new URL(cleanBase + "/chat/completions");
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(60000);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setRequestProperty("Authorization", "Bearer " + apiKey.trim());

                byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload);
                    os.flush();
                }

                int code = conn.getResponseCode();
                InputStream is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
                String resp = readSmallStream(is);
                if (code < 200 || code >= 300) {
                    cb.onError("OCR 返回 HTTP " + code + "：" + resp);
                    return;
                }
                JSONObject j = new JSONObject(resp);
                String text = j.getJSONArray("choices").getJSONObject(0)
                        .getJSONObject("message").optString("content", "").trim();
                if (text.isEmpty()) cb.onError("未识别出有效文字，请拍清晰一点重试");
                else cb.onSuccess("【" + ocrType + "】" + text);
            } catch (Exception e) {
                cb.onError("OCR 识别失败：" + e.getMessage());
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }

    /**
     * Extract reusable structured medical record template headings from sample text using LLM.
     */
    public static void extractTemplateFromText(
            String baseUrl,
            String model,
            String apiKey,
            String sampleText,
            OcrCallback cb) {
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                String cleanBase = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
                if (cleanBase.isEmpty() || apiKey == null || apiKey.trim().isEmpty()) {
                    cb.onError("请先在「设置」中填写 API Key");
                    return;
                }
                String safeSample = deidentify(sampleText);
                String prompt = "请分析下面这份病历范文或表单文字，剔除所有具体患者内容，只提取可复用的标准病历段落标题。\n"
                        + "要求：每行只输出一个带中文方括号的标题，例如：\n【主诉】\n【现病史】\n【既往史】\n"
                        + "不要输出编号、不要输出解释、不要保留患者具体病情。\n\n原文如下：\n" + safeSample;

                JSONObject body = new JSONObject();
                body.put("model", model.trim());
                body.put("temperature", 0.1);
                body.put("messages", new JSONArray().put(
                        new JSONObject().put("role", "user").put("content", prompt)));

                URL url = new URL(cleanBase + "/chat/completions");
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(60000);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setRequestProperty("Authorization", "Bearer " + apiKey.trim());

                byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
                try (OutputStream os = conn.getOutputStream()) { os.write(payload); os.flush(); }

                int code = conn.getResponseCode();
                InputStream is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
                String resp = readSmallStream(is);
                if (code < 200 || code >= 300) {
                    cb.onError("提取失败 HTTP " + code + "：" + resp);
                    return;
                }
                JSONObject j = new JSONObject(resp);
                String text = j.getJSONArray("choices").getJSONObject(0)
                        .getJSONObject("message").optString("content", "").trim();
                if (text.isEmpty()) cb.onError("未能提取出模板结构");
                else cb.onSuccess(text);
            } catch (Exception e) {
                cb.onError("AI 提取模板失败：" + e.getMessage());
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }

    /**
     * Extract reusable medical record template headings directly from a photographed paper/screen form.
     */
    public static void extractTemplateFromImage(
            String baseUrl,
            String visionModel,
            String apiKey,
            byte[] jpegBytes,
            OcrCallback cb) {
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                String cleanBase = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
                if (cleanBase.isEmpty() || apiKey == null || apiKey.trim().isEmpty()) {
                    cb.onError("请先在「设置」中填写 API Key（推荐智谱 glm-4v-flash 免费）");
                    return;
                }
                String b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP);
                String prompt = "这是一张医院病历表单或病历模板图片。请识别图片中的病历栏目/段落标题，"
                        + "剔除任何患者个人隐私和具体病情内容，每行输出一个带【】的标题（例如【主诉】\\n【现病史】），不要输出其他解释。";

                JSONArray contentArr = new JSONArray();
                contentArr.put(new JSONObject().put("type", "text").put("text", prompt));
                contentArr.put(new JSONObject().put("type", "image_url")
                        .put("image_url", new JSONObject().put("url", "data:image/jpeg;base64," + b64)));

                JSONObject body = new JSONObject();
                body.put("model", visionModel.trim());
                body.put("temperature", 0.1);
                body.put("messages", new JSONArray().put(
                        new JSONObject().put("role", "user").put("content", contentArr)));

                URL url = new URL(cleanBase + "/chat/completions");
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(60000);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setRequestProperty("Authorization", "Bearer " + apiKey.trim());

                byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
                try (OutputStream os = conn.getOutputStream()) { os.write(payload); os.flush(); }

                int code = conn.getResponseCode();
                InputStream is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
                String resp = readSmallStream(is);
                if (code < 200 || code >= 300) {
                    cb.onError("识图失败 HTTP " + code + "：" + resp);
                    return;
                }
                JSONObject j = new JSONObject(resp);
                String text = j.getJSONArray("choices").getJSONObject(0)
                        .getJSONObject("message").optString("content", "").trim();
                if (text.isEmpty()) cb.onError("未识别出模板栏目");
                else cb.onSuccess(text);
            } catch (Exception e) {
                cb.onError("拍照提取模板失败：" + e.getMessage());
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }

    private static String readSmallStream(InputStream is) {
        if (is == null) return "";
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null && sb.length() < 4000) sb.append(line);
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }
}

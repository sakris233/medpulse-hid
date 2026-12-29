package com.bletyper.app;

import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;

import com.bletyper.app.store.TemplateCatalogLogic;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPInputStream;

/**
 * Offline clinical templates, disease KB, and 20,031-drug sharded package-insert repository.
 *
 * Uses independent per-dataset state machines and immutable snapshots so UI reads never block
 * or race with background loading, and any failure surfaces a clear Chinese reason with retry.
 */
public class OfflineDataRepo {

    private static final String TAG = "OfflineDataRepo";

    public static final String ASSET_FANWEN = "kb/fanwen.json";
    public static final String ASSET_DISEASE_KB = "kb/disease_kb.json";
    public static final String ASSET_DRUG_INDEX = "drugdb/drug-index.json";

    public enum LoadState {
        IDLE,
        LOADING,
        READY,
        FAILED
    }

    public static class TemplateItem {
        public final String id;
        public final String category;
        public final String title;
        public final String content;
        /** Legacy display field retained for MainActivity. */
        public final String text;

        public TemplateItem(String category, String title, String text) {
            this("builtin:" + category + ":" + title, category, title, text);
        }

        public TemplateItem(String id, String category, String title, String content) {
            this.id = id;
            this.category = category;
            this.title = title;
            this.content = content != null ? content : "";
            this.text = this.content;
        }

        public String getId() {
            return id;
        }

        public String getContent() {
            return content;
        }
    }

    public static class DiseaseItem {
        public final String department;
        public final String westernName;
        public final String tcmSummary;
        public final String detailText;
        public final String searchKey;

        public DiseaseItem(String department, String westernName, String tcmSummary, String detailText) {
            this.department = department;
            this.westernName = westernName;
            this.tcmSummary = tcmSummary;
            this.detailText = detailText;
            this.searchKey = (department + " " + westernName + " " + tcmSummary).toLowerCase(Locale.ROOT);
        }
    }

    public static class DrugSummary {
        public final String id;
        public final String name;
        public final String type;
        public final String pinyin;
        public final String brief;
        public final String searchKey;

        public DrugSummary(String id, String name, String type, String pinyin, String brief) {
            this.id = id;
            this.name = name;
            this.type = type;
            this.pinyin = pinyin;
            this.brief = brief;
            this.searchKey = (name + " " + pinyin + " " + brief).toLowerCase(Locale.ROOT);
        }
    }

    public static class DrugDetail {
        public final String name;
        public final String type;
        public final String fullText;
        public final String dosageText;

        public DrugDetail(String name, String type, String fullText, String dosageText) {
            this.name = name;
            this.type = type;
            this.fullText = fullText;
            this.dosageText = dosageText;
        }
    }

    private final AssetManager assets;

    private final Object fanwenLock = new Object();
    private final Object diseaseLock = new Object();
    private final Object drugLock = new Object();
    private final LinkedHashMap<Integer, JSONObject> shardCache = new LinkedHashMap<>(4, 0.75f, true);

    private volatile Map<String, List<TemplateItem>> fanwenSnapshot = Collections.emptyMap();
    private volatile List<DiseaseItem> diseaseSnapshot = Collections.emptyList();
    private volatile int diseaseDepartmentCount = 0;
    private volatile List<DrugSummary> drugSnapshot = Collections.emptyList();

    private volatile LoadState fanwenState = LoadState.IDLE;
    private volatile LoadState diseaseState = LoadState.IDLE;
    private volatile LoadState drugState = LoadState.IDLE;

    private volatile String fanwenError = "";
    private volatile String diseaseError = "";
    private volatile String drugError = "";

    private final AtomicBoolean preloadRunning = new AtomicBoolean(false);
    private volatile Runnable stateChangedListener;

    public OfflineDataRepo(Context ctx) {
        Context appCtx = ctx.getApplicationContext();
        this.assets = (appCtx != null ? appCtx : ctx).getAssets();
    }

    public void setOnStateChangedListener(Runnable listener) {
        this.stateChangedListener = listener;
    }

    private void notifyStateChanged() {
        Runnable listener = this.stateChangedListener;
        if (listener != null) {
            listener.run();
        }
    }

    public LoadState getFanwenState() {
        return fanwenState;
    }

    public String getFanwenError() {
        return fanwenError;
    }

    public LoadState getDiseaseState() {
        return diseaseState;
    }

    public String getDiseaseError() {
        return diseaseError;
    }

    public int getDiseaseDepartmentCount() {
        return diseaseDepartmentCount;
    }

    public LoadState getDrugState() {
        return drugState;
    }

    public String getDrugError() {
        return drugError;
    }

    public boolean hasIdleDatasets() {
        return fanwenState == LoadState.IDLE
                || diseaseState == LoadState.IDLE
                || drugState == LoadState.IDLE;
    }

    private static String stripBom(String text) {
        if (text != null && !text.isEmpty() && text.charAt(0) == '\uFEFF') {
            return text.substring(1);
        }
        return text != null ? text : "";
    }

    private String readAssetText(String path) throws IOException {
        try (InputStream is = assets.open(path);
             BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[8192];
            int n;
            while ((n = br.read(buf)) >= 0) {
                sb.append(buf, 0, n);
            }
            return stripBom(sb.toString());
        }
    }

    private static String formatLoadError(String datasetLabel, String assetPath, Exception e) {
        if (e instanceof FileNotFoundException) {
            return "未找到离线资源文件（" + assetPath + "），请确认安装包完整后重试。";
        }
        String detail = e.getMessage();
        if (detail == null || detail.trim().isEmpty()) {
            detail = e.getClass().getSimpleName();
        } else if (detail.length() > 120) {
            detail = detail.substring(0, 120) + "...";
        }
        if (e instanceof JSONException || e instanceof IllegalArgumentException) {
            return datasetLabel + "数据解析失败：" + detail;
        }
        if (e instanceof IOException) {
            return datasetLabel + "读取失败：" + detail;
        }
        return datasetLabel + "加载异常：" + detail;
    }

    public void ensureFanwenLoaded() {
        ensureFanwenLoaded(false);
    }

    public void ensureFanwenLoaded(boolean forceRetry) {
        if (fanwenState == LoadState.READY) return;
        if (!forceRetry && fanwenState == LoadState.FAILED) return;
        synchronized (fanwenLock) {
            if (fanwenState == LoadState.READY) return;
            if (!forceRetry && fanwenState == LoadState.FAILED) return;
            fanwenState = LoadState.LOADING;
            fanwenError = "";
            notifyStateChanged();
            try {
                TemplateCatalogLogic catalog = new TemplateCatalogLogic();
                catalog.loadBuiltInJson(readAssetText(ASSET_FANWEN));
                Map<String, List<TemplateItem>> loadedMap = new LinkedHashMap<>();
                for (String cat : catalog.getBuiltInCategories()) {
                    List<TemplateItem> list = new ArrayList<>();
                    for (TemplateCatalogLogic.BuiltInTemplate item : catalog.getBuiltInTemplates(cat)) {
                        list.add(new TemplateItem(item.id, item.category, item.title, item.content));
                    }
                    if (!list.isEmpty()) {
                        loadedMap.put(cat, Collections.unmodifiableList(list));
                    }
                }
                if (loadedMap.isEmpty()) {
                    throw new IllegalStateException("内置范文数据为空");
                }
                fanwenSnapshot = Collections.unmodifiableMap(loadedMap);
                fanwenError = "";
                fanwenState = LoadState.READY;
            } catch (Exception e) {
                Log.e(TAG, "Failed to load " + ASSET_FANWEN, e);
                fanwenError = formatLoadError("内置范文库", ASSET_FANWEN, e);
                fanwenState = LoadState.FAILED;
            }
            notifyStateChanged();
        }
    }

    public void ensureDiseaseLoaded() {
        ensureDiseaseLoaded(false);
    }

    public void ensureDiseaseLoaded(boolean forceRetry) {
        if (diseaseState == LoadState.READY) return;
        if (!forceRetry && diseaseState == LoadState.FAILED) return;
        synchronized (diseaseLock) {
            if (diseaseState == LoadState.READY) return;
            if (!forceRetry && diseaseState == LoadState.FAILED) return;
            diseaseState = LoadState.LOADING;
            diseaseError = "";
            notifyStateChanged();
            try {
                JSONObject dkb = new JSONObject(readAssetText(ASSET_DISEASE_KB));
                JSONArray deps = dkb.optJSONArray("departments");
                List<DiseaseItem> loadedDiseases = new ArrayList<>();
                int depCount = 0;
                if (deps != null) {
                    for (int i = 0; i < deps.length(); i++) {
                        JSONObject dep = deps.optJSONObject(i);
                        if (dep == null) continue;
                        String depName = dep.optString("name", "");
                        JSONArray disArr = dep.optJSONArray("diseases");
                        if (disArr == null) continue;
                        depCount++;
                        for (int j = 0; j < disArr.length(); j++) {
                            JSONObject dis = disArr.optJSONObject(j);
                            if (dis == null) continue;
                            String wm = dis.optString("wm", "");
                            String comp = dis.optString("completeness", "");
                            JSONArray tcmArr = dis.optJSONArray("tcm");
                            StringBuilder tcmNames = new StringBuilder();
                            StringBuilder detail = new StringBuilder();
                            detail.append("【科室】").append(depName).append("\n");
                            detail.append("【西医诊断】").append(wm).append("\n");
                            if (!comp.isEmpty()) {
                                detail.append("【临床参考】").append(comp).append("\n");
                            }
                            if (tcmArr != null && tcmArr.length() > 0) {
                                for (int k = 0; k < tcmArr.length(); k++) {
                                    JSONObject t = tcmArr.optJSONObject(k);
                                    if (t == null) continue;
                                    String tn = t.optString("name", "");
                                    if (tcmNames.length() > 0) tcmNames.append(" / ");
                                    tcmNames.append(tn);
                                    detail.append("\n【中医病名】").append(tn).append("\n常见证型：");
                                    JSONArray syns = t.optJSONArray("syndromes");
                                    if (syns != null) {
                                        for (int s = 0; s < syns.length(); s++) {
                                            if (s > 0) detail.append("、");
                                            detail.append(syns.optString(s, ""));
                                        }
                                    }
                                }
                            }
                            String tcmSum = tcmNames.length() > 0 ? tcmNames.toString() : "西医病种";
                            loadedDiseases.add(new DiseaseItem(depName, wm, tcmSum, detail.toString()));
                        }
                    }
                }
                if (loadedDiseases.isEmpty()) {
                    throw new IllegalStateException("病种知识库数据为空");
                }
                diseaseDepartmentCount = depCount;
                diseaseSnapshot = Collections.unmodifiableList(loadedDiseases);
                diseaseError = "";
                diseaseState = LoadState.READY;
            } catch (Exception e) {
                Log.e(TAG, "Failed to load " + ASSET_DISEASE_KB, e);
                diseaseError = formatLoadError("病种知识库", ASSET_DISEASE_KB, e);
                diseaseState = LoadState.FAILED;
            }
            notifyStateChanged();
        }
    }

    public void ensureKbLoaded() {
        ensureFanwenLoaded(false);
        ensureDiseaseLoaded(false);
    }

    public void ensureDrugIndexLoaded() {
        ensureDrugIndexLoaded(false);
    }

    public void ensureDrugIndexLoaded(boolean forceRetry) {
        if (drugState == LoadState.READY) return;
        if (!forceRetry && drugState == LoadState.FAILED) return;
        synchronized (drugLock) {
            if (drugState == LoadState.READY) return;
            if (!forceRetry && drugState == LoadState.FAILED) return;
            drugState = LoadState.LOADING;
            drugError = "";
            notifyStateChanged();
            try {
                JSONArray arr = new JSONArray(readAssetText(ASSET_DRUG_INDEX));
                List<DrugSummary> loadedDrugs = new ArrayList<>(arr.length());
                for (int i = 0; i < arr.length(); i++) {
                    JSONArray row = arr.optJSONArray(i);
                    if (row == null || row.length() < 5) continue;
                    loadedDrugs.add(new DrugSummary(
                            row.optString(0, ""),
                            row.optString(1, ""),
                            row.optString(2, ""),
                            row.optString(3, ""),
                            row.optString(4, "")
                    ));
                }
                if (loadedDrugs.isEmpty()) {
                    throw new IllegalStateException("离线药品索引数据为空");
                }
                drugSnapshot = Collections.unmodifiableList(loadedDrugs);
                drugError = "";
                drugState = LoadState.READY;
            } catch (Exception e) {
                Log.e(TAG, "Failed to load " + ASSET_DRUG_INDEX, e);
                drugError = formatLoadError("离线药品库", ASSET_DRUG_INDEX, e);
                drugState = LoadState.FAILED;
            }
            notifyStateChanged();
        }
    }

    /**
     * Triggers background loading of all idle (and optionally failed) datasets without blocking UI.
     * Datasets load from smallest to largest (fanwen -> diseases -> drugs) so UI populates quickly.
     */
    public void preloadAsync(boolean retryFailed) {
        if (!retryFailed && !hasIdleDatasets()) return;
        if (!preloadRunning.compareAndSet(false, true)) return;
        new Thread(() -> {
            try {
                ensureFanwenLoaded(retryFailed);
                ensureDiseaseLoaded(retryFailed);
                ensureDrugIndexLoaded(retryFailed);
            } finally {
                preloadRunning.set(false);
            }
        }, "OfflineRepoInit").start();
    }

    public void retryFanwenAsync(Runnable onComplete) {
        if (fanwenState == LoadState.LOADING) return;
        new Thread(() -> {
            ensureFanwenLoaded(true);
            if (onComplete != null) onComplete.run();
        }, "RetryFanwenLoad").start();
    }

    public void retryDiseasesAsync(Runnable onComplete) {
        if (diseaseState == LoadState.LOADING) return;
        new Thread(() -> {
            ensureDiseaseLoaded(true);
            if (onComplete != null) onComplete.run();
        }, "RetryDiseaseLoad").start();
    }

    public void retryDrugsAsync(Runnable onComplete) {
        if (drugState == LoadState.LOADING) return;
        new Thread(() -> {
            ensureDrugIndexLoaded(true);
            if (onComplete != null) onComplete.run();
        }, "RetryDrugLoad").start();
    }

    public List<String> getTemplateCategories() {
        return new ArrayList<>(fanwenSnapshot.keySet());
    }

    public List<TemplateItem> getTemplates(String category) {
        List<TemplateItem> list = fanwenSnapshot.get(category);
        return list != null ? list : Collections.emptyList();
    }

    /** Returns the zero-based built-in model essay in a category, or null when out of range. */
    public TemplateItem getTemplate(String category, int index) {
        List<TemplateItem> list = fanwenSnapshot.get(category);
        if (list == null || index < 0 || index >= list.size()) return null;
        return list.get(index);
    }

    public TemplateItem getTemplateByCategoryAndIndex(String category, int index) {
        return getTemplate(category, index);
    }

    public TemplateItem getTemplateById(String id) {
        if (id == null) return null;
        for (List<TemplateItem> list : fanwenSnapshot.values()) {
            for (TemplateItem item : list) {
                if (id.equals(item.id)) return item;
            }
        }
        return null;
    }

    public List<TemplateItem> getAllTemplates() {
        List<TemplateItem> all = new ArrayList<>();
        for (List<TemplateItem> list : fanwenSnapshot.values()) all.addAll(list);
        return all;
    }

    public int getTemplateCategoryCount() {
        return fanwenSnapshot.size();
    }

    public int getTemplateCount() {
        int count = 0;
        for (List<TemplateItem> list : fanwenSnapshot.values()) {
            count += list.size();
        }
        return count;
    }

    public int getDiseaseCount() {
        return diseaseSnapshot.size();
    }

    public List<DiseaseItem> searchDiseases(String query, int limit) {
        List<DiseaseItem> current = diseaseSnapshot;
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<DiseaseItem> out = new ArrayList<>();
        for (DiseaseItem d : current) {
            if (q.isEmpty() || d.searchKey.contains(q)) {
                out.add(d);
                if (out.size() >= limit) break;
            }
        }
        return out;
    }

    public int getDrugCount() {
        return drugSnapshot.size();
    }

    public List<DrugSummary> searchDrugs(String query, int limit) {
        List<DrugSummary> current = drugSnapshot;
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<DrugSummary> out = new ArrayList<>();
        if (q.isEmpty()) {
            for (int i = 0; i < Math.min(limit, current.size()); i++) {
                out.add(current.get(i));
            }
            return out;
        }
        // Prioritize exact/prefix name or pinyin matches first
        for (DrugSummary dr : current) {
            if (dr.name.toLowerCase(Locale.ROOT).contains(q) || dr.pinyin.toLowerCase(Locale.ROOT).startsWith(q)) {
                out.add(dr);
                if (out.size() >= limit) return out;
            }
        }
        for (DrugSummary dr : current) {
            if (dr.searchKey.contains(q) && !out.contains(dr)) {
                out.add(dr);
                if (out.size() >= limit) break;
            }
        }
        return out;
    }

    public DrugDetail loadDrugDetail(DrugSummary summary) {
        int shardIdx = 0;
        try {
            shardIdx = Math.abs(Integer.parseInt(summary.id)) % 20;
        } catch (Exception ignored) {}

        JSONObject shard;
        synchronized (shardCache) {
            shard = shardCache.get(shardIdx);
        }
        if (shard == null) {
            String fileName = String.format(Locale.US, "drugdb/drug-detail-%02d.json.gz", shardIdx);
            try (InputStream is = assets.open(fileName);
                 GZIPInputStream gis = new GZIPInputStream(is);
                 BufferedReader br = new BufferedReader(new InputStreamReader(gis, StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                char[] buf = new char[8192];
                int n;
                while ((n = br.read(buf)) >= 0) sb.append(buf, 0, n);
                shard = new JSONObject(stripBom(sb.toString()));
                synchronized (shardCache) {
                    if (shardCache.size() >= 2) {
                        Integer oldest = shardCache.keySet().iterator().next();
                        shardCache.remove(oldest);
                    }
                    shardCache.put(shardIdx, shard);
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to load drug detail shard " + fileName, e);
                return new DrugDetail(summary.name, summary.type, summary.brief, summary.name + "：" + summary.brief);
            }
        }

        JSONObject item = shard.optJSONObject(summary.id);
        if (item == null) {
            return new DrugDetail(summary.name, summary.type, summary.brief, summary.name + "：" + summary.brief);
        }
        String name = item.optString("n", summary.name);
        String type = item.optString("t", summary.type);
        JSONObject sections = item.optJSONObject("s");
        StringBuilder full = new StringBuilder();
        String dosage = "";
        if (sections != null) {
            Iterator<String> it = sections.keys();
            while (it.hasNext()) {
                String k = it.next();
                String v = sections.optString(k, "").trim();
                if (v.isEmpty()) continue;
                full.append("【").append(k).append("】\n").append(v).append("\n\n");
                if ("用法用量".equals(k)) {
                    dosage = name + " 用法用量：" + v;
                }
            }
        }
        if (full.length() == 0) full.append(summary.brief);
        if (dosage.isEmpty()) dosage = name + "：" + summary.brief;
        return new DrugDetail(name, type, full.toString().trim(), dosage);
    }
}

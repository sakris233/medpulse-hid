package com.bletyper.app;

import android.content.Context;
import android.content.res.AssetManager;

import com.bletyper.app.store.TemplateCatalogLogic;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Offline clinical templates, disease KB, and 19,900-drug sharded package-insert repository.
 */
public class OfflineDataRepo {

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
    private final Map<String, List<TemplateItem>> fanwenMap = new LinkedHashMap<>();
    private final TemplateCatalogLogic templateCatalog = new TemplateCatalogLogic();
    private final List<DiseaseItem> diseases = new ArrayList<>();
    private final List<DrugSummary> drugs = new ArrayList<>();
    private final LinkedHashMap<Integer, JSONObject> shardCache = new LinkedHashMap<>(4, 0.75f, true);

    private volatile boolean kbLoaded = false;
    private volatile boolean drugLoaded = false;

    public OfflineDataRepo(Context ctx) {
        this.assets = ctx.getAssets();
    }

    private String readAssetText(String path) throws Exception {
        try (InputStream is = assets.open(path);
             BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[8192];
            int n;
            while ((n = br.read(buf)) >= 0) {
                sb.append(buf, 0, n);
            }
            if (sb.length() > 0 && sb.charAt(0) == '\uFEFF') {
                return sb.substring(1);
            }
            return sb.toString();
        }
    }

    public synchronized void ensureKbLoaded() {
        if (kbLoaded) return;
        try {
            // 1. Load every built-in category through the pure Java template catalog.
            fanwenMap.clear();
            templateCatalog.loadBuiltInJson(readAssetText("kb/fanwen.json"));
            for (String cat : templateCatalog.getBuiltInCategories()) {
                List<TemplateItem> list = new ArrayList<>();
                for (TemplateCatalogLogic.BuiltInTemplate item
                        : templateCatalog.getBuiltInTemplates(cat)) {
                    list.add(new TemplateItem(item.id, item.category, item.title, item.content));
                }
                fanwenMap.put(cat, list);
            }
        } catch (Exception ignored) {}

        try {
            // 2. Load disease_kb.json
            JSONObject dkb = new JSONObject(readAssetText("kb/disease_kb.json"));
            JSONArray deps = dkb.optJSONArray("departments");
            if (deps != null) {
                for (int i = 0; i < deps.length(); i++) {
                    JSONObject dep = deps.optJSONObject(i);
                    if (dep == null) continue;
                    String depName = dep.optString("name", "");
                    JSONArray disArr = dep.optJSONArray("diseases");
                    if (disArr == null) continue;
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
                        diseases.add(new DiseaseItem(depName, wm, tcmSum, detail.toString()));
                    }
                }
            }
        } catch (Exception ignored) {}
        kbLoaded = true;
    }

    public synchronized void ensureDrugIndexLoaded() {
        if (drugLoaded) return;
        try {
            JSONArray arr = new JSONArray(readAssetText("drugdb/drug-index.json"));
            for (int i = 0; i < arr.length(); i++) {
                JSONArray row = arr.optJSONArray(i);
                if (row == null || row.length() < 5) continue;
                drugs.add(new DrugSummary(
                        row.optString(0, ""),
                        row.optString(1, ""),
                        row.optString(2, ""),
                        row.optString(3, ""),
                        row.optString(4, "")
                ));
            }
        } catch (Exception ignored) {}
        drugLoaded = true;
    }

    public List<String> getTemplateCategories() {
        ensureKbLoaded();
        return new ArrayList<>(fanwenMap.keySet());
    }

    public List<TemplateItem> getTemplates(String category) {
        ensureKbLoaded();
        List<TemplateItem> list = fanwenMap.get(category);
        return list != null ? list : new ArrayList<>();
    }

    /** Returns the zero-based built-in model essay in a category, or null when out of range. */
    public TemplateItem getTemplate(String category, int index) {
        ensureKbLoaded();
        List<TemplateItem> list = fanwenMap.get(category);
        if (list == null || index < 0 || index >= list.size()) return null;
        return list.get(index);
    }

    public TemplateItem getTemplateByCategoryAndIndex(String category, int index) {
        return getTemplate(category, index);
    }

    public TemplateItem getTemplateById(String id) {
        ensureKbLoaded();
        if (id == null) return null;
        for (List<TemplateItem> list : fanwenMap.values()) {
            for (TemplateItem item : list) {
                if (id.equals(item.id)) return item;
            }
        }
        return null;
    }

    public List<TemplateItem> getAllTemplates() {
        ensureKbLoaded();
        List<TemplateItem> all = new ArrayList<>();
        for (List<TemplateItem> list : fanwenMap.values()) all.addAll(list);
        return all;
    }

    public int getTemplateCategoryCount() {
        return getTemplateCategories().size();
    }

    public int getTemplateCount() {
        return getAllTemplates().size();
    }

    public int getDiseaseCount() {
        return diseases.size();
    }

    public List<DiseaseItem> searchDiseases(String query, int limit) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<DiseaseItem> out = new ArrayList<>();
        for (DiseaseItem d : diseases) {
            if (q.isEmpty() || d.searchKey.contains(q)) {
                out.add(d);
                if (out.size() >= limit) break;
            }
        }
        return out;
    }

    public int getDrugCount() {
        return drugs.size();
    }

    public List<DrugSummary> searchDrugs(String query, int limit) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<DrugSummary> out = new ArrayList<>();
        if (q.isEmpty()) {
            for (int i = 0; i < Math.min(limit, drugs.size()); i++) {
                out.add(drugs.get(i));
            }
            return out;
        }
        // Prioritize exact/prefix name or pinyin matches first
        for (DrugSummary dr : drugs) {
            if (dr.name.toLowerCase(Locale.ROOT).contains(q) || dr.pinyin.toLowerCase(Locale.ROOT).startsWith(q)) {
                out.add(dr);
                if (out.size() >= limit) return out;
            }
        }
        for (DrugSummary dr : drugs) {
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
                shard = new JSONObject(sb.toString());
                synchronized (shardCache) {
                    if (shardCache.size() >= 2) {
                        Integer oldest = shardCache.keySet().iterator().next();
                        shardCache.remove(oldest);
                    }
                    shardCache.put(shardIdx, shard);
                }
            } catch (Exception e) {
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

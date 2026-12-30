package com.bletyper.app.ui;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.bletyper.app.AiMedicalClient;
import com.bletyper.app.OfflineDataRepo;
import com.bletyper.app.PatientStore;

import java.util.List;

/**
 * Tab 3: Clinical Reference Library.
 * 4 sections: 药品库 (20,031 drugs) / 范文库 (5 categories x 6 essays = 30 all selectable)
 * / 病种库 (23 depts, 1,178 diseases) / 自定义模板 (full create/edit/delete + AI/photo extract).
 */
public final class LibraryTabView {

    public static final int SEC_DRUGS = 0;
    public static final int SEC_FANWEN = 1;
    public static final int SEC_DISEASES = 2;
    public static final int SEC_CUSTOM_TPL = 3;

    private final Context context;
    private final AppCoordinator coordinator;
    private final UiTheme theme;

    private final LinearLayout rootView;
    private LinearLayout segBar;
    private final TextView[] segTabs = new TextView[4];
    private final View[] secPanes = new View[4];

    // Drugs
    private EditText etDrugSearch;
    private TextView tvDrugStat;
    private LinearLayout drugListContainer;

    // Built-in Fanwen (30 essays across 5 categories)
    private LinearLayout fanwenCatRow;
    private TextView tvFanwenStat;
    private LinearLayout fanwenListContainer;
    private String selectedFanwenCategory = "";

    // Diseases
    private EditText etDiseaseSearch;
    private TextView tvDiseaseStat;
    private LinearLayout diseaseListContainer;

    // Custom Templates
    private TextView tvCustomTplHint;
    private Button btnNewCustomTpl;
    private LinearLayout customTplContainer;

    private int activeSection = SEC_DRUGS;

    public LibraryTabView(Context context, AppCoordinator coordinator) {
        this.context = context;
        this.coordinator = coordinator;
        this.theme = coordinator.getUiTheme();
        this.rootView = buildView();
    }

    public View getView() {
        return rootView;
    }

    public void setSection(int sectionIndex) {
        if (sectionIndex < 0 || sectionIndex >= 4) return;
        this.activeSection = sectionIndex;
        updateSectionUi();
        refreshActiveSection();
    }

    private void refreshActiveSection() {
        OfflineDataRepo repo = coordinator.getRepo();
        if (repo != null && repo.hasIdleDatasets()) {
            repo.preloadAsync(false);
        }
        if (activeSection == SEC_DRUGS) {
            renderDrugs(etDrugSearch != null ? etDrugSearch.getText().toString() : "");
        } else if (activeSection == SEC_FANWEN) {
            renderFanwen();
        } else if (activeSection == SEC_DISEASES) {
            renderDiseases(etDiseaseSearch != null ? etDiseaseSearch.getText().toString() : "");
        } else if (activeSection == SEC_CUSTOM_TPL) {
            renderCustomTemplates();
        }
    }

    private LinearLayout buildStatusMessageCard(String title, String message, boolean isError, Runnable onRetry) {
        LinearLayout card = theme.makeCard();
        card.setPadding(theme.dp(16), theme.dp(16), theme.dp(16), theme.dp(16));

        TextView tvTitle = theme.makeSectionTitle(title);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvTitle.setTextColor(isError ? UiTheme.COLOR_RED_TEXT : UiTheme.COLOR_TEXT_PRIMARY);
        card.addView(tvTitle);

        TextView tvMsg = theme.makeSecondaryLabel(message);
        tvMsg.setPadding(0, theme.dp(6), 0, onRetry != null ? theme.dp(12) : 0);
        card.addView(tvMsg);

        if (onRetry != null) {
            String lang = coordinator.getAppLanguage();
            LinearLayout btnRow = new LinearLayout(context);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            btnRow.setGravity(Gravity.START);
            Button btnRetry = theme.makeCompactButton(UiI18n.t(lang, "retry"), theme.accentColor(), android.graphics.Color.WHITE);
            btnRetry.setOnClickListener(v -> onRetry.run());
            btnRow.addView(btnRetry);
            card.addView(btnRow);
        }
        return card;
    }

    private LinearLayout buildView() {
        LinearLayout outer = new LinearLayout(context);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(UiTheme.COLOR_CANVAS);
        outer.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(8));

        // Segmented Bar
        segBar = new LinearLayout(context);
        segBar.setOrientation(LinearLayout.HORIZONTAL);
        segBar.setBackground(theme.subtleSurfaceDrawable(UiTheme.RADIUS_CONTROL));
        segBar.setPadding(theme.dp(3), theme.dp(3), theme.dp(3), theme.dp(3));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.bottomMargin = theme.dp(12);
        segBar.setLayoutParams(sLp);

        String[] names = {"药品库", "范文库", "病种库", "自定义模板"};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView tv = new TextView(context);
            tv.setText(names[i]);
            tv.setGravity(Gravity.CENTER);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            tv.setPadding(theme.dp(4), theme.dp(8), theme.dp(4), theme.dp(8));
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tv.setOnClickListener(v -> setSection(idx));
            segTabs[i] = tv;
            segBar.addView(tv);
        }
        outer.addView(segBar);

        secPanes[SEC_DRUGS] = buildDrugsPane();
        secPanes[SEC_FANWEN] = buildFanwenPane();
        secPanes[SEC_DISEASES] = buildDiseasesPane();
        secPanes[SEC_CUSTOM_TPL] = buildCustomTemplatesPane();

        for (View pane : secPanes) {
            outer.addView(pane, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }

        updateSectionUi();
        return outer;
    }

    private void updateSectionUi() {
        String lang = coordinator.getAppLanguage();
        String[] tabNames = {
                UiI18n.pick(lang, "药品库", "Drugs"),
                UiI18n.pick(lang, "范文库", "Samples"),
                UiI18n.pick(lang, "病种库", "Diseases"),
                UiI18n.pick(lang, "自定义模板", "Templates")
        };
        for (int i = 0; i < 4; i++) {
            boolean act = (i == activeSection);
            secPanes[i].setVisibility(act ? View.VISIBLE : View.GONE);
            segTabs[i].setText(tabNames[i]);
            segTabs[i].setBackground(act ? theme.rounded(UiTheme.COLOR_CARD, 8) : null);
            segTabs[i].setTextColor(act ? theme.accentColor() : UiTheme.COLOR_TEXT_SECONDARY);
            segTabs[i].setTypeface(act ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
        if (etDrugSearch != null) {
            etDrugSearch.setHint(UiI18n.pick(lang, "检索药品名、拼音或适应证", "Search drug name, pinyin, or indication"));
        }
        if (etDiseaseSearch != null) {
            etDiseaseSearch.setHint(UiI18n.pick(lang, "检索西医诊断、中医病名或科室", "Search diagnosis, TCM term, or department"));
        }
        if (tvCustomTplHint != null) {
            tvCustomTplHint.setText(UiI18n.pick(lang, "支持新建、编辑、删除与 AI 拍照提取", "Create, edit, delete, or extract via OCR"));
        }
        if (btnNewCustomTpl != null) {
            btnNewCustomTpl.setText(UiI18n.pick(lang, "新建模板", "New Template"));
            btnNewCustomTpl.setBackground(theme.rounded(theme.accentColor(), 8));
        }
    }

    // ==================== Section 0: Drugs ====================
    private View buildDrugsPane() {
        LinearLayout pane = new LinearLayout(context);
        pane.setOrientation(LinearLayout.VERTICAL);

        LinearLayout searchCard = theme.makeCard();
        searchCard.setPadding(theme.dp(12), theme.dp(10), theme.dp(12), theme.dp(10));
        etDrugSearch = theme.makeInput("检索药品名、拼音或适应证", "");
        ((LinearLayout.LayoutParams) etDrugSearch.getLayoutParams()).topMargin = 0;
        etDrugSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { renderDrugs(s.toString()); }
        });
        searchCard.addView(etDrugSearch);

        tvDrugStat = theme.makeMutedLabel("离线药品索引加载中...");
        tvDrugStat.setPadding(0, theme.dp(6), 0, 0);
        theme.applyTabularNums(tvDrugStat);
        searchCard.addView(tvDrugStat);
        pane.addView(searchCard);

        ScrollView sv = new ScrollView(context);
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        drugListContainer = new LinearLayout(context);
        drugListContainer.setOrientation(LinearLayout.VERTICAL);
        sv.addView(drugListContainer);
        pane.addView(sv);
        return pane;
    }

    private void renderDrugs(String query) {
        String lang = coordinator.getAppLanguage();
        OfflineDataRepo repo = coordinator.getRepo();
        OfflineDataRepo.LoadState state = repo.getDrugState();
        int count = repo.getDrugCount();
        drugListContainer.removeAllViews();

        if (state == OfflineDataRepo.LoadState.FAILED) {
            tvDrugStat.setText(UiI18n.pick(lang, "离线药品库加载失败", "Failed to load offline drug database"));
            tvDrugStat.setTextColor(UiTheme.COLOR_RED_TEXT);
            String err = repo.getDrugError();
            drugListContainer.addView(buildStatusMessageCard(
                    UiI18n.pick(lang, "离线药品库加载失败", "Drug Database Load Failed"),
                    (err == null || err.isEmpty()) ? UiI18n.pick(lang, "无法读取离线药品索引，请点击重试。", "Unable to read offline drug index. Tap Retry.") : err,
                    true,
                    () -> repo.retryDrugsAsync(() -> coordinator.runOnUi(this::refresh))));
            return;
        }

        if (state != OfflineDataRepo.LoadState.READY || count == 0) {
            if (state == OfflineDataRepo.LoadState.IDLE) {
                repo.preloadAsync(false);
            }
            tvDrugStat.setText(UiI18n.pick(lang, "离线药品索引加载中...", "Loading offline drug index..."));
            tvDrugStat.setTextColor(UiTheme.COLOR_TEXT_MUTED);
            drugListContainer.addView(buildStatusMessageCard(
                    UiI18n.pick(lang, "正在加载离线药品库", "Loading Drug Database"),
                    UiI18n.pick(lang, "正在后台读取 20,031 种离线药品说明书索引，请稍候...", "Reading 20,031 offline drug monographs..."),
                    false,
                    null));
            return;
        }

        tvDrugStat.setText(UiI18n.pick(lang,
                "离线药品库共 " + count + " 种说明书 · 断网可用",
                count + " offline drug monographs · Available offline"));
        tvDrugStat.setTextColor(UiTheme.COLOR_TEXT_MUTED);

        List<OfflineDataRepo.DrugSummary> results = repo.searchDrugs(query, 35);
        if (results.isEmpty()) {
            drugListContainer.addView(buildStatusMessageCard(
                    UiI18n.pick(lang, "未检索到匹配药品", "No Matching Drugs"),
                    UiI18n.pick(lang, "请尝试输入其他药品通用名、拼音首字母或适应证关键词。", "Try another generic name, pinyin, or indication."),
                    false,
                    null));
            return;
        }

        for (OfflineDataRepo.DrugSummary dr : results) {
            LinearLayout card = theme.makeCard();
            card.setPadding(theme.dp(14), theme.dp(12), theme.dp(14), theme.dp(12));

            LinearLayout head = new LinearLayout(context);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView t1 = theme.makeSectionTitle(dr.name);
            t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            t1.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            head.addView(t1);

            if (!dr.type.isEmpty()) {
                head.addView(theme.makeBadge(dr.type, UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_SECONDARY));
            }
            card.addView(head);

            TextView t2 = theme.makeMutedLabel(dr.brief.isEmpty()
                    ? UiI18n.pick(lang, "点击查看完整说明书", "Tap to view full monograph")
                    : dr.brief);
            t2.setPadding(0, theme.dp(4), 0, 0);
            card.addView(t2);

            card.setOnClickListener(v -> new Thread(() -> {
                OfflineDataRepo.DrugDetail detail = repo.loadDrugDetail(dr);
                coordinator.runOnUi(() -> {
                    String curLang = coordinator.getAppLanguage();
                    showDetailDialog(
                            detail.name + (detail.type.isEmpty() ? "" : " · " + detail.type),
                            detail.fullText,
                            UiI18n.pick(curLang, "复制用法", "Copy Dosage"), () -> {
                                ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("drug", detail.dosageText));
                                coordinator.toast(UiI18n.pick(curLang, "已复制用法用量", "Dosage copied"));
                            },
                            UiI18n.pick(curLang, "插入文书正文", "Insert into Note"), () -> {
                                coordinator.insertTextIntoDocBody(detail.dosageText, true);
                                coordinator.switchTab(AppCoordinator.TAB_DOC);
                                coordinator.toast(UiI18n.pick(curLang, "已插入药品用法用量", "Drug dosage inserted"));
                            });
                });
            }, "LoadDrugDetail").start());

            drugListContainer.addView(card);
        }
    }

    // ==================== Section 1: Built-in Fanwen (All 5 x 6 = 30 Essays) ====================
    private View buildFanwenPane() {
        LinearLayout pane = new LinearLayout(context);
        pane.setOrientation(LinearLayout.VERTICAL);

        HorizontalScrollView hsv = new HorizontalScrollView(context);
        hsv.setHorizontalScrollBarEnabled(false);
        fanwenCatRow = new LinearLayout(context);
        fanwenCatRow.setOrientation(LinearLayout.HORIZONTAL);
        hsv.addView(fanwenCatRow);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.bottomMargin = theme.dp(8);
        hsv.setLayoutParams(hLp);
        pane.addView(hsv);

        tvFanwenStat = theme.makeMutedLabel("内置规范范文加载中...");
        tvFanwenStat.setPadding(theme.dp(2), 0, 0, theme.dp(8));
        theme.applyTabularNums(tvFanwenStat);
        pane.addView(tvFanwenStat);

        ScrollView sv = new ScrollView(context);
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        fanwenListContainer = new LinearLayout(context);
        fanwenListContainer.setOrientation(LinearLayout.VERTICAL);
        sv.addView(fanwenListContainer);
        pane.addView(sv);
        return pane;
    }

    private void renderFanwen() {
        String lang = coordinator.getAppLanguage();
        OfflineDataRepo repo = coordinator.getRepo();
        OfflineDataRepo.LoadState state = repo.getFanwenState();
        List<String> cats = repo.getTemplateCategories();
        fanwenCatRow.removeAllViews();
        fanwenListContainer.removeAllViews();

        if (state == OfflineDataRepo.LoadState.FAILED) {
            tvFanwenStat.setText(UiI18n.pick(lang, "内置范文库加载失败", "Failed to load sample records"));
            tvFanwenStat.setTextColor(UiTheme.COLOR_RED_TEXT);
            String err = repo.getFanwenError();
            fanwenListContainer.addView(buildStatusMessageCard(
                    UiI18n.pick(lang, "内置范文库加载失败", "Sample Library Load Failed"),
                    (err == null || err.isEmpty()) ? UiI18n.pick(lang, "无法读取内置病历范文库，请点击重试。", "Unable to load built-in samples. Tap Retry.") : err,
                    true,
                    () -> repo.retryFanwenAsync(() -> coordinator.runOnUi(this::refresh))));
            return;
        }

        if (state != OfflineDataRepo.LoadState.READY || cats.isEmpty()) {
            if (state == OfflineDataRepo.LoadState.IDLE) {
                repo.preloadAsync(false);
            }
            tvFanwenStat.setText(UiI18n.pick(lang, "内置规范范文加载中...", "Loading sample records..."));
            tvFanwenStat.setTextColor(UiTheme.COLOR_TEXT_MUTED);
            fanwenListContainer.addView(buildStatusMessageCard(
                    UiI18n.pick(lang, "正在加载内置范文库", "Loading Sample Library"),
                    UiI18n.pick(lang, "正在读取规范病历范文数据，请稍候...", "Reading reference sample records..."),
                    false,
                    null));
            return;
        }

        tvFanwenStat.setTextColor(UiTheme.COLOR_TEXT_MUTED);
        if (selectedFanwenCategory.isEmpty() || !cats.contains(selectedFanwenCategory)) {
            selectedFanwenCategory = cats.get(0);
        }

        for (int i = 0; i < cats.size(); i++) {
            final String cat = cats.get(i);
            TextView pill = theme.makeFilterPill(cat, cat.equals(selectedFanwenCategory));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = theme.dp(8);
            pill.setLayoutParams(lp);
            pill.setOnClickListener(v -> {
                selectedFanwenCategory = cat;
                renderFanwen();
            });
            fanwenCatRow.addView(pill);
        }

        List<OfflineDataRepo.TemplateItem> items = repo.getTemplates(selectedFanwenCategory);
        tvFanwenStat.setText(UiI18n.pick(lang,
                selectedFanwenCategory + " · 共 " + items.size() + " 份范文（全库 " + repo.getTemplateCount() + " 份）",
                selectedFanwenCategory + " · " + items.size() + " samples (" + repo.getTemplateCount() + " total)"));

        for (int i = 0; i < items.size(); i++) {
            final OfflineDataRepo.TemplateItem item = items.get(i);
            LinearLayout card = theme.makeCard();
            card.setPadding(theme.dp(14), theme.dp(12), theme.dp(14), theme.dp(12));

            LinearLayout head = new LinearLayout(context);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);

            TextView idxBadge = theme.makeBadge(String.valueOf(i + 1), theme.accentSoftBg(), theme.accentColor());
            LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ibLp.rightMargin = theme.dp(8);
            idxBadge.setLayoutParams(ibLp);
            head.addView(idxBadge);

            TextView tvTitle = theme.makeSectionTitle(item.title);
            tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            tvTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            head.addView(tvTitle);
            card.addView(head);

            String preview = item.content.replace("\n", " ");
            if (preview.length() > 76) preview = preview.substring(0, 76) + "...";
            TextView tvPreview = theme.makeMutedLabel(preview);
            tvPreview.setPadding(0, theme.dp(6), 0, 0);
            card.addView(tvPreview);

            card.setOnClickListener(v -> {
                String curLang = coordinator.getAppLanguage();
                showDetailDialog(
                        item.category + " · " + item.title,
                        item.content,
                        UiI18n.t(curLang, "close"), () -> {},
                        UiI18n.pick(curLang, "套用至文书", "Apply to Note"), () -> {
                            coordinator.insertTextIntoDocBody(item.content, false);
                            coordinator.switchTab(AppCoordinator.TAB_DOC);
                            coordinator.toast(UiI18n.pick(curLang, "已套用范文：", "Sample applied: ") + item.title);
                        });
            });
            fanwenListContainer.addView(card);
        }
    }

    // ==================== Section 2: Diseases (23 Depts / 1,178 Diseases) ====================
    private View buildDiseasesPane() {
        LinearLayout pane = new LinearLayout(context);
        pane.setOrientation(LinearLayout.VERTICAL);

        LinearLayout searchCard = theme.makeCard();
        searchCard.setPadding(theme.dp(12), theme.dp(10), theme.dp(12), theme.dp(10));
        etDiseaseSearch = theme.makeInput("检索西医诊断、中医病名或科室", "");
        ((LinearLayout.LayoutParams) etDiseaseSearch.getLayoutParams()).topMargin = 0;
        etDiseaseSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { renderDiseases(s.toString()); }
        });
        searchCard.addView(etDiseaseSearch);

        tvDiseaseStat = theme.makeMutedLabel("病种知识库加载中...");
        tvDiseaseStat.setPadding(0, theme.dp(6), 0, 0);
        theme.applyTabularNums(tvDiseaseStat);
        searchCard.addView(tvDiseaseStat);
        pane.addView(searchCard);

        ScrollView sv = new ScrollView(context);
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        diseaseListContainer = new LinearLayout(context);
        diseaseListContainer.setOrientation(LinearLayout.VERTICAL);
        sv.addView(diseaseListContainer);
        pane.addView(sv);
        return pane;
    }

    private void renderDiseases(String query) {
        String lang = coordinator.getAppLanguage();
        OfflineDataRepo repo = coordinator.getRepo();
        OfflineDataRepo.LoadState state = repo.getDiseaseState();
        int count = repo.getDiseaseCount();
        diseaseListContainer.removeAllViews();

        if (state == OfflineDataRepo.LoadState.FAILED) {
            tvDiseaseStat.setText(UiI18n.pick(lang, "病种知识库加载失败", "Failed to load disease knowledge base"));
            tvDiseaseStat.setTextColor(UiTheme.COLOR_RED_TEXT);
            String err = repo.getDiseaseError();
            diseaseListContainer.addView(buildStatusMessageCard(
                    UiI18n.pick(lang, "病种知识库加载失败", "Disease KB Load Failed"),
                    (err == null || err.isEmpty()) ? UiI18n.pick(lang, "无法读取中西医病种知识库，请点击重试。", "Unable to read disease KB. Tap Retry.") : err,
                    true,
                    () -> repo.retryDiseasesAsync(() -> coordinator.runOnUi(this::refresh))));
            return;
        }

        if (state != OfflineDataRepo.LoadState.READY || count == 0) {
            if (state == OfflineDataRepo.LoadState.IDLE) {
                repo.preloadAsync(false);
            }
            tvDiseaseStat.setText(UiI18n.pick(lang, "病种知识库加载中...", "Loading disease knowledge base..."));
            tvDiseaseStat.setTextColor(UiTheme.COLOR_TEXT_MUTED);
            diseaseListContainer.addView(buildStatusMessageCard(
                    UiI18n.pick(lang, "正在加载病种知识库", "Loading Disease KB"),
                    UiI18n.pick(lang, "正在后台读取中西医病种知识库，请稍候...", "Reading clinical disease reference..."),
                    false,
                    null));
            return;
        }

        int deptCount = repo.getDiseaseDepartmentCount();
        tvDiseaseStat.setText(UiI18n.pick(lang,
                (deptCount > 0 ? deptCount : 23) + " 科室 · 共 " + count + " 种中西医病种参考",
                (deptCount > 0 ? deptCount : 23) + " Depts · " + count + " Diseases"));
        tvDiseaseStat.setTextColor(UiTheme.COLOR_TEXT_MUTED);

        List<OfflineDataRepo.DiseaseItem> results = repo.searchDiseases(query, 40);
        if (results.isEmpty()) {
            diseaseListContainer.addView(buildStatusMessageCard(
                    UiI18n.pick(lang, "未检索到匹配病种", "No Matching Diseases"),
                    UiI18n.pick(lang, "请尝试输入其他西医诊断、中医病名或科室关键词。", "Try another diagnosis or department keyword."),
                    false,
                    null));
            return;
        }

        for (OfflineDataRepo.DiseaseItem d : results) {
            LinearLayout card = theme.makeCard();
            card.setPadding(theme.dp(14), theme.dp(12), theme.dp(14), theme.dp(12));

            LinearLayout head = new LinearLayout(context);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView t1 = theme.makeSectionTitle(d.westernName);
            t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            t1.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            head.addView(t1);
            head.addView(theme.makeBadge(d.department, UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_SECONDARY));
            card.addView(head);

            TextView t2 = theme.makeMutedLabel(d.tcmSummary);
            t2.setPadding(0, theme.dp(4), 0, 0);
            card.addView(t2);

            card.setOnClickListener(v -> {
                String curLang = coordinator.getAppLanguage();
                showDetailDialog(
                        d.westernName + " · " + d.department,
                        d.detailText,
                        UiI18n.t(curLang, "close"), () -> {},
                        UiI18n.pick(curLang, "带入文书要点", "Add to Notes"), () -> {
                            coordinator.insertNoteIntoDocNotes(d.detailText);
                            coordinator.switchTab(AppCoordinator.TAB_DOC);
                            coordinator.toast(UiI18n.pick(curLang, "已带入病种参考要点", "Disease reference added to notes"));
                        });
            });
            diseaseListContainer.addView(card);
        }
    }

    // ==================== Section 3: Custom Templates (Full CRUD) ====================
    private View buildCustomTemplatesPane() {
        LinearLayout pane = new LinearLayout(context);
        pane.setOrientation(LinearLayout.VERTICAL);
        String lang = coordinator.getAppLanguage();

        LinearLayout topRow = new LinearLayout(context);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.bottomMargin = theme.dp(10);
        topRow.setLayoutParams(tLp);

        tvCustomTplHint = theme.makeMutedLabel(UiI18n.pick(lang,
                "支持新建、编辑、删除与 AI 拍照提取", "Create, edit, delete, or extract via OCR"));
        tvCustomTplHint.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topRow.addView(tvCustomTplHint);

        btnNewCustomTpl = theme.makeCompactButton(
                UiI18n.pick(lang, "新建模板", "New Template"), theme.accentColor(), android.graphics.Color.WHITE);
        btnNewCustomTpl.setOnClickListener(v -> showTemplateEditorDialog(null));
        topRow.addView(btnNewCustomTpl);
        pane.addView(topRow);

        ScrollView sv = new ScrollView(context);
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        customTplContainer = new LinearLayout(context);
        customTplContainer.setOrientation(LinearLayout.VERTICAL);
        sv.addView(customTplContainer);
        pane.addView(sv);
        return pane;
    }

    private void renderCustomTemplates() {
        customTplContainer.removeAllViews();
        String lang = coordinator.getAppLanguage();
        List<PatientStore.CustomTemplate> list = coordinator.getStore().templates;
        PatientStore.CustomTemplate active = coordinator.getActiveTemplate();

        for (PatientStore.CustomTemplate tpl : list) {
            boolean isActive = active != null && tpl.id.equals(active.id);
            LinearLayout card = theme.makeCard();
            card.setPadding(theme.dp(14), theme.dp(12), theme.dp(14), theme.dp(12));

            LinearLayout head = new LinearLayout(context);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);

            TextView t1 = theme.makeSectionTitle(tpl.name);
            t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            t1.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            head.addView(t1);

            String deptDisplay = "通用".equals(tpl.department)
                    ? UiI18n.pick(lang, "通用", "General")
                    : tpl.department;
            head.addView(theme.makeBadge(deptDisplay, UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_SECONDARY));
            if (isActive) {
                TextView actBadge = theme.makeBadge(
                        UiI18n.pick(lang, "当前选用", "Active"), theme.accentSoftBg(), theme.accentColor());
                LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                aLp.leftMargin = theme.dp(6);
                actBadge.setLayoutParams(aLp);
                head.addView(actBadge);
            }
            card.addView(head);

            String contentStr = tpl.content != null && !tpl.content.isEmpty() ? tpl.content : tpl.format;
            TextView t2 = theme.makeMutedLabel(contentStr.replace("\n", " · "));
            t2.setPadding(0, theme.dp(6), 0, theme.dp(10));
            card.addView(t2);

            LinearLayout actions = new LinearLayout(context);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setGravity(Gravity.END);

            Button btnUse = theme.makeCompactButton(
                    isActive ? UiI18n.pick(lang, "已选用", "Selected")
                            : UiI18n.pick(lang, "设为当前", "Set Active"),
                    isActive ? UiTheme.COLOR_SURFACE : theme.accentSoftBg(),
                    isActive ? UiTheme.COLOR_TEXT_MUTED : theme.accentColor());
            btnUse.setOnClickListener(v -> {
                coordinator.setActiveTemplateById(tpl.id);
                coordinator.refreshAllTabs();
                coordinator.toast(UiI18n.pick(lang, "已选用模板：", "Template selected: ") + tpl.name);
            });
            actions.addView(btnUse);

            Button btnEdit = theme.makeCompactButton(
                    UiI18n.pick(lang, "编辑", "Edit"), UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_PRIMARY);
            LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            eLp.leftMargin = theme.dp(8);
            btnEdit.setLayoutParams(eLp);
            btnEdit.setOnClickListener(v -> showTemplateEditorDialog(tpl));
            actions.addView(btnEdit);

            Button btnDel = theme.makeCompactButton(
                    UiI18n.pick(lang, "删除", "Delete"), UiTheme.COLOR_RED_BG, UiTheme.COLOR_RED_TEXT);
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dLp.leftMargin = theme.dp(8);
            btnDel.setLayoutParams(dLp);
            btnDel.setOnClickListener(v -> new AlertDialog.Builder(context)
                    .setTitle(UiI18n.pick(lang, "删除自定义模板", "Delete Custom Template"))
                    .setMessage(UiI18n.pick(lang,
                            "确认删除模板「" + tpl.name + "」？删除后无法恢复。",
                            "Delete template \"" + tpl.name + "\"? This cannot be undone."))
                    .setNegativeButton(UiI18n.t(lang, "cancel"), null)
                    .setPositiveButton(UiI18n.pick(lang, "确认删除", "Delete"), (d, w) -> {
                        coordinator.getStore().deleteCustomTemplate(tpl.id);
                        coordinator.refreshAllTabs();
                        coordinator.toast(UiI18n.pick(lang, "已删除模板：", "Template deleted: ") + tpl.name);
                    })
                    .show());
            actions.addView(btnDel);

            card.setOnClickListener(v -> showDetailDialog(
                    tpl.name + " · " + deptDisplay,
                    contentStr,
                    UiI18n.t(lang, "close"), () -> {},
                    UiI18n.pick(lang, "设为当前", "Set Active"), () -> {
                        coordinator.setActiveTemplateById(tpl.id);
                        coordinator.refreshAllTabs();
                        coordinator.toast(UiI18n.pick(lang, "已选用模板：", "Template selected: ") + tpl.name);
                    }));
            card.addView(actions);
            customTplContainer.addView(card);
        }
    }

    private void showTemplateEditorDialog(PatientStore.CustomTemplate existing) {
        String lang = coordinator.getAppLanguage();
        String defaultDept = UiI18n.pick(lang, "通用", "General");
        ScrollView sv = new ScrollView(context);
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(theme.dp(16), theme.dp(10), theme.dp(16), theme.dp(10));
        sv.addView(box);

        EditText etName = theme.makeInput(
                UiI18n.pick(lang,
                        "模板名称（如 手术记录 / 会诊记录）",
                        "Template name (e.g. Operative Note / Consultation Note)"),
                existing != null ? existing.name : "");
        EditText etDept = theme.makeInput(
                UiI18n.pick(lang,
                        "所属科室（如 心内科 / 通用）",
                        "Department (e.g. Cardiology / General)"),
                existing != null ? existing.department : defaultDept);
        String existingContent = existing != null
                ? (existing.content != null && !existing.content.isEmpty() ? existing.content : existing.format)
                : "";
        EditText etContent = theme.makeMultilineInput(
                UiI18n.pick(lang,
                        "模板段落标题（每行一项），如：\n【主诉】\n【现病史】\n【诊疗计划】",
                        "Template section headings (one per line), e.g.:\n[Chief Complaint]\n[History of Present Illness]\n[Treatment Plan]"),
                existingContent, 6);

        // AI extraction helper (text & HD photo)
        LinearLayout aiBox = new LinearLayout(context);
        aiBox.setOrientation(LinearLayout.VERTICAL);
        aiBox.setBackground(theme.subtleSurfaceDrawable(UiTheme.RADIUS_CONTROL));
        aiBox.setPadding(theme.dp(10), theme.dp(10), theme.dp(10), theme.dp(10));
        LinearLayout.LayoutParams aiLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aiLp.bottomMargin = theme.dp(8);
        aiBox.setLayoutParams(aiLp);

        TextView aiLbl = theme.makeSecondaryLabel(UiI18n.pick(lang,
                "辅助提取：粘贴范文或拍照识别段落结构",
                "Assist extract: paste a sample or recognize headings from a photo"));
        aiLbl.setTypeface(Typeface.DEFAULT_BOLD);
        aiBox.addView(aiLbl);

        EditText etSample = theme.makeMultilineInput(
                UiI18n.pick(lang,
                        "粘贴旧病历或空白表单文字（可选）",
                        "Paste old record or blank form text (optional)"),
                "", 2);
        aiBox.addView(etSample);

        LinearLayout aiBtns = new LinearLayout(context);
        aiBtns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        abLp.topMargin = theme.dp(8);
        aiBtns.setLayoutParams(abLp);

        Button btnTextExt = theme.makeCompactButton(
                UiI18n.pick(lang, "文本提取结构", "Extract Headings from Text"),
                theme.accentSoftBg(), theme.accentColor());
        LinearLayout.LayoutParams teLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        teLp.rightMargin = theme.dp(8);
        btnTextExt.setLayoutParams(teLp);
        btnTextExt.setOnClickListener(v -> {
            String sample = etSample.getText().toString().trim();
            if (sample.isEmpty()) {
                coordinator.toast(UiI18n.pick(lang, "请先粘贴示例病历文本", "Paste a sample record first"));
                return;
            }
            AppCoordinator.ApiConfig api = coordinator.getApiConfig();
            coordinator.toast(UiI18n.pick(lang, "正在提取模板段落...", "Extracting template sections..."));
            AiMedicalClient.extractTemplateFromText(api.preset, api.baseUrl, api.chatModel, api.apiKey, sample,
                    new AiMedicalClient.OcrCallback() {
                        @Override
                        public void onSuccess(String extractedText) {
                            coordinator.runOnUi(() -> {
                                etContent.setText(extractedText);
                                coordinator.toast(UiI18n.pick(lang,
                                        "已提取模板段落，可微调后保存",
                                        "Template sections extracted; review and save"));
                            });
                        }

                        @Override
                        public void onError(String message) {
                            coordinator.runOnUi(() -> coordinator.toast(message));
                        }
                    });
        });

        Button btnPhotoExt = theme.makeCompactButton(
                UiI18n.pick(lang, "拍照/相册提取", "Extract from Photo/Gallery"),
                UiTheme.COLOR_CARD, UiTheme.COLOR_TEXT_PRIMARY);
        btnPhotoExt.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnPhotoExt.setOnClickListener(v -> {
            String[] opts = {
                    UiI18n.pick(lang, "高清拍照提取模板", "Extract Template from HD Photo"),
                    UiI18n.pick(lang, "从相册选图提取", "Pick Image from Gallery")
            };
            new AlertDialog.Builder(context)
                    .setTitle(UiI18n.pick(lang, "选择模板图片来源", "Select Template Image Source"))
                    .setItems(opts, (d, which) -> {
                        AppCoordinator.PhotoOcrCallback cb = new AppCoordinator.PhotoOcrCallback() {
                            @Override
                            public void onOcrSuccess(String extractedText) {
                                etContent.setText(extractedText);
                                coordinator.toast(UiI18n.pick(lang,
                                        "已从图片提取模板段落", "Template sections extracted from image"));
                            }

                            @Override
                            public void onOcrError(String message) {
                                coordinator.toast(message);
                            }
                        };
                        if (which == 0) coordinator.launchTemplateCameraExtract(cb);
                        else coordinator.launchTemplateGalleryExtract(cb);
                    })
                    .show();
        });

        aiBtns.addView(btnTextExt);
        aiBtns.addView(btnPhotoExt);
        aiBox.addView(aiBtns);

        box.addView(aiBox);
        box.addView(etName);
        box.addView(etDept);
        box.addView(etContent);

        new AlertDialog.Builder(context)
                .setTitle(existing == null
                        ? UiI18n.pick(lang, "新建自定义模板", "New Custom Template")
                        : UiI18n.pick(lang, "编辑自定义模板", "Edit Custom Template"))
                .setView(sv)
                .setNegativeButton(UiI18n.t(lang, "cancel"), null)
                .setPositiveButton(UiI18n.pick(lang, "保存", "Save"), (d, w) -> {
                    String name = etName.getText().toString().trim();
                    String dept = etDept.getText().toString().trim();
                    String content = etContent.getText().toString().trim();
                    if (name.isEmpty() || content.isEmpty()) {
                        coordinator.toast(UiI18n.pick(lang,
                                "模板名称与内容不能为空",
                                "Template name and content cannot be empty"));
                        return;
                    }
                    if (dept.isEmpty()) dept = defaultDept;
                    try {
                        if (existing == null) {
                            PatientStore.CustomTemplate created = coordinator.getStore()
                                    .createCustomTemplate(name, dept, content);
                            coordinator.setActiveTemplateById(created.id);
                            coordinator.toast(UiI18n.pick(lang,
                                    "已创建并选用模板：", "Created and selected template: ") + name);
                        } else {
                            coordinator.getStore().updateCustomTemplate(existing.id, name, dept, content);
                            coordinator.toast(UiI18n.pick(lang, "已更新模板：", "Template updated: ") + name);
                        }
                        coordinator.refreshAllTabs();
                    } catch (IllegalArgumentException e) {
                        coordinator.toast(e.getMessage());
                    }
                })
                .show();
    }

    private void showDetailDialog(String title, String body, String negText, Runnable negAct,
                                  String posText, Runnable posAct) {
        ScrollView sv = new ScrollView(context);
        TextView tv = new TextView(context);
        tv.setText(body);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        tv.setPadding(theme.dp(18), theme.dp(12), theme.dp(18), theme.dp(12));
        tv.setTextIsSelectable(true);
        sv.addView(tv);
        new AlertDialog.Builder(context)
                .setTitle(title)
                .setView(sv)
                .setNegativeButton(negText, (d, w) -> negAct.run())
                .setPositiveButton(posText, (d, w) -> posAct.run())
                .show();
    }

    public void refresh() {
        updateSectionUi();
        OfflineDataRepo repo = coordinator.getRepo();
        if (repo != null && repo.hasIdleDatasets()) {
            repo.preloadAsync(false);
        }
        renderDrugs(etDrugSearch != null ? etDrugSearch.getText().toString() : "");
        renderFanwen();
        renderDiseases(etDiseaseSearch != null ? etDiseaseSearch.getText().toString() : "");
        renderCustomTemplates();
    }
}

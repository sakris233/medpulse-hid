package com.bletyper.app.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.bletyper.app.PatientStore;
import com.bletyper.app.ble.BleSessionManager;
import com.bletyper.app.model.PatientRecord;
import com.bletyper.app.model.YellowMarkEngine;
import com.bletyper.app.store.DischargePurgePolicy;

import java.util.List;
import java.util.Locale;

/**
 * Tab 1: Home / Ward Workbench.
 * Neutral light clinical styling, 8dp grid, tabular numerals, zero gradients, zero decorative emojis.
 */
public final class HomeTabView {

    private static final String FILTER_ALL = "all";
    private static final String FILTER_ADMITTED = "admitted";
    private static final String FILTER_PENDING = "pending";
    private static final String FILTER_DISCHARGED = "discharged";

    private final Context context;
    private final AppCoordinator coordinator;
    private final UiTheme theme;

    private final ScrollView rootView;
    private TextView tvGreeting;
    private TextView tvDate;
    private TextView tvStatAdmitted;
    private TextView tvStatPendingDocs;
    private TextView tvStatPendingMarks;
    private TextView tvBleStatusText;
    private View bleStatusDot;
    private TextView tvModelStatusText;
    private View modelStatusDot;
    private EditText etSearch;
    private LinearLayout filterRow;
    private LinearLayout quickGrid;
    private LinearLayout patientListContainer;

    private String currentFilter = FILTER_ALL;
    private String searchQuery = "";

    public HomeTabView(Context context, AppCoordinator coordinator) {
        this.context = context;
        this.coordinator = coordinator;
        this.theme = coordinator.getUiTheme();
        this.rootView = buildView();
    }

    public View getView() {
        return rootView;
    }

    private ScrollView buildView() {
        ScrollView sv = new ScrollView(context);
        sv.setBackgroundColor(UiTheme.COLOR_CANVAS);
        sv.setVerticalScrollBarEnabled(false);

        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(20));
        sv.addView(col);

        // 1. Greeting Header
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.bottomMargin = theme.dp(12);
        header.setLayoutParams(hLp);

        LinearLayout greetCol = new LinearLayout(context);
        greetCol.setOrientation(LinearLayout.VERTICAL);
        greetCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tvGreeting = new TextView(context);
        tvGreeting.setText("今日查房");
        tvGreeting.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        tvGreeting.setTypeface(Typeface.DEFAULT_BOLD);
        tvGreeting.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        greetCol.addView(tvGreeting);

        tvDate = theme.makeMutedLabel(PatientStore.todayDateLabel());
        tvDate.setPadding(0, theme.dp(2), 0, 0);
        theme.applyTabularNums(tvDate);
        greetCol.addView(tvDate);
        header.addView(greetCol);

        col.addView(header);

        // 2. Pure White Clinical Overview Card (No gradients)
        LinearLayout statsCard = theme.makeCard();
        LinearLayout statsRow = new LinearLayout(context);
        statsRow.setOrientation(LinearLayout.HORIZONTAL);
        statsRow.setGravity(Gravity.CENTER_VERTICAL);

        tvStatAdmitted = buildStatColumn(statsRow, "在院患者", UiTheme.COLOR_TEXT_PRIMARY);
        addVerticalHairline(statsRow);
        tvStatPendingDocs = buildStatColumn(statsRow, "待核文书", UiTheme.COLOR_TEXT_PRIMARY);
        addVerticalHairline(statsRow);
        tvStatPendingMarks = buildStatColumn(statsRow, "标黄待核", UiTheme.COLOR_AMBER_TEXT);
        statsCard.addView(statsRow);
        col.addView(statsCard);

        // 3. Equal-width 4-column Quick Actions
        quickGrid = new LinearLayout(context);
        quickGrid.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams qLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qLp.bottomMargin = theme.dp(12);
        quickGrid.setLayoutParams(qLp);
        rebuildQuickGrid();
        col.addView(quickGrid);

        // 4. Compact Device / Engine Status Strip
        LinearLayout statusRow = new LinearLayout(context);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.bottomMargin = theme.dp(16);
        statusRow.setLayoutParams(srLp);

        LinearLayout bleTile = buildStatusTile(UiIcons.Icon.BLUETOOTH, "ESP32", true);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        bLp.rightMargin = theme.dp(8);
        bleTile.setLayoutParams(bLp);
        bleTile.setOnClickListener(v -> coordinator.switchTab(AppCoordinator.TAB_SETTINGS));
        statusRow.addView(bleTile);

        LinearLayout modelTile = buildStatusTile(UiIcons.Icon.CPU, "大模型", false);
        modelTile.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        modelTile.setOnClickListener(v -> coordinator.switchTab(AppCoordinator.TAB_SETTINGS));
        statusRow.addView(modelTile);
        col.addView(statusRow);

        // 5. Search Box + Filter Pills
        LinearLayout searchWrap = new LinearLayout(context);
        searchWrap.setOrientation(LinearLayout.HORIZONTAL);
        searchWrap.setGravity(Gravity.CENTER_VERTICAL);
        searchWrap.setBackground(theme.cardDrawable());
        searchWrap.setPadding(theme.dp(12), theme.dp(2), theme.dp(12), theme.dp(2));
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swLp.bottomMargin = theme.dp(10);
        searchWrap.setLayoutParams(swLp);

        ImageView ivSearch = UiIcons.makeIconView(context, UiIcons.Icon.SEARCH, 18, UiTheme.COLOR_TEXT_MUTED);
        LinearLayout.LayoutParams isLp = new LinearLayout.LayoutParams(theme.dp(18), theme.dp(18));
        isLp.rightMargin = theme.dp(8);
        ivSearch.setLayoutParams(isLp);
        searchWrap.addView(ivSearch);

        etSearch = new EditText(context);
        etSearch.setHint("搜索床号、姓名、住院号或诊断");
        etSearch.setHintTextColor(UiTheme.COLOR_TEXT_MUTED);
        etSearch.setSingleLine(true);
        etSearch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        etSearch.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        etSearch.setBackground(null);
        etSearch.setPadding(0, theme.dp(10), 0, theme.dp(10));
        etSearch.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                searchQuery = s.toString().trim();
                renderPatientList();
            }
        });
        searchWrap.addView(etSearch);
        col.addView(searchWrap);

        filterRow = new LinearLayout(context);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams frLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        frLp.bottomMargin = theme.dp(12);
        filterRow.setLayoutParams(frLp);
        col.addView(filterRow);

        // 6. Patient List Container
        patientListContainer = new LinearLayout(context);
        patientListContainer.setOrientation(LinearLayout.VERTICAL);
        col.addView(patientListContainer);

        return sv;
    }

    private TextView buildStatColumn(LinearLayout parent, String label, int valueColor) {
        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvVal = new TextView(context);
        tvVal.setText("0");
        tvVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        tvVal.setTypeface(Typeface.DEFAULT_BOLD);
        tvVal.setTextColor(valueColor);
        theme.applyTabularNums(tvVal);
        col.addView(tvVal);

        TextView tvLbl = theme.makeMutedLabel(label);
        tvLbl.setPadding(0, theme.dp(4), 0, 0);
        col.addView(tvLbl);

        parent.addView(col);
        return tvVal;
    }

    private void addVerticalHairline(LinearLayout parent) {
        View v = new View(context);
        v.setBackgroundColor(UiTheme.COLOR_BORDER_SUBTLE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.max(1, theme.dp(1)), theme.dp(32));
        parent.addView(v, lp);
    }

    private void rebuildQuickGrid() {
        quickGrid.removeAllViews();
        addQuickAction(UiIcons.Icon.USER_PLUS, "新入院", true, () -> coordinator.openAdmissionModal());
        addQuickAction(UiIcons.Icon.MIC, "查房录音", false, () -> {
            PatientStore.Patient p = coordinator.getActivePatient();
            String label = p != null ? (p.bed + " " + p.name + " · 查房录音") : "查房录音";
            coordinator.openRecorderModal(label, (segments, formattedText) -> {
                coordinator.getSession().addPendingTranscriptSegments(segments);
                coordinator.getSession().appendTranscriptText(formattedText);
                coordinator.switchTab(AppCoordinator.TAB_DOC);
                coordinator.refreshAllTabs();
                coordinator.toast("录音转写已写入当前患者素材区");
            });
        });
        addQuickAction(UiIcons.Icon.CAMERA, "拍报告", false, this::showQuickOcrPicker);
        addQuickAction(UiIcons.Icon.TEMPLATE, "病种模板", false, () -> {
            coordinator.switchTab(AppCoordinator.TAB_LIBRARY);
            coordinator.switchLibrarySection(2);
        });
    }

    private void addQuickAction(UiIcons.Icon icon, String label, boolean accentHighlight, Runnable onClick) {
        LinearLayout tile = new LinearLayout(context);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(theme.cardDrawable());
        tile.setPadding(theme.dp(8), theme.dp(12), theme.dp(8), theme.dp(12));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (quickGrid.getChildCount() > 0) {
            lp.leftMargin = theme.dp(8);
        }
        tile.setLayoutParams(lp);

        LinearLayout iconBox = new LinearLayout(context);
        iconBox.setGravity(Gravity.CENTER);
        iconBox.setBackground(theme.rounded(
                accentHighlight ? theme.accentSoftBg() : UiTheme.COLOR_SURFACE,
                UiTheme.RADIUS_CONTROL));
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(theme.dp(36), theme.dp(36));
        ibLp.bottomMargin = theme.dp(8);
        iconBox.setLayoutParams(ibLp);

        int iconColor = accentHighlight ? theme.accentColor() : UiTheme.COLOR_TEXT_PRIMARY;
        ImageView iv = UiIcons.makeIconView(context, icon, 18, iconColor);
        iconBox.addView(iv, new LinearLayout.LayoutParams(theme.dp(18), theme.dp(18)));
        tile.addView(iconBox);

        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        tile.addView(tv);

        tile.setOnClickListener(v -> onClick.run());
        quickGrid.addView(tile);
    }

    private LinearLayout buildStatusTile(UiIcons.Icon icon, String title, boolean isBle) {
        LinearLayout tile = new LinearLayout(context);
        tile.setOrientation(LinearLayout.HORIZONTAL);
        tile.setGravity(Gravity.CENTER_VERTICAL);
        tile.setBackground(theme.cardDrawable());
        tile.setPadding(theme.dp(12), theme.dp(10), theme.dp(12), theme.dp(10));

        ImageView iv = UiIcons.makeIconView(context, icon, 16, UiTheme.COLOR_TEXT_SECONDARY);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(theme.dp(16), theme.dp(16));
        iLp.rightMargin = theme.dp(8);
        iv.setLayoutParams(iLp);
        tile.addView(iv);

        LinearLayout textCol = new LinearLayout(context);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvTitle = theme.makeMutedLabel(title);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        textCol.addView(tvTitle);

        LinearLayout subRow = new LinearLayout(context);
        subRow.setOrientation(LinearLayout.HORIZONTAL);
        subRow.setGravity(Gravity.CENTER_VERTICAL);

        View dot = new View(context);
        dot.setBackground(theme.rounded(UiTheme.COLOR_TEXT_MUTED, 999));
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(theme.dp(6), theme.dp(6));
        dLp.rightMargin = theme.dp(6);
        dot.setLayoutParams(dLp);
        subRow.addView(dot);

        TextView tvState = new TextView(context);
        tvState.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvState.setTypeface(Typeface.DEFAULT_BOLD);
        tvState.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        tvState.setSingleLine(true);
        theme.applyTabularNums(tvState);
        subRow.addView(tvState);

        textCol.addView(subRow);
        tile.addView(textCol);

        if (isBle) {
            bleStatusDot = dot;
            tvBleStatusText = tvState;
        } else {
            modelStatusDot = dot;
            tvModelStatusText = tvState;
        }
        return tile;
    }

    private void showQuickOcrPicker() {
        String[] options = {"拍照识别检验报告单", "拍照识别影像检查报告", "从相册选择报告图片"};
        new AlertDialog.Builder(context)
                .setTitle("拍报告 OCR")
                .setItems(options, (d, which) -> {
                    AppCoordinator.PhotoOcrCallback cb = new AppCoordinator.PhotoOcrCallback() {
                        @Override
                        public void onOcrSuccess(String extractedText) {
                            coordinator.getSession().addPendingOcrText(extractedText);
                            coordinator.switchTab(AppCoordinator.TAB_DOC);
                            coordinator.refreshAllTabs();
                            coordinator.toast("报告识别完成，已加入文书素材");
                        }

                        @Override
                        public void onOcrError(String message) {
                            coordinator.toast(message);
                        }
                    };
                    if (which == 0) {
                        coordinator.launchCameraOcr("数值检验单", cb);
                    } else if (which == 1) {
                        coordinator.launchCameraOcr("图文检查报告", cb);
                    } else {
                        coordinator.launchGalleryOcr("数值检验单", cb);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    public void refresh() {
        long nowMs = System.currentTimeMillis();
        coordinator.getStore().refreshDischargeRetention(nowMs);

        // Greeting
        String docName = coordinator.getPrefs().getString("doctor_name", "").trim();
        String docDept = coordinator.getPrefs().getString("doctor_dept", "").trim();
        if (!docName.isEmpty() && !docDept.isEmpty()) {
            tvGreeting.setText(docName + " · " + docDept);
        } else if (!docName.isEmpty()) {
            tvGreeting.setText(docName + " · 今日查房");
        } else if (!docDept.isEmpty()) {
            tvGreeting.setText(docDept + " · 今日查房");
        } else {
            tvGreeting.setText("今日查房");
        }
        tvDate.setText(PatientStore.todayDateLabel());

        // Statistics via YellowMarkEngine
        List<PatientRecord> records = coordinator.getStore().getPatientRecords();
        YellowMarkEngine.Statistics stats = YellowMarkEngine.aggregateStatistics(records);
        tvStatAdmitted.setText(String.valueOf(stats.admittedTotal));
        tvStatPendingDocs.setText(String.valueOf(stats.docsWithPendingMarks));
        tvStatPendingMarks.setText(String.valueOf(stats.totalPendingYellowMarks));

        // Quick actions re-tint for theme accent switches
        rebuildQuickGrid();

        // Status strip
        refreshBleSnapshot(coordinator.getBleSession().getSnapshot());
        AppCoordinator.ApiConfig api = coordinator.getApiConfig();
        boolean keyReady = !api.apiKey.trim().isEmpty();
        tvModelStatusText.setText(api.preset.displayName);
        modelStatusDot.setBackground(theme.rounded(
                keyReady ? UiTheme.COLOR_GREEN_DOT : UiTheme.COLOR_AMBER_TEXT, 999));

        renderFilters();
        renderPatientList();
    }

    public void refreshBleSnapshot(BleSessionManager.SessionSnapshot snapshot) {
        if (tvBleStatusText == null || bleStatusDot == null) return;
        switch (snapshot.state) {
            case TYPING:
                tvBleStatusText.setText("打字中 " + snapshot.getTypingProgressPercent() + "%");
                bleStatusDot.setBackground(theme.rounded(theme.accentColor(), 999));
                break;
            case CONNECTED:
                tvBleStatusText.setText("已连待命");
                bleStatusDot.setBackground(theme.rounded(UiTheme.COLOR_GREEN_DOT, 999));
                break;
            case CONNECTING:
                tvBleStatusText.setText("搜索连接中");
                bleStatusDot.setBackground(theme.rounded(UiTheme.COLOR_AMBER_TEXT, 999));
                break;
            case ERROR:
                tvBleStatusText.setText("连接异常");
                bleStatusDot.setBackground(theme.rounded(UiTheme.COLOR_RED_SOLID, 999));
                break;
            case DISCONNECTED:
            default:
                tvBleStatusText.setText("未连接");
                bleStatusDot.setBackground(theme.rounded(UiTheme.COLOR_TEXT_MUTED, 999));
                break;
        }
    }

    private void renderFilters() {
        filterRow.removeAllViews();
        String[][] filters = {
                {FILTER_ALL, "全部"},
                {FILTER_ADMITTED, "在院"},
                {FILTER_PENDING, "待核"},
                {FILTER_DISCHARGED, "已出院"}
        };
        for (int i = 0; i < filters.length; i++) {
            final String key = filters[i][0];
            final String label = filters[i][1];
            TextView pill = theme.makeFilterPill(label, key.equals(currentFilter));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = theme.dp(8);
            pill.setLayoutParams(lp);
            pill.setOnClickListener(v -> {
                currentFilter = key;
                renderFilters();
                renderPatientList();
            });
            filterRow.addView(pill);
        }
    }

    private void renderPatientList() {
        patientListContainer.removeAllViews();
        long nowMs = System.currentTimeMillis();
        List<PatientRecord> records = coordinator.getStore().getPatientRecords();
        String kw = searchQuery.toLowerCase(Locale.ROOT);
        int shown = 0;

        for (PatientRecord record : records) {
            int pendingTotal = computePendingMarks(record);
            if (FILTER_ADMITTED.equals(currentFilter) && record.isDischarged()) continue;
            if (FILTER_DISCHARGED.equals(currentFilter) && !record.isDischarged()) continue;
            if (FILTER_PENDING.equals(currentFilter) && pendingTotal == 0) continue;

            if (!kw.isEmpty()) {
                String hay = (record.bedNo + " " + record.name + " " + record.admNo + " " + record.diagnosis)
                        .toLowerCase(Locale.ROOT);
                if (!hay.contains(kw)) continue;
            }
            shown++;
            patientListContainer.addView(buildPatientCard(record, pendingTotal, nowMs));
        }

        if (shown == 0) {
            LinearLayout empty = theme.makeCard();
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(theme.dp(16), theme.dp(28), theme.dp(16), theme.dp(28));
            TextView tv = theme.makeMutedLabel("当前筛选条件下暂无患者记录");
            empty.addView(tv);
            patientListContainer.addView(empty);
        }
    }

    private int computePendingMarks(PatientRecord record) {
        int total = YellowMarkEngine.countPending(record.draftText);
        if (record.docTypeDrafts != null) {
            for (String draft : record.docTypeDrafts.values()) {
                total += YellowMarkEngine.countPending(draft);
            }
        }
        if (record.records != null) {
            for (int i = 0; i < record.records.size(); i++) {
                total += YellowMarkEngine.countPending(record.records.get(i).content);
            }
        }
        return total;
    }

    private View buildPatientCard(PatientRecord record, int pendingTotal, long nowMs) {
        LinearLayout card = theme.makeCard();
        boolean isDischarged = record.isDischarged();
        PatientStore.Patient active = coordinator.getActivePatient();
        boolean isCurrent = active != null && record.id.equals(active.id);

        LinearLayout topRow = new LinearLayout(context);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        // Bed number block (large tabular-nums)
        TextView tvBed = new TextView(context);
        tvBed.setText(record.bedNo.isEmpty() ? "--" : record.bedNo);
        tvBed.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        tvBed.setTypeface(Typeface.DEFAULT_BOLD);
        tvBed.setTextColor(isDischarged ? UiTheme.COLOR_TEXT_MUTED : (isCurrent ? theme.accentColor() : UiTheme.COLOR_TEXT_PRIMARY));
        theme.applyTabularNums(tvBed);
        LinearLayout.LayoutParams bedLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bedLp.rightMargin = theme.dp(10);
        tvBed.setLayoutParams(bedLp);
        topRow.addView(tvBed);

        // Name / gender / age
        LinearLayout infoCol = new LinearLayout(context);
        infoCol.setOrientation(LinearLayout.VERTICAL);
        infoCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        StringBuilder nameLine = new StringBuilder(record.name.isEmpty() ? "未命名患者" : record.name);
        if (!record.gender.isEmpty() || !record.age.isEmpty()) {
            nameLine.append("  ");
            if (!record.gender.isEmpty()) nameLine.append(record.gender);
            if (!record.gender.isEmpty() && !record.age.isEmpty()) nameLine.append(" · ");
            if (!record.age.isEmpty()) nameLine.append(record.age);
        }
        TextView tvName = new TextView(context);
        tvName.setText(nameLine.toString());
        tvName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tvName.setTypeface(Typeface.DEFAULT_BOLD);
        tvName.setTextColor(isDischarged ? UiTheme.COLOR_TEXT_SECONDARY : UiTheme.COLOR_TEXT_PRIMARY);
        theme.applyTabularNums(tvName);
        infoCol.addView(tvName);

        String diagText = record.diagnosis.isEmpty() ? "待明确诊断" : record.diagnosis;
        String meta = record.admNo.isEmpty() ? diagText : (diagText + " · " + record.admNo);
        TextView tvMeta = theme.makeSecondaryLabel(meta);
        tvMeta.setPadding(0, theme.dp(2), 0, 0);
        theme.applyTabularNums(tvMeta);
        infoCol.addView(tvMeta);
        topRow.addView(infoCol);

        // Right action: Quick Mic for admitted, or Recall for discharged
        if (!isDischarged) {
            LinearLayout micBtn = new LinearLayout(context);
            micBtn.setGravity(Gravity.CENTER);
            micBtn.setBackground(theme.subtleSurfaceDrawable(UiTheme.RADIUS_CONTROL));
            LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(theme.dp(36), theme.dp(36));
            mLp.leftMargin = theme.dp(8);
            micBtn.setLayoutParams(mLp);
            ImageView ivMic = UiIcons.makeIconView(context, UiIcons.Icon.MIC, 17, theme.accentColor());
            micBtn.addView(ivMic, new LinearLayout.LayoutParams(theme.dp(17), theme.dp(17)));
            micBtn.setOnClickListener(v -> {
                coordinator.setActivePatientById(record.id);
                coordinator.openRecorderModal(record.bedNo + " " + record.name + " · 快捷录音",
                        (segments, formattedText) -> {
                            coordinator.getSession().addPendingTranscriptSegments(segments);
                            coordinator.getSession().appendTranscriptText(formattedText);
                            coordinator.switchTab(AppCoordinator.TAB_DOC);
                            coordinator.refreshAllTabs();
                            coordinator.toast("录音转写已写入 " + record.name + " 文书素材");
                        });
            });
            topRow.addView(micBtn);
        } else {
            Button btnRecall = theme.makeCompactButton("召回住院", theme.accentSoftBg(), theme.accentColor());
            btnRecall.setOnClickListener(v -> {
                DischargePurgePolicy.recallPatient(record);
                coordinator.getStore().upsertPatientRecord(record);
                coordinator.setActivePatientById(record.id);
                coordinator.refreshAllTabs();
                coordinator.toast("已召回至在院列表：" + record.bedNo + " " + record.name);
            });
            topRow.addView(btnRecall);
        }
        card.addView(topRow);

        // Bottom badges row
        LinearLayout footRow = new LinearLayout(context);
        footRow.setOrientation(LinearLayout.HORIZONTAL);
        footRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = theme.dp(10);
        footRow.setLayoutParams(fLp);

        int docCount = record.records != null ? record.records.size() : 0;
        TextView docBadge = theme.makeBadge(docCount + " 份文书", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_SECONDARY);
        footRow.addView(docBadge);

        if (pendingTotal > 0) {
            TextView pendingBadge = theme.makeBadge(pendingTotal + " 处待核",
                    UiTheme.COLOR_AMBER_BG, UiTheme.COLOR_AMBER_TEXT);
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pLp.leftMargin = theme.dp(8);
            pendingBadge.setLayoutParams(pLp);
            footRow.addView(pendingBadge);
        }

        if (isDischarged) {
            int remDays = DischargePurgePolicy.remainingDays(record, nowMs);
            TextView tvRem = theme.makeMutedLabel("已出院 · " + remDays + " 天后自动清理");
            theme.applyTabularNums(tvRem);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rLp.leftMargin = theme.dp(8);
            tvRem.setLayoutParams(rLp);
            footRow.addView(tvRem);
        }

        card.addView(footRow);

        card.setOnClickListener(v -> {
            coordinator.setActivePatientById(record.id);
            coordinator.switchTab(AppCoordinator.TAB_DOC);
            coordinator.refreshAllTabs();
        });

        return card;
    }
}

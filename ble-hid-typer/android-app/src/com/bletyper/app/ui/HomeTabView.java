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
import com.bletyper.app.model.ClinicalReminderEngine;
import com.bletyper.app.model.ClinicalReminderEngine.ReminderItem;
import com.bletyper.app.model.PatientRecord;
import com.bletyper.app.model.YellowMarkEngine;
import com.bletyper.app.store.DischargePurgePolicy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Tab 1: Home / Ward Workbench (v0.7).
 * Integrates ClinicalReminderEngine documentation deadlines (VETO_RED & QC_AMBER) with click-to-jump
 * deep linking, Batch Ward Rounds quick action, per-patient reminder badges, and full zh/en i18n.
 */
public final class HomeTabView {

    private static final String FILTER_ALL = "all";
    private static final String FILTER_ADMITTED = "admitted";
    private static final String FILTER_PENDING = "pending";
    private static final String FILTER_DISCHARGED = "discharged";
    private static final int COLLAPSED_REMINDER_LIMIT = 5;

    private final Context context;
    private final AppCoordinator coordinator;
    private final UiTheme theme;

    private final ScrollView rootView;
    private TextView tvGreeting;
    private TextView tvDate;
    private TextView tvStatAdmitted;
    private TextView tvStatAdmittedLbl;
    private TextView tvStatPendingDocs;
    private TextView tvStatPendingDocsLbl;
    private TextView tvStatPendingMarks;
    private TextView tvStatPendingMarksLbl;

    // Documentation Deadlines card
    private LinearLayout deadlineCard;
    private TextView tvDeadlineTitle;
    private TextView tvDeadlineRedCount;
    private TextView tvDeadlineAmberCount;
    private LinearLayout deadlineListBox;
    private TextView tvDeadlineToggleMore;
    private boolean deadlinesExpanded = false;

    private TextView tvBleTitle;
    private TextView tvBleStatusText;
    private View bleStatusDot;
    private TextView tvModelTitle;
    private TextView tvModelStatusText;
    private View modelStatusDot;
    private EditText etSearch;
    private LinearLayout filterRow;
    private LinearLayout quickGrid;
    private LinearLayout patientListContainer;

    private String currentFilter = FILTER_ALL;
    private String searchQuery = "";
    private final Map<String, int[]> patientReminderCounts = new HashMap<>();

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

        // 2. Pure White Clinical Overview Card
        LinearLayout statsCard = theme.makeCard();
        LinearLayout statsRow = new LinearLayout(context);
        statsRow.setOrientation(LinearLayout.HORIZONTAL);
        statsRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView[] col1 = buildStatColumn(statsRow, "在院患者", UiTheme.COLOR_TEXT_PRIMARY);
        tvStatAdmitted = col1[0];
        tvStatAdmittedLbl = col1[1];
        addVerticalHairline(statsRow);
        TextView[] col2 = buildStatColumn(statsRow, "待核文书", UiTheme.COLOR_TEXT_PRIMARY);
        tvStatPendingDocs = col2[0];
        tvStatPendingDocsLbl = col2[1];
        addVerticalHairline(statsRow);
        TextView[] col3 = buildStatColumn(statsRow, "标黄待核", UiTheme.COLOR_AMBER_TEXT);
        tvStatPendingMarks = col3[0];
        tvStatPendingMarksLbl = col3[1];
        statsCard.addView(statsRow);
        col.addView(statsCard);

        // 3. Documentation Deadlines Card (auto-hidden when zero reminders)
        deadlineCard = buildDeadlineCard();
        deadlineCard.setVisibility(View.GONE);
        col.addView(deadlineCard);

        // 4. Equal-width 4-column Quick Actions (New Admit / Batch Rounds / Report OCR / Templates)
        quickGrid = new LinearLayout(context);
        quickGrid.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams qLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qLp.bottomMargin = theme.dp(12);
        quickGrid.setLayoutParams(qLp);
        rebuildQuickGrid();
        col.addView(quickGrid);

        // 5. Compact Device / Engine Status Strip
        LinearLayout statusRow = new LinearLayout(context);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.bottomMargin = theme.dp(16);
        statusRow.setLayoutParams(srLp);

        LinearLayout bleTile = buildStatusTile(UiIcons.Icon.BLUETOOTH, "硬件打字机", true);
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

        // 6. Search Box + Filter Pills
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

        // 7. Patient List Container
        patientListContainer = new LinearLayout(context);
        patientListContainer.setOrientation(LinearLayout.VERTICAL);
        col.addView(patientListContainer);

        return sv;
    }

    private LinearLayout buildDeadlineCard() {
        LinearLayout card = theme.makeCard();
        card.setPadding(theme.dp(14), theme.dp(12), theme.dp(14), theme.dp(12));

        LinearLayout head = new LinearLayout(context);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        ImageView ivClock = UiIcons.makeIconView(context, UiIcons.Icon.CLOCK, 16, UiTheme.COLOR_RED_TEXT);
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(theme.dp(16), theme.dp(16));
        icLp.rightMargin = theme.dp(6);
        ivClock.setLayoutParams(icLp);
        head.addView(ivClock);

        tvDeadlineTitle = theme.makeSectionTitle("病历书写时限提醒");
        tvDeadlineTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvDeadlineTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(tvDeadlineTitle);

        tvDeadlineRedCount = theme.makeBadge("0", UiTheme.COLOR_RED_BG, UiTheme.COLOR_RED_TEXT);
        tvDeadlineRedCount.setVisibility(View.GONE);
        head.addView(tvDeadlineRedCount);

        tvDeadlineAmberCount = theme.makeBadge("0", UiTheme.COLOR_AMBER_BG, UiTheme.COLOR_AMBER_TEXT);
        LinearLayout.LayoutParams acLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        acLp.leftMargin = theme.dp(6);
        tvDeadlineAmberCount.setLayoutParams(acLp);
        tvDeadlineAmberCount.setVisibility(View.GONE);
        head.addView(tvDeadlineAmberCount);
        card.addView(head);

        deadlineListBox = new LinearLayout(context);
        deadlineListBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlLp.topMargin = theme.dp(8);
        deadlineListBox.setLayoutParams(dlLp);
        card.addView(deadlineListBox);

        tvDeadlineToggleMore = theme.makeMutedLabel("");
        tvDeadlineToggleMore.setGravity(Gravity.CENTER);
        tvDeadlineToggleMore.setTypeface(Typeface.DEFAULT_BOLD);
        tvDeadlineToggleMore.setTextColor(theme.accentColor());
        tvDeadlineToggleMore.setPadding(0, theme.dp(8), 0, theme.dp(2));
        tvDeadlineToggleMore.setVisibility(View.GONE);
        tvDeadlineToggleMore.setOnClickListener(v -> {
            deadlinesExpanded = !deadlinesExpanded;
            refresh();
        });
        card.addView(tvDeadlineToggleMore);

        return card;
    }

    private void renderDeadlines(List<PatientRecord> records, long nowMs) {
        String lang = coordinator.getAppLanguage();
        patientReminderCounts.clear();

        List<ReminderItem> all = new ArrayList<>(ClinicalReminderEngine.evaluateAll(records, nowMs));
        int redTotal = 0;
        int amberTotal = 0;
        for (ReminderItem item : all) {
            int[] counts = patientReminderCounts.get(item.patientId);
            if (counts == null) {
                counts = new int[2];
                patientReminderCounts.put(item.patientId, counts);
            }
            if (item.severity == ClinicalReminderEngine.Severity.VETO_RED) {
                redTotal++;
                counts[0]++;
            } else {
                amberTotal++;
                counts[1]++;
            }
        }

        if (all.isEmpty()) {
            deadlineCard.setVisibility(View.GONE);
            return;
        }

        // Sort: VETO_RED first, then most urgent (smallest remainingHours) first
        Collections.sort(all, (a, b) -> {
            int sevA = a.severity == ClinicalReminderEngine.Severity.VETO_RED ? 0 : 1;
            int sevB = b.severity == ClinicalReminderEngine.Severity.VETO_RED ? 0 : 1;
            if (sevA != sevB) return Integer.compare(sevA, sevB);
            return Double.compare(a.remainingHours, b.remainingHours);
        });

        deadlineCard.setVisibility(View.VISIBLE);
        tvDeadlineTitle.setText(UiI18n.pick(lang, "病历书写时限提醒", "Documentation Deadlines"));

        if (redTotal > 0) {
            tvDeadlineRedCount.setVisibility(View.VISIBLE);
            tvDeadlineRedCount.setText(UiI18n.pick(lang, redTotal + " 红线", redTotal + " Veto"));
        } else {
            tvDeadlineRedCount.setVisibility(View.GONE);
        }
        if (amberTotal > 0) {
            tvDeadlineAmberCount.setVisibility(View.VISIBLE);
            tvDeadlineAmberCount.setText(UiI18n.pick(lang, amberTotal + " 质控", amberTotal + " QC"));
        } else {
            tvDeadlineAmberCount.setVisibility(View.GONE);
        }

        deadlineListBox.removeAllViews();
        int limit = deadlinesExpanded ? all.size() : Math.min(COLLAPSED_REMINDER_LIMIT, all.size());
        for (int i = 0; i < limit; i++) {
            final ReminderItem item = all.get(i);
            boolean isRed = item.severity == ClinicalReminderEngine.Severity.VETO_RED;

            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(theme.rounded(
                    isRed ? UiTheme.COLOR_RED_BG : UiTheme.COLOR_AMBER_BG,
                    8,
                    isRed ? Color.parseColor("#FECACA") : UiTheme.COLOR_AMBER_BORDER,
                    1));
            row.setPadding(theme.dp(10), theme.dp(8), theme.dp(10), theme.dp(8));
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rLp.topMargin = theme.dp(6);
            row.setLayoutParams(rLp);

            View dot = new View(context);
            dot.setBackground(theme.rounded(isRed ? UiTheme.COLOR_RED_SOLID : UiTheme.COLOR_AMBER_TEXT, 999));
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(theme.dp(7), theme.dp(7));
            dLp.rightMargin = theme.dp(8);
            dot.setLayoutParams(dLp);
            row.addView(dot);

            LinearLayout textCol = new LinearLayout(context);
            textCol.setOrientation(LinearLayout.VERTICAL);
            textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView tvRowTitle = new TextView(context);
            tvRowTitle.setText(item.patientLabel + " · " + UiI18n.reminderTitle(item, lang));
            tvRowTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            tvRowTitle.setTypeface(Typeface.DEFAULT_BOLD);
            tvRowTitle.setTextColor(isRed ? UiTheme.COLOR_RED_TEXT : UiTheme.COLOR_AMBER_TEXT);
            tvRowTitle.setSingleLine(true);
            textCol.addView(tvRowTitle);

            TextView tvRowMeta = new TextView(context);
            tvRowMeta.setText((isRed ? UiI18n.t(lang, "deadline_veto_red") : UiI18n.t(lang, "deadline_qc_amber"))
                    + " · " + UiI18n.docTitleById(item.targetDocTypeId, lang));
            tvRowMeta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            tvRowMeta.setTextColor(UiTheme.COLOR_TEXT_SECONDARY);
            tvRowMeta.setSingleLine(true);
            textCol.addView(tvRowMeta);
            row.addView(textCol);

            TextView tvHours = theme.makeBadge(
                    UiI18n.formatReminderHoursCompact(item, lang),
                    Color.WHITE,
                    isRed ? UiTheme.COLOR_RED_TEXT : UiTheme.COLOR_AMBER_TEXT);
            LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hLp.leftMargin = theme.dp(6);
            tvHours.setLayoutParams(hLp);
            row.addView(tvHours);

            row.setOnClickListener(v -> coordinator.navigateToPatientDocType(item.patientId, item.targetDocTypeId));
            deadlineListBox.addView(row);
        }

        if (all.size() > COLLAPSED_REMINDER_LIMIT) {
            tvDeadlineToggleMore.setVisibility(View.VISIBLE);
            tvDeadlineToggleMore.setTextColor(theme.accentColor());
            tvDeadlineToggleMore.setText(deadlinesExpanded
                    ? UiI18n.pick(lang, "收起时限提醒", "Collapse Deadlines")
                    : UiI18n.pick(lang,
                            "展开全部 " + all.size() + " 条提醒",
                            "Show All " + all.size() + " Deadlines"));
        } else {
            tvDeadlineToggleMore.setVisibility(View.GONE);
        }
    }

    private TextView[] buildStatColumn(LinearLayout parent, String label, int valueColor) {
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
        return new TextView[]{tvVal, tvLbl};
    }

    private void addVerticalHairline(LinearLayout parent) {
        View v = new View(context);
        v.setBackgroundColor(UiTheme.COLOR_BORDER_SUBTLE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.max(1, theme.dp(1)), theme.dp(32));
        parent.addView(v, lp);
    }

    private void rebuildQuickGrid() {
        String lang = coordinator.getAppLanguage();
        quickGrid.removeAllViews();
        addQuickAction(UiIcons.Icon.USER_PLUS, UiI18n.pick(lang, "新入院", "New Admit"), true,
                () -> coordinator.openAdmissionModal());
        addQuickAction(UiIcons.Icon.MIC, UiI18n.pick(lang, "统一查房", "Batch Rounds"), true,
                () -> coordinator.openBatchRoundModal());
        addQuickAction(UiIcons.Icon.CAMERA, UiI18n.pick(lang, "拍报告", "Report OCR"), false,
                this::showQuickOcrPicker);
        addQuickAction(UiIcons.Icon.TEMPLATE, UiI18n.pick(lang, "病种模板", "Templates"), false, () -> {
            coordinator.switchTab(AppCoordinator.TAB_LIBRARY);
            coordinator.switchLibrarySection(2);
        });
    }

    private void addQuickAction(UiIcons.Icon icon, String label, boolean accentHighlight, Runnable onClick) {
        LinearLayout tile = new LinearLayout(context);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(theme.cardDrawable());
        tile.setPadding(theme.dp(6), theme.dp(12), theme.dp(6), theme.dp(12));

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
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        tv.setSingleLine(true);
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
            tvBleTitle = tvTitle;
            bleStatusDot = dot;
            tvBleStatusText = tvState;
        } else {
            tvModelTitle = tvTitle;
            modelStatusDot = dot;
            tvModelStatusText = tvState;
        }
        return tile;
    }

    private void showQuickOcrPicker() {
        String lang = coordinator.getAppLanguage();
        String[] options = {
                UiI18n.pick(lang, "拍照识别检验报告单", "Camera: Lab Panel"),
                UiI18n.pick(lang, "拍照识别影像检查报告", "Camera: Imaging Report"),
                UiI18n.pick(lang, "从相册选择报告图片", "Gallery: Pick Report Image")
        };
        new AlertDialog.Builder(context)
                .setTitle(UiI18n.pick(lang, "拍报告 OCR", "Report OCR"))
                .setItems(options, (d, which) -> {
                    AppCoordinator.PhotoOcrCallback cb = new AppCoordinator.PhotoOcrCallback() {
                        @Override
                        public void onOcrSuccess(String extractedText) {
                            coordinator.getSession().addPendingOcrText(extractedText);
                            coordinator.switchTab(AppCoordinator.TAB_DOC);
                            coordinator.refreshAllTabs();
                            coordinator.toast(UiI18n.pick(lang, "报告识别完成，已加入文书素材", "OCR extract added"));
                        }

                        @Override
                        public void onOcrError(String message) {
                            coordinator.toast(message);
                        }
                    };
                    if (which == 0) coordinator.launchCameraOcr("数值检验单", cb);
                    else if (which == 1) coordinator.launchCameraOcr("图文检查报告", cb);
                    else coordinator.launchGalleryOcr("数值检验单", cb);
                })
                .setNegativeButton(UiI18n.t(lang, "cancel"), null)
                .show();
    }

    public void refresh() {
        String lang = coordinator.getAppLanguage();
        long nowMs = System.currentTimeMillis();
        coordinator.getStore().refreshDischargeRetention(nowMs);

        String docName = coordinator.getPrefs().getString("doctor_name", "").trim();
        String docDept = coordinator.getPrefs().getString("doctor_dept", "").trim();
        String defaultGreet = UiI18n.pick(lang, "今日查房", "Ward Rounds");
        if (!docName.isEmpty() && !docDept.isEmpty()) {
            tvGreeting.setText(docName + " · " + docDept);
        } else if (!docName.isEmpty()) {
            tvGreeting.setText(docName + " · " + defaultGreet);
        } else if (!docDept.isEmpty()) {
            tvGreeting.setText(docDept + " · " + defaultGreet);
        } else {
            tvGreeting.setText(defaultGreet);
        }
        tvDate.setText(UiI18n.isEn(lang)
                ? (PatientStore.todayIsoDate() + " · Inpatient Clinical Workbench")
                : (PatientStore.todayDateLabel() + " · 住院临床工作台"));

        tvStatAdmittedLbl.setText(UiI18n.pick(lang, "在院患者", "Admitted"));
        tvStatPendingDocsLbl.setText(UiI18n.pick(lang, "待核文书", "Pending Notes"));
        tvStatPendingMarksLbl.setText(UiI18n.pick(lang, "标黄待核", "To Verify"));
        tvBleTitle.setText(UiI18n.pick(lang, "硬件打字机", "HID Typer"));
        tvModelTitle.setText(UiI18n.pick(lang, "大模型", "AI Model"));
        etSearch.setHint(UiI18n.pick(lang,
                "搜索床号、姓名、住院号或诊断",
                "Search bed, name, admission ID, or diagnosis"));

        List<PatientRecord> records = coordinator.getStore().getPatientRecords();
        YellowMarkEngine.Statistics stats = YellowMarkEngine.aggregateStatistics(records);
        tvStatAdmitted.setText(String.valueOf(stats.admittedTotal));
        tvStatPendingDocs.setText(String.valueOf(stats.docsWithPendingMarks));
        tvStatPendingMarks.setText(String.valueOf(stats.totalPendingYellowMarks));

        renderDeadlines(records, nowMs);
        rebuildQuickGrid();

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
        String lang = coordinator.getAppLanguage();
        switch (snapshot.state) {
            case TYPING:
                tvBleStatusText.setText(UiI18n.pick(lang,
                        "打字中 " + snapshot.getTypingProgressPercent() + "%",
                        "Typing " + snapshot.getTypingProgressPercent() + "%"));
                bleStatusDot.setBackground(theme.rounded(theme.accentColor(), 999));
                break;
            case CONNECTED:
                tvBleStatusText.setText(UiI18n.pick(lang, "已连待命", "Connected"));
                bleStatusDot.setBackground(theme.rounded(UiTheme.COLOR_GREEN_DOT, 999));
                break;
            case CONNECTING:
                tvBleStatusText.setText(UiI18n.pick(lang, "搜索连接中", "Scanning..."));
                bleStatusDot.setBackground(theme.rounded(UiTheme.COLOR_AMBER_TEXT, 999));
                break;
            case ERROR:
                tvBleStatusText.setText(UiI18n.pick(lang, "连接异常", "Error"));
                bleStatusDot.setBackground(theme.rounded(UiTheme.COLOR_RED_SOLID, 999));
                break;
            case DISCONNECTED:
            default:
                tvBleStatusText.setText(UiI18n.pick(lang, "未连接", "Offline"));
                bleStatusDot.setBackground(theme.rounded(UiTheme.COLOR_TEXT_MUTED, 999));
                break;
        }
    }

    private void renderFilters() {
        String lang = coordinator.getAppLanguage();
        filterRow.removeAllViews();
        String[][] filters = {
                {FILTER_ALL, UiI18n.pick(lang, "全部", "All")},
                {FILTER_ADMITTED, UiI18n.pick(lang, "在院", "Admitted")},
                {FILTER_PENDING, UiI18n.pick(lang, "待核", "To Verify")},
                {FILTER_DISCHARGED, UiI18n.pick(lang, "已出院", "Discharged")}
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
        String lang = coordinator.getAppLanguage();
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
            patientListContainer.addView(buildPatientCard(record, pendingTotal, nowMs, lang));
        }

        if (shown == 0) {
            LinearLayout empty = theme.makeCard();
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(theme.dp(16), theme.dp(28), theme.dp(16), theme.dp(28));
            empty.addView(theme.makeMutedLabel(UiI18n.pick(lang,
                    "当前筛选条件下暂无患者记录",
                    "No patient records match this filter")));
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

    private View buildPatientCard(PatientRecord record, int pendingTotal, long nowMs, String lang) {
        LinearLayout card = theme.makeCard();
        boolean isDischarged = record.isDischarged();
        PatientStore.Patient active = coordinator.getActivePatient();
        boolean isCurrent = active != null && record.id.equals(active.id);

        LinearLayout topRow = new LinearLayout(context);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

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

        LinearLayout infoCol = new LinearLayout(context);
        infoCol.setOrientation(LinearLayout.VERTICAL);
        infoCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        StringBuilder nameLine = new StringBuilder(
                record.name.isEmpty() ? UiI18n.pick(lang, "未命名患者", "Unnamed") : record.name);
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

        String diagText = record.diagnosis.isEmpty() ? UiI18n.pick(lang, "待明确诊断", "Pending Dx") : record.diagnosis;
        String meta = record.admNo.isEmpty() ? diagText : (diagText + " · " + record.admNo);
        TextView tvMeta = theme.makeSecondaryLabel(meta);
        tvMeta.setPadding(0, theme.dp(2), 0, 0);
        theme.applyTabularNums(tvMeta);
        infoCol.addView(tvMeta);
        topRow.addView(infoCol);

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
                coordinator.openRecorderModal(
                        record.bedNo + " " + record.name + " · " + UiI18n.pick(lang, "快捷录音", "Quick Record"),
                        "daily_progress",
                        (segments, formattedText) -> {
                            coordinator.getSession().addPendingTranscriptSegments(segments);
                            coordinator.getSession().appendTranscriptText(formattedText);
                            coordinator.switchTab(AppCoordinator.TAB_DOC);
                            coordinator.refreshAllTabs();
                            coordinator.toast(UiI18n.pick(lang,
                                    "录音转写已写入 " + record.name + " 文书素材",
                                    "Transcript added for " + record.name));
                        });
            });
            topRow.addView(micBtn);
        } else {
            Button btnRecall = theme.makeCompactButton(
                    UiI18n.pick(lang, "召回住院", "Recall"),
                    theme.accentSoftBg(), theme.accentColor());
            btnRecall.setOnClickListener(v -> {
                DischargePurgePolicy.recallPatient(record);
                coordinator.getStore().upsertPatientRecord(record);
                coordinator.setActivePatientById(record.id);
                coordinator.refreshAllTabs();
                coordinator.toast(UiI18n.pick(lang, "已召回至在院列表：", "Recalled: ") + record.bedNo + " " + record.name);
            });
            topRow.addView(btnRecall);
        }
        card.addView(topRow);

        // Bottom badges row: doc count, pending yellow marks, red/amber reminder badges, severity
        LinearLayout footRow = new LinearLayout(context);
        footRow.setOrientation(LinearLayout.HORIZONTAL);
        footRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = theme.dp(10);
        footRow.setLayoutParams(fLp);

        int docCount = record.records != null ? record.records.size() : 0;
        footRow.addView(theme.makeBadge(
                UiI18n.pick(lang, docCount + " 份文书", docCount + " Notes"),
                UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_SECONDARY));

        if (pendingTotal > 0) {
            TextView pendingBadge = theme.makeBadge(
                    UiI18n.pick(lang, pendingTotal + " 处待核", pendingTotal + " Verify"),
                    UiTheme.COLOR_AMBER_BG, UiTheme.COLOR_AMBER_TEXT);
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pLp.leftMargin = theme.dp(6);
            pendingBadge.setLayoutParams(pLp);
            footRow.addView(pendingBadge);
        }

        int[] remCounts = patientReminderCounts.get(record.id);
        if (remCounts != null && remCounts[0] > 0) {
            TextView redBadge = theme.makeBadge(
                    UiI18n.pick(lang, remCounts[0] + " 红线", remCounts[0] + " Veto"),
                    UiTheme.COLOR_RED_BG, UiTheme.COLOR_RED_TEXT);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rLp.leftMargin = theme.dp(6);
            redBadge.setLayoutParams(rLp);
            footRow.addView(redBadge);
        }
        if (remCounts != null && remCounts[1] > 0) {
            TextView amberBadge = theme.makeBadge(
                    UiI18n.pick(lang, remCounts[1] + " 提醒", remCounts[1] + " QC"),
                    UiTheme.COLOR_AMBER_BG, UiTheme.COLOR_AMBER_TEXT);
            LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            aLp.leftMargin = theme.dp(6);
            amberBadge.setLayoutParams(aLp);
            footRow.addView(amberBadge);
        }

        if (isDischarged) {
            int remDays = DischargePurgePolicy.remainingDays(record, nowMs);
            TextView tvRem = theme.makeMutedLabel(UiI18n.pick(lang,
                    "已出院 · " + remDays + " 天后自动清理",
                    "Discharged · purges in " + remDays + "d"));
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

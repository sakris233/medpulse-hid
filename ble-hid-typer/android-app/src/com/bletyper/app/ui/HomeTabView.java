package com.bletyper.app.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.bletyper.app.PatientStore;
import com.bletyper.app.ble.BleSessionManager;
import com.bletyper.app.model.ClinicalReminderEngine;
import com.bletyper.app.model.ClinicalReminderEngine.PatientFilter;
import com.bletyper.app.model.ClinicalReminderEngine.ReminderItem;
import com.bletyper.app.model.ClinicalReminderEngine.SortOrder;
import com.bletyper.app.model.PatientRecord;
import com.bletyper.app.model.PatientReminderSummary;
import com.bletyper.app.model.YellowMarkEngine;
import com.bletyper.app.store.DischargePurgePolicy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Tab 1: Home / Ward Workbench (v0.8).
 * Features per-patient aggregated documentation reminders, default 2-column compact bed grid
 * (with Grid/List toggle), 5 scrollable clinical filter pills, instant search, urgency/bed
 * sorting, and star pinning ("My Beds") built for 30+ ward patients.
 */
public final class HomeTabView {

    private static final int COLLAPSED_PENDING_PATIENTS = 4;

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

    // Per-patient aggregated reminder summary card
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

    // 30+ patient management toolbar
    private EditText etSearch;
    private TextView tvSortToggle;
    private LinearLayout btnLayoutToggle;
    private ImageView ivLayoutToggle;
    private TextView tvLayoutToggle;
    private LinearLayout filterRow;
    private LinearLayout quickGrid;
    private LinearLayout patientListContainer;

    private PatientFilter currentFilter = PatientFilter.ALL;
    private SortOrder currentSort = SortOrder.URGENCY;
    private boolean gridLayoutMode = true;
    private String searchQuery = "";
    private final Map<String, PatientReminderSummary> summaryByPatientId = new HashMap<>();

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

        // 3. Per-Patient Aggregated Documentation Reminders Card
        deadlineCard = buildDeadlineCard();
        deadlineCard.setVisibility(View.GONE);
        col.addView(deadlineCard);

        // 4. Equal-width 4-column Quick Actions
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
        srLp.bottomMargin = theme.dp(14);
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

        // 6. Search + Sort + Grid/List Toggle Row
        LinearLayout searchBarRow = new LinearLayout(context);
        searchBarRow.setOrientation(LinearLayout.HORIZONTAL);
        searchBarRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbLp.bottomMargin = theme.dp(8);
        searchBarRow.setLayoutParams(sbLp);

        LinearLayout searchWrap = new LinearLayout(context);
        searchWrap.setOrientation(LinearLayout.HORIZONTAL);
        searchWrap.setGravity(Gravity.CENTER_VERTICAL);
        searchWrap.setBackground(theme.cardDrawable());
        searchWrap.setPadding(theme.dp(10), theme.dp(2), theme.dp(10), theme.dp(2));
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        swLp.rightMargin = theme.dp(6);
        searchWrap.setLayoutParams(swLp);

        ImageView ivSearch = UiIcons.makeIconView(context, UiIcons.Icon.SEARCH, 16, UiTheme.COLOR_TEXT_MUTED);
        LinearLayout.LayoutParams isLp = new LinearLayout.LayoutParams(theme.dp(16), theme.dp(16));
        isLp.rightMargin = theme.dp(6);
        ivSearch.setLayoutParams(isLp);
        searchWrap.addView(ivSearch);

        etSearch = new EditText(context);
        etSearch.setHintTextColor(UiTheme.COLOR_TEXT_MUTED);
        etSearch.setSingleLine(true);
        etSearch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        etSearch.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        etSearch.setBackground(null);
        etSearch.setPadding(0, theme.dp(8), 0, theme.dp(8));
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
        searchBarRow.addView(searchWrap);

        tvSortToggle = new TextView(context);
        tvSortToggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tvSortToggle.setTypeface(Typeface.DEFAULT_BOLD);
        tvSortToggle.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        tvSortToggle.setBackground(theme.cardDrawable());
        tvSortToggle.setPadding(theme.dp(9), theme.dp(9), theme.dp(9), theme.dp(9));
        tvSortToggle.setSingleLine(true);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.rightMargin = theme.dp(6);
        tvSortToggle.setLayoutParams(stLp);
        tvSortToggle.setOnClickListener(v -> {
            currentSort = (currentSort == SortOrder.URGENCY) ? SortOrder.BED : SortOrder.URGENCY;
            updateToolbarLabels();
            renderPatientList();
        });
        searchBarRow.addView(tvSortToggle);

        btnLayoutToggle = new LinearLayout(context);
        btnLayoutToggle.setOrientation(LinearLayout.HORIZONTAL);
        btnLayoutToggle.setGravity(Gravity.CENTER_VERTICAL);
        btnLayoutToggle.setBackground(theme.cardDrawable());
        btnLayoutToggle.setPadding(theme.dp(8), theme.dp(8), theme.dp(8), theme.dp(8));
        ivLayoutToggle = UiIcons.makeIconView(context, UiIcons.Icon.GRID, 14, theme.accentColor());
        LinearLayout.LayoutParams ilLp = new LinearLayout.LayoutParams(theme.dp(14), theme.dp(14));
        ilLp.rightMargin = theme.dp(4);
        ivLayoutToggle.setLayoutParams(ilLp);
        btnLayoutToggle.addView(ivLayoutToggle);

        tvLayoutToggle = new TextView(context);
        tvLayoutToggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tvLayoutToggle.setTypeface(Typeface.DEFAULT_BOLD);
        tvLayoutToggle.setTextColor(theme.accentColor());
        tvLayoutToggle.setSingleLine(true);
        btnLayoutToggle.addView(tvLayoutToggle);
        btnLayoutToggle.setOnClickListener(v -> {
            gridLayoutMode = !gridLayoutMode;
            updateToolbarLabels();
            renderPatientList();
        });
        searchBarRow.addView(btnLayoutToggle);
        col.addView(searchBarRow);

        // 7. 1-Row Horizontally Scrollable Filter Pills
        HorizontalScrollView filterScroll = new HorizontalScrollView(context);
        filterScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout.LayoutParams frLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        frLp.bottomMargin = theme.dp(10);
        filterScroll.setLayoutParams(frLp);
        filterRow = new LinearLayout(context);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        filterScroll.addView(filterRow);
        col.addView(filterScroll);

        // 8. Patient Grid / List Container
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

        tvDeadlineTitle = theme.makeSectionTitle("");
        tvDeadlineTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        theme.applyTabularNums(tvDeadlineTitle);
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

    private void renderPerPatientDeadlines(List<PatientRecord> records, long nowMs) {
        String lang = coordinator.getAppLanguage();
        summaryByPatientId.clear();

        List<PatientReminderSummary> allSummaries = ClinicalReminderEngine.summarizePatients(records, nowMs);
        List<PatientReminderSummary> pendingPatients = new ArrayList<>();
        int redTotal = 0;
        int yellowTotal = 0;

        for (PatientReminderSummary summary : allSummaries) {
            summaryByPatientId.put(summary.patientId, summary);
            if (summary.totalPendingCount > 0) {
                pendingPatients.add(summary);
                redTotal += summary.redCount;
                yellowTotal += summary.yellowCount;
            }
        }

        if (pendingPatients.isEmpty()) {
            deadlineCard.setVisibility(View.GONE);
            return;
        }

        ClinicalReminderEngine.sortSummaries(pendingPatients, SortOrder.URGENCY, true);

        deadlineCard.setVisibility(View.VISIBLE);
        tvDeadlineTitle.setText(UiI18n.pick(lang,
                "待写病人 " + pendingPatients.size() + " 人",
                pendingPatients.size() + " Patients Pending"));

        if (redTotal > 0) {
            tvDeadlineRedCount.setVisibility(View.VISIBLE);
            tvDeadlineRedCount.setText(UiI18n.pick(lang, "红线 " + redTotal, redTotal + " Veto"));
        } else {
            tvDeadlineRedCount.setVisibility(View.GONE);
        }
        if (yellowTotal > 0) {
            tvDeadlineAmberCount.setVisibility(View.VISIBLE);
            tvDeadlineAmberCount.setText(UiI18n.pick(lang, "黄灯 " + yellowTotal, yellowTotal + " QC"));
        } else {
            tvDeadlineAmberCount.setVisibility(View.GONE);
        }

        deadlineListBox.removeAllViews();
        int limit = deadlinesExpanded ? pendingPatients.size()
                : Math.min(COLLAPSED_PENDING_PATIENTS, pendingPatients.size());
        for (int i = 0; i < limit; i++) {
            final PatientReminderSummary s = pendingPatients.get(i);
            boolean isRed = s.highestSeverity == PatientReminderSummary.HighestSeverity.RED;
            ReminderItem urgent = s.mostUrgentItem;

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

            String patLabel = (s.bed.isEmpty() ? "" : (s.bed + " ")) + s.name;
            TextView tvRowTitle = new TextView(context);
            tvRowTitle.setText(patLabel.trim());
            tvRowTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            tvRowTitle.setTypeface(Typeface.DEFAULT_BOLD);
            tvRowTitle.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
            theme.applyTabularNums(tvRowTitle);
            tvRowTitle.setSingleLine(true);
            textCol.addView(tvRowTitle);

            String urgentText = urgent != null
                    ? (UiI18n.reminderTitle(urgent, lang) + " · " + UiI18n.formatReminderHoursCompact(urgent, lang))
                    : "";
            TextView tvRowMeta = new TextView(context);
            tvRowMeta.setText(urgentText);
            tvRowMeta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            tvRowMeta.setTextColor(isRed ? UiTheme.COLOR_RED_TEXT : UiTheme.COLOR_AMBER_TEXT);
            tvRowMeta.setSingleLine(true);
            tvRowMeta.setEllipsize(TextUtils.TruncateAt.END);
            textCol.addView(tvRowMeta);
            row.addView(textCol);

            if (s.redCount > 0) {
                TextView rb = theme.makeBadge(UiI18n.pick(lang, "红" + s.redCount, "R" + s.redCount),
                        Color.WHITE, UiTheme.COLOR_RED_TEXT);
                rb.setPadding(theme.dp(6), theme.dp(3), theme.dp(6), theme.dp(3));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.leftMargin = theme.dp(4);
                rb.setLayoutParams(lp);
                row.addView(rb);
            }
            if (s.yellowCount > 0) {
                TextView yb = theme.makeBadge(UiI18n.pick(lang, "黄" + s.yellowCount, "Y" + s.yellowCount),
                        Color.WHITE, UiTheme.COLOR_AMBER_TEXT);
                yb.setPadding(theme.dp(6), theme.dp(3), theme.dp(6), theme.dp(3));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.leftMargin = theme.dp(4);
                yb.setLayoutParams(lp);
                row.addView(yb);
            }

            row.setOnClickListener(v -> PatientPendingDialog.show(context, coordinator, s));
            deadlineListBox.addView(row);
        }

        if (pendingPatients.size() > COLLAPSED_PENDING_PATIENTS) {
            tvDeadlineToggleMore.setVisibility(View.VISIBLE);
            tvDeadlineToggleMore.setTextColor(theme.accentColor());
            tvDeadlineToggleMore.setText(deadlinesExpanded
                    ? UiI18n.pick(lang, "收起待写病人清单", "Collapse Pending Patients")
                    : UiI18n.pick(lang,
                            "展开全部 " + pendingPatients.size() + " 位待写病人",
                            "Show All " + pendingPatients.size() + " Pending Patients"));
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
        tile.setPadding(theme.dp(6), theme.dp(10), theme.dp(6), theme.dp(10));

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
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(theme.dp(34), theme.dp(34));
        ibLp.bottomMargin = theme.dp(6);
        iconBox.setLayoutParams(ibLp);

        int iconColor = accentHighlight ? theme.accentColor() : UiTheme.COLOR_TEXT_PRIMARY;
        ImageView iv = UiIcons.makeIconView(context, icon, 17, iconColor);
        iconBox.addView(iv, new LinearLayout.LayoutParams(theme.dp(17), theme.dp(17)));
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

    private void updateToolbarLabels() {
        String lang = coordinator.getAppLanguage();
        if (tvSortToggle != null) {
            tvSortToggle.setText(currentSort == SortOrder.URGENCY
                    ? UiI18n.pick(lang, "紧急优先 ▾", "Urgency ▾")
                    : UiI18n.pick(lang, "按床号 ▾", "By Bed ▾"));
        }
        if (ivLayoutToggle != null && tvLayoutToggle != null) {
            ivLayoutToggle.setImageDrawable(UiIcons.create(
                    context,
                    gridLayoutMode ? UiIcons.Icon.GRID : UiIcons.Icon.LIST,
                    14,
                    theme.accentColor()));
            tvLayoutToggle.setText(gridLayoutMode
                    ? UiI18n.pick(lang, "双列", "Grid")
                    : UiI18n.pick(lang, "列表", "List"));
            tvLayoutToggle.setTextColor(theme.accentColor());
        }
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
        etSearch.setHint(UiI18n.pick(lang, "秒搜床号或姓名", "Search bed or name"));

        List<PatientRecord> records = coordinator.getStore().getPatientRecords();
        YellowMarkEngine.Statistics stats = YellowMarkEngine.aggregateStatistics(records);
        tvStatAdmitted.setText(String.valueOf(stats.admittedTotal));
        tvStatPendingDocs.setText(String.valueOf(stats.docsWithPendingMarks));
        tvStatPendingMarks.setText(String.valueOf(stats.totalPendingYellowMarks));

        renderPerPatientDeadlines(records, nowMs);
        rebuildQuickGrid();
        updateToolbarLabels();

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
        PatientFilter[] filters = {
                PatientFilter.ALL,
                PatientFilter.PENDING,
                PatientFilter.TODAY_ADMITTED,
                PatientFilter.CRITICAL,
                PatientFilter.DISCHARGED
        };
        String[] labels = {
                UiI18n.pick(lang, "全部", "All"),
                UiI18n.pick(lang, "有待写", "Pending"),
                UiI18n.pick(lang, "今日新入", "Today"),
                UiI18n.pick(lang, "病重危", "Critical"),
                UiI18n.pick(lang, "已出院", "Discharged")
        };
        for (int i = 0; i < filters.length; i++) {
            final PatientFilter filter = filters[i];
            TextView pill = theme.makeFilterPill(labels[i], filter == currentFilter);
            pill.setPadding(theme.dp(12), theme.dp(6), theme.dp(12), theme.dp(6));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = theme.dp(6);
            pill.setLayoutParams(lp);
            pill.setOnClickListener(v -> {
                currentFilter = filter;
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
        Map<String, PatientRecord> recordMap = new HashMap<>();
        for (PatientRecord r : records) {
            recordMap.put(r.id, r);
        }

        List<PatientReminderSummary> queried = ClinicalReminderEngine.queryPatients(
                records, currentFilter, searchQuery, currentSort, true, nowMs);

        if (queried.isEmpty()) {
            LinearLayout empty = theme.makeCard();
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(theme.dp(16), theme.dp(28), theme.dp(16), theme.dp(28));
            empty.addView(theme.makeMutedLabel(UiI18n.pick(lang,
                    "当前筛选条件下暂无患者记录",
                    "No patient records match this filter")));
            patientListContainer.addView(empty);
            return;
        }

        if (gridLayoutMode) {
            for (int i = 0; i < queried.size(); i += 2) {
                LinearLayout row = new LinearLayout(context);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rLp.bottomMargin = theme.dp(8);
                row.setLayoutParams(rLp);

                PatientReminderSummary left = queried.get(i);
                PatientRecord leftRec = recordMap.get(left.patientId);
                View leftCard = buildCompactGridCard(left, leftRec, nowMs, lang);
                LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                lLp.rightMargin = theme.dp(4);
                leftCard.setLayoutParams(lLp);
                row.addView(leftCard);

                if (i + 1 < queried.size()) {
                    PatientReminderSummary right = queried.get(i + 1);
                    PatientRecord rightRec = recordMap.get(right.patientId);
                    View rightCard = buildCompactGridCard(right, rightRec, nowMs, lang);
                    LinearLayout.LayoutParams riLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                    riLp.leftMargin = theme.dp(4);
                    rightCard.setLayoutParams(riLp);
                    row.addView(rightCard);
                } else {
                    View spacer = new View(context);
                    LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                    spLp.leftMargin = theme.dp(4);
                    spacer.setLayoutParams(spLp);
                    row.addView(spacer);
                }
                patientListContainer.addView(row);
            }
        } else {
            for (PatientReminderSummary summary : queried) {
                PatientRecord record = recordMap.get(summary.patientId);
                if (record != null) {
                    patientListContainer.addView(buildListPatientCard(record, summary, nowMs, lang));
                }
            }
        }
    }

    private View buildCompactGridCard(PatientReminderSummary summary, PatientRecord record, long nowMs, String lang) {
        boolean isDischarged = summary.discharged;
        PatientStore.Patient active = coordinator.getActivePatient();
        boolean isCurrent = active != null && summary.patientId.equals(active.id);
        int pendingYellow = record != null ? computePendingMarks(record) : 0;

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(isCurrent
                ? theme.rounded(UiTheme.COLOR_CARD, UiTheme.RADIUS_CARD, theme.accentColor(), 2)
                : theme.cardDrawable());
        card.setPadding(theme.dp(10), theme.dp(10), theme.dp(10), theme.dp(10));

        // Row 1: Bed (tabular-nums) + Name + Star toggle
        LinearLayout top = new LinearLayout(context);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvBed = new TextView(context);
        tvBed.setText(summary.bed.isEmpty() ? "--" : summary.bed);
        tvBed.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        tvBed.setTypeface(Typeface.DEFAULT_BOLD);
        tvBed.setTextColor(isDischarged ? UiTheme.COLOR_TEXT_MUTED
                : (isCurrent ? theme.accentColor() : UiTheme.COLOR_TEXT_PRIMARY));
        theme.applyTabularNums(tvBed);
        tvBed.setSingleLine(true);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.rightMargin = theme.dp(6);
        tvBed.setLayoutParams(bLp);
        top.addView(tvBed);

        TextView tvName = new TextView(context);
        tvName.setText(summary.name.isEmpty() ? UiI18n.pick(lang, "未命名", "Unnamed") : summary.name);
        tvName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tvName.setTypeface(Typeface.DEFAULT_BOLD);
        tvName.setTextColor(isDischarged ? UiTheme.COLOR_TEXT_SECONDARY : UiTheme.COLOR_TEXT_PRIMARY);
        tvName.setSingleLine(true);
        tvName.setEllipsize(TextUtils.TruncateAt.END);
        tvName.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(tvName);

        ImageView ivStar = UiIcons.makeIconView(
                context,
                summary.starred ? UiIcons.Icon.STAR_FILLED : UiIcons.Icon.STAR,
                16,
                summary.starred ? UiTheme.COLOR_AMBER_TEXT : UiTheme.COLOR_TEXT_MUTED);
        ivStar.setPadding(theme.dp(4), theme.dp(2), theme.dp(2), theme.dp(2));
        ivStar.setOnClickListener(v -> togglePatientStar(summary.patientId));
        top.addView(ivStar, new LinearLayout.LayoutParams(theme.dp(22), theme.dp(20)));
        card.addView(top);

        // Row 2: Short diagnosis + clinical tag
        String diag = (record != null && !record.diagnosis.isEmpty())
                ? record.diagnosis : UiI18n.pick(lang, "待明确诊断", "Pending Dx");
        TextView tvDiag = theme.makeMutedLabel(diag);
        tvDiag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tvDiag.setSingleLine(true);
        tvDiag.setEllipsize(TextUtils.TruncateAt.END);
        tvDiag.setPadding(0, theme.dp(4), 0, theme.dp(6));
        card.addView(tvDiag);

        // Row 3: Red/Yellow clickable pending micro-badges + concise status
        LinearLayout foot = new LinearLayout(context);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);

        if (summary.redCount > 0) {
            TextView rb = theme.makeBadge(UiI18n.pick(lang, "红" + summary.redCount, "R" + summary.redCount),
                    UiTheme.COLOR_RED_BG, UiTheme.COLOR_RED_TEXT);
            rb.setPadding(theme.dp(6), theme.dp(2), theme.dp(6), theme.dp(2));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = theme.dp(4);
            rb.setLayoutParams(lp);
            rb.setOnClickListener(v -> PatientPendingDialog.show(context, coordinator, summary));
            foot.addView(rb);
        }
        if (summary.yellowCount > 0) {
            TextView yb = theme.makeBadge(UiI18n.pick(lang, "黄" + summary.yellowCount, "Y" + summary.yellowCount),
                    UiTheme.COLOR_AMBER_BG, UiTheme.COLOR_AMBER_TEXT);
            yb.setPadding(theme.dp(6), theme.dp(2), theme.dp(6), theme.dp(2));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = theme.dp(4);
            yb.setLayoutParams(lp);
            yb.setOnClickListener(v -> PatientPendingDialog.show(context, coordinator, summary));
            foot.addView(yb);
        }

        if (summary.totalPendingCount == 0 && !isDischarged) {
            TextView ok = theme.makeBadge(UiI18n.pick(lang, "已清", "Clear"),
                    UiTheme.COLOR_GREEN_BG, UiTheme.COLOR_GREEN_TEXT);
            ok.setPadding(theme.dp(6), theme.dp(2), theme.dp(6), theme.dp(2));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = theme.dp(4);
            ok.setLayoutParams(lp);
            foot.addView(ok);
        }

        if (isDischarged) {
            int remDays = record != null ? DischargePurgePolicy.remainingDays(record, nowMs) : 0;
            TextView dis = theme.makeBadge(UiI18n.pick(lang, "出院 " + remDays + "d", "Disch " + remDays + "d"),
                    UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_MUTED);
            dis.setPadding(theme.dp(6), theme.dp(2), theme.dp(6), theme.dp(2));
            foot.addView(dis);
        } else if (summary.critical) {
            boolean isCrit = record != null && PatientRecord.SEVERITY_CRITICAL.equals(record.getSeverityLevel());
            TextView sev = theme.makeBadge(
                    isCrit ? UiI18n.pick(lang, "病危", "Crit") : UiI18n.pick(lang, "病重", "Ser"),
                    UiTheme.COLOR_RED_BG, UiTheme.COLOR_RED_TEXT);
            sev.setPadding(theme.dp(5), theme.dp(2), theme.dp(5), theme.dp(2));
            foot.addView(sev);
        } else if (summary.admittedToday) {
            TextView today = theme.makeBadge(UiI18n.pick(lang, "新入", "New"),
                    theme.accentSoftBg(), theme.accentColor());
            today.setPadding(theme.dp(5), theme.dp(2), theme.dp(5), theme.dp(2));
            foot.addView(today);
        } else if (pendingYellow > 0) {
            TextView ym = theme.makeBadge(UiI18n.pick(lang, "核" + pendingYellow, "V" + pendingYellow),
                    UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_SECONDARY);
            ym.setPadding(theme.dp(5), theme.dp(2), theme.dp(5), theme.dp(2));
            foot.addView(ym);
        }
        card.addView(foot);

        card.setOnClickListener(v -> {
            coordinator.setActivePatientById(summary.patientId);
            coordinator.switchTab(AppCoordinator.TAB_DOC);
            coordinator.refreshAllTabs();
        });
        return card;
    }

    private View buildListPatientCard(PatientRecord record, PatientReminderSummary summary, long nowMs, String lang) {
        LinearLayout card = theme.makeCard();
        boolean isDischarged = record.isDischarged();
        PatientStore.Patient active = coordinator.getActivePatient();
        boolean isCurrent = active != null && record.id.equals(active.id);
        int pendingTotal = computePendingMarks(record);

        LinearLayout topRow = new LinearLayout(context);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvBed = new TextView(context);
        tvBed.setText(record.bedNo.isEmpty() ? "--" : record.bedNo);
        tvBed.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        tvBed.setTypeface(Typeface.DEFAULT_BOLD);
        tvBed.setTextColor(isDischarged ? UiTheme.COLOR_TEXT_MUTED
                : (isCurrent ? theme.accentColor() : UiTheme.COLOR_TEXT_PRIMARY));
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
        tvName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        tvName.setTypeface(Typeface.DEFAULT_BOLD);
        tvName.setTextColor(isDischarged ? UiTheme.COLOR_TEXT_SECONDARY : UiTheme.COLOR_TEXT_PRIMARY);
        theme.applyTabularNums(tvName);
        infoCol.addView(tvName);

        String diagText = record.diagnosis.isEmpty() ? UiI18n.pick(lang, "待明确诊断", "Pending Dx") : record.diagnosis;
        String meta = record.admNo.isEmpty() ? diagText : (diagText + " · " + record.admNo);
        TextView tvMeta = theme.makeSecondaryLabel(meta);
        tvMeta.setPadding(0, theme.dp(2), 0, 0);
        tvMeta.setSingleLine(true);
        tvMeta.setEllipsize(TextUtils.TruncateAt.END);
        theme.applyTabularNums(tvMeta);
        infoCol.addView(tvMeta);
        topRow.addView(infoCol);

        ImageView ivStar = UiIcons.makeIconView(
                context,
                summary.starred ? UiIcons.Icon.STAR_FILLED : UiIcons.Icon.STAR,
                18,
                summary.starred ? UiTheme.COLOR_AMBER_TEXT : UiTheme.COLOR_TEXT_MUTED);
        ivStar.setPadding(theme.dp(6), theme.dp(6), theme.dp(6), theme.dp(6));
        ivStar.setOnClickListener(v -> togglePatientStar(record.id));
        topRow.addView(ivStar, new LinearLayout.LayoutParams(theme.dp(32), theme.dp(32)));

        if (!isDischarged) {
            LinearLayout micBtn = new LinearLayout(context);
            micBtn.setGravity(Gravity.CENTER);
            micBtn.setBackground(theme.subtleSurfaceDrawable(UiTheme.RADIUS_CONTROL));
            LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(theme.dp(34), theme.dp(34));
            mLp.leftMargin = theme.dp(6);
            micBtn.setLayoutParams(mLp);
            ImageView ivMic = UiIcons.makeIconView(context, UiIcons.Icon.MIC, 16, theme.accentColor());
            micBtn.addView(ivMic, new LinearLayout.LayoutParams(theme.dp(16), theme.dp(16)));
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
            LinearLayout.LayoutParams rcLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rcLp.leftMargin = theme.dp(6);
            btnRecall.setLayoutParams(rcLp);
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

        if (summary.redCount > 0) {
            TextView redBadge = theme.makeBadge(
                    UiI18n.pick(lang, "红" + summary.redCount, summary.redCount + " Veto"),
                    UiTheme.COLOR_RED_BG, UiTheme.COLOR_RED_TEXT);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rLp.leftMargin = theme.dp(6);
            redBadge.setLayoutParams(rLp);
            redBadge.setOnClickListener(v -> PatientPendingDialog.show(context, coordinator, summary));
            footRow.addView(redBadge);
        }
        if (summary.yellowCount > 0) {
            TextView amberBadge = theme.makeBadge(
                    UiI18n.pick(lang, "黄" + summary.yellowCount, summary.yellowCount + " QC"),
                    UiTheme.COLOR_AMBER_BG, UiTheme.COLOR_AMBER_TEXT);
            LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            aLp.leftMargin = theme.dp(6);
            amberBadge.setLayoutParams(aLp);
            amberBadge.setOnClickListener(v -> PatientPendingDialog.show(context, coordinator, summary));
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

    private void togglePatientStar(String patientId) {
        for (PatientStore.Patient p : coordinator.getStore().patients) {
            if (p != null && patientId.equals(p.id)) {
                p.starred = !p.starred;
                coordinator.getStore().save();
                coordinator.refreshAllTabs();
                return;
            }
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
}

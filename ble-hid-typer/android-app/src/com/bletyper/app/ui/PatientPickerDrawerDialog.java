package com.bletyper.app.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.bletyper.app.PatientStore;
import com.bletyper.app.model.ClinicalReminderEngine;
import com.bletyper.app.model.ClinicalReminderEngine.PatientFilter;
import com.bletyper.app.model.ClinicalReminderEngine.SortOrder;
import com.bletyper.app.model.PatientRecord;
import com.bletyper.app.model.PatientReminderSummary;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Full-screen collapsible 2-column bed quick-picker drawer for 30+ ward patients (v0.8).
 * Supports instant bed/name search, 5 {@link PatientFilter} pills, urgency/bed sorting,
 * star pinning ("My Beds"), and one-tap patient switching.
 */
final class PatientPickerDrawerDialog {

    interface OnPatientPickedListener {
        void onPatientPicked(String patientId);
    }

    private final Context context;
    private final AppCoordinator coordinator;
    private final UiTheme theme;
    private final OnPatientPickedListener listener;

    private Dialog dialog;
    private LinearLayout filterRow;
    private TextView tvSortToggle;
    private TextView tvCountMeta;
    private LinearLayout gridContainer;

    private PatientFilter currentFilter = PatientFilter.ALL;
    private SortOrder currentSort = SortOrder.URGENCY;
    private String keyword = "";

    PatientPickerDrawerDialog(Context context, AppCoordinator coordinator, OnPatientPickedListener listener) {
        this.context = context;
        this.coordinator = coordinator;
        this.theme = coordinator.getUiTheme();
        this.listener = listener;
    }

    void show() {
        dialog = new Dialog(context, android.R.style.Theme_Material_Light_NoActionBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(buildRoot());
        renderFilters();
        renderGrid();
        dialog.show();
    }

    private View buildRoot() {
        String lang = coordinator.getAppLanguage();
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiTheme.COLOR_CANVAS);

        // Top Bar
        LinearLayout topbar = new LinearLayout(context);
        topbar.setOrientation(LinearLayout.HORIZONTAL);
        topbar.setGravity(Gravity.CENTER_VERTICAL);
        topbar.setBackgroundColor(UiTheme.COLOR_CARD);
        topbar.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(12));

        LinearLayout titleCol = new LinearLayout(context);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvTitle = theme.makeSectionTitle(UiI18n.pick(lang, "切换管床患者", "Switch Patient"));
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        titleCol.addView(tvTitle);

        tvCountMeta = theme.makeMutedLabel("");
        theme.applyTabularNums(tvCountMeta);
        tvCountMeta.setPadding(0, theme.dp(2), 0, 0);
        titleCol.addView(tvCountMeta);
        topbar.addView(titleCol);

        Button btnNew = theme.makeCompactButton(
                UiI18n.pick(lang, "+ 新入院", "+ Admit"),
                theme.accentSoftBg(), theme.accentColor());
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nLp.rightMargin = theme.dp(8);
        btnNew.setLayoutParams(nLp);
        btnNew.setOnClickListener(v -> {
            if (dialog != null && dialog.isShowing()) dialog.dismiss();
            coordinator.openAdmissionModal();
        });
        topbar.addView(btnNew);

        TextView btnClose = new TextView(context);
        btnClose.setText(UiI18n.t(lang, "close"));
        btnClose.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btnClose.setTypeface(Typeface.DEFAULT_BOLD);
        btnClose.setTextColor(UiTheme.COLOR_TEXT_SECONDARY);
        btnClose.setPadding(theme.dp(8), theme.dp(4), theme.dp(2), theme.dp(4));
        btnClose.setOnClickListener(v -> {
            if (dialog != null && dialog.isShowing()) dialog.dismiss();
        });
        topbar.addView(btnClose);
        root.addView(topbar);
        root.addView(theme.makeDivider());

        // Search + Sort toolbar
        LinearLayout controls = new LinearLayout(context);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(theme.dp(16), theme.dp(10), theme.dp(16), theme.dp(8));

        LinearLayout searchRow = new LinearLayout(context);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout searchWrap = new LinearLayout(context);
        searchWrap.setOrientation(LinearLayout.HORIZONTAL);
        searchWrap.setGravity(Gravity.CENTER_VERTICAL);
        searchWrap.setBackground(theme.cardDrawable());
        searchWrap.setPadding(theme.dp(10), theme.dp(2), theme.dp(10), theme.dp(2));
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        swLp.rightMargin = theme.dp(8);
        searchWrap.setLayoutParams(swLp);

        ImageView ivSearch = UiIcons.makeIconView(context, UiIcons.Icon.SEARCH, 16, UiTheme.COLOR_TEXT_MUTED);
        LinearLayout.LayoutParams isLp = new LinearLayout.LayoutParams(theme.dp(16), theme.dp(16));
        isLp.rightMargin = theme.dp(6);
        ivSearch.setLayoutParams(isLp);
        searchWrap.addView(ivSearch);

        EditText etSearch = new EditText(context);
        etSearch.setHint(UiI18n.pick(lang, "秒搜床号或姓名", "Search bed or name"));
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
                keyword = s.toString().trim();
                renderGrid();
            }
        });
        searchWrap.addView(etSearch);
        searchRow.addView(searchWrap);

        tvSortToggle = theme.makeFilterPill("", false);
        tvSortToggle.setOnClickListener(v -> {
            currentSort = (currentSort == SortOrder.URGENCY) ? SortOrder.BED : SortOrder.URGENCY;
            updateSortLabel();
            renderGrid();
        });
        updateSortLabel();
        searchRow.addView(tvSortToggle);
        controls.addView(searchRow);

        HorizontalScrollView hsv = new HorizontalScrollView(context);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = theme.dp(8);
        hsv.setLayoutParams(fLp);
        filterRow = new LinearLayout(context);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        hsv.addView(filterRow);
        controls.addView(hsv);
        root.addView(controls);

        // 2-Column Grid ScrollView
        ScrollView sv = new ScrollView(context);
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        gridContainer = new LinearLayout(context);
        gridContainer.setOrientation(LinearLayout.VERTICAL);
        gridContainer.setPadding(theme.dp(16), theme.dp(4), theme.dp(16), theme.dp(24));
        sv.addView(gridContainer);
        root.addView(sv);

        return root;
    }

    private void updateSortLabel() {
        String lang = coordinator.getAppLanguage();
        if (tvSortToggle == null) return;
        tvSortToggle.setText(currentSort == SortOrder.URGENCY
                ? UiI18n.pick(lang, "紧急优先 ▾", "Urgency ▾")
                : UiI18n.pick(lang, "按床号 ▾", "By Bed ▾"));
        tvSortToggle.setBackground(theme.rounded(UiTheme.COLOR_CARD, UiTheme.RADIUS_CONTROL, UiTheme.COLOR_BORDER_SUBTLE, 1));
        tvSortToggle.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        tvSortToggle.setTypeface(Typeface.DEFAULT_BOLD);
        tvSortToggle.setPadding(theme.dp(10), theme.dp(8), theme.dp(10), theme.dp(8));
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
            final PatientFilter f = filters[i];
            TextView pill = theme.makeFilterPill(labels[i], f == currentFilter);
            pill.setPadding(theme.dp(12), theme.dp(5), theme.dp(12), theme.dp(5));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = theme.dp(6);
            pill.setLayoutParams(lp);
            pill.setOnClickListener(v -> {
                currentFilter = f;
                renderFilters();
                renderGrid();
            });
            filterRow.addView(pill);
        }
    }

    private void renderGrid() {
        String lang = coordinator.getAppLanguage();
        long nowMs = System.currentTimeMillis();
        List<PatientRecord> records = coordinator.getStore().getPatientRecords();
        Map<String, PatientRecord> recordMap = new HashMap<>();
        for (PatientRecord r : records) {
            recordMap.put(r.id, r);
        }

        List<PatientReminderSummary> summaries = ClinicalReminderEngine.queryPatients(
                records, currentFilter, keyword, currentSort, true, nowMs);
        tvCountMeta.setText(UiI18n.pick(lang,
                "共匹配 " + summaries.size() + " 床 · 星标自动置顶",
                summaries.size() + " bed(s) · Starred pinned first"));

        PatientStore.Patient active = coordinator.getActivePatient();
        String activeId = active != null ? active.id : "";

        gridContainer.removeAllViews();
        if (summaries.isEmpty()) {
            LinearLayout empty = theme.makeCard();
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(theme.dp(16), theme.dp(24), theme.dp(16), theme.dp(24));
            empty.addView(theme.makeMutedLabel(UiI18n.pick(lang,
                    "当前筛选条件下暂无患者",
                    "No matching patients")));
            gridContainer.addView(empty);
            return;
        }

        for (int i = 0; i < summaries.size(); i += 2) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = theme.dp(8);
            row.setLayoutParams(rLp);

            PatientReminderSummary left = summaries.get(i);
            View leftCard = buildCompactBedTile(left, recordMap.get(left.patientId), left.patientId.equals(activeId), lang);
            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            lLp.rightMargin = theme.dp(4);
            leftCard.setLayoutParams(lLp);
            row.addView(leftCard);

            if (i + 1 < summaries.size()) {
                PatientReminderSummary right = summaries.get(i + 1);
                View rightCard = buildCompactBedTile(right, recordMap.get(right.patientId), right.patientId.equals(activeId), lang);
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
            gridContainer.addView(row);
        }
    }

    private View buildCompactBedTile(PatientReminderSummary s, PatientRecord record, boolean isCurrent, String lang) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(isCurrent
                ? theme.rounded(UiTheme.COLOR_CARD, UiTheme.RADIUS_CARD, theme.accentColor(), 2)
                : theme.cardDrawable());
        card.setPadding(theme.dp(10), theme.dp(10), theme.dp(10), theme.dp(10));

        // Top: Bed + Name + Star
        LinearLayout top = new LinearLayout(context);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvBed = new TextView(context);
        tvBed.setText(s.bed.isEmpty() ? "--" : s.bed);
        tvBed.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvBed.setTypeface(Typeface.DEFAULT_BOLD);
        tvBed.setTextColor(s.discharged ? UiTheme.COLOR_TEXT_MUTED
                : (isCurrent ? theme.accentColor() : UiTheme.COLOR_TEXT_PRIMARY));
        theme.applyTabularNums(tvBed);
        tvBed.setSingleLine(true);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.rightMargin = theme.dp(6);
        tvBed.setLayoutParams(bLp);
        top.addView(tvBed);

        TextView tvName = new TextView(context);
        tvName.setText(s.name.isEmpty() ? UiI18n.pick(lang, "未命名", "Unnamed") : s.name);
        tvName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tvName.setTypeface(Typeface.DEFAULT_BOLD);
        tvName.setTextColor(s.discharged ? UiTheme.COLOR_TEXT_SECONDARY : UiTheme.COLOR_TEXT_PRIMARY);
        tvName.setSingleLine(true);
        tvName.setEllipsize(TextUtils.TruncateAt.END);
        tvName.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(tvName);

        ImageView ivStar = UiIcons.makeIconView(
                context,
                s.starred ? UiIcons.Icon.STAR_FILLED : UiIcons.Icon.STAR,
                16,
                s.starred ? UiTheme.COLOR_AMBER_TEXT : UiTheme.COLOR_TEXT_MUTED);
        ivStar.setPadding(theme.dp(4), theme.dp(2), theme.dp(2), theme.dp(2));
        ivStar.setOnClickListener(v -> togglePatientStar(s.patientId));
        top.addView(ivStar, new LinearLayout.LayoutParams(theme.dp(22), theme.dp(20)));
        card.addView(top);

        // Diagnosis
        String diag = (record != null && !record.diagnosis.isEmpty())
                ? record.diagnosis : UiI18n.pick(lang, "待明确诊断", "Pending Dx");
        TextView tvDiag = theme.makeMutedLabel(diag);
        tvDiag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tvDiag.setSingleLine(true);
        tvDiag.setEllipsize(TextUtils.TruncateAt.END);
        tvDiag.setPadding(0, theme.dp(4), 0, theme.dp(6));
        card.addView(tvDiag);

        // Badges row
        LinearLayout badges = new LinearLayout(context);
        badges.setOrientation(LinearLayout.HORIZONTAL);
        badges.setGravity(Gravity.CENTER_VERTICAL);
        if (s.redCount > 0) {
            TextView rb = theme.makeBadge(UiI18n.pick(lang, "红" + s.redCount, "R" + s.redCount),
                    UiTheme.COLOR_RED_BG, UiTheme.COLOR_RED_TEXT);
            rb.setPadding(theme.dp(6), theme.dp(2), theme.dp(6), theme.dp(2));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = theme.dp(4);
            rb.setLayoutParams(lp);
            badges.addView(rb);
        }
        if (s.yellowCount > 0) {
            TextView yb = theme.makeBadge(UiI18n.pick(lang, "黄" + s.yellowCount, "Y" + s.yellowCount),
                    UiTheme.COLOR_AMBER_BG, UiTheme.COLOR_AMBER_TEXT);
            yb.setPadding(theme.dp(6), theme.dp(2), theme.dp(6), theme.dp(2));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = theme.dp(4);
            yb.setLayoutParams(lp);
            badges.addView(yb);
        }
        if (s.totalPendingCount == 0 && !s.discharged) {
            TextView ok = theme.makeBadge(UiI18n.pick(lang, "无待写", "Clear"),
                    UiTheme.COLOR_GREEN_BG, UiTheme.COLOR_GREEN_TEXT);
            ok.setPadding(theme.dp(6), theme.dp(2), theme.dp(6), theme.dp(2));
            badges.addView(ok);
        }
        if (s.discharged) {
            TextView dis = theme.makeBadge(UiI18n.pick(lang, "已出院", "Disch"),
                    UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_MUTED);
            dis.setPadding(theme.dp(6), theme.dp(2), theme.dp(6), theme.dp(2));
            badges.addView(dis);
        } else if (s.critical) {
            TextView crit = theme.makeBadge(
                    record != null && PatientRecord.SEVERITY_CRITICAL.equals(record.getSeverityLevel())
                            ? UiI18n.pick(lang, "病危", "Crit") : UiI18n.pick(lang, "病重", "Ser"),
                    UiTheme.COLOR_RED_BG, UiTheme.COLOR_RED_TEXT);
            crit.setPadding(theme.dp(5), theme.dp(2), theme.dp(5), theme.dp(2));
            badges.addView(crit);
        }
        card.addView(badges);

        card.setOnClickListener(v -> {
            if (dialog != null && dialog.isShowing()) dialog.dismiss();
            if (listener != null) listener.onPatientPicked(s.patientId);
        });
        return card;
    }

    private void togglePatientStar(String patientId) {
        for (PatientStore.Patient p : coordinator.getStore().patients) {
            if (p != null && patientId.equals(p.id)) {
                p.starred = !p.starred;
                coordinator.getStore().save();
                renderGrid();
                coordinator.refreshAllTabs();
                return;
            }
        }
    }
}

package com.bletyper.app.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.bletyper.app.model.ClinicalReminderEngine;
import com.bletyper.app.model.ClinicalReminderEngine.ReminderItem;
import com.bletyper.app.model.PatientReminderSummary;

import java.util.List;

/**
 * Per-patient pending documentation checklist dialog (v0.8).
 * Displays strictly the selected patient's ordered {@link PatientReminderSummary#pendingItems}
 * (VETO_RED first, then QC_AMBER). Selecting any item opens the target template with
 * {@code fromHistoricalPending = true} so the clinician is prompted to verify record time.
 */
final class PatientPendingDialog {

    private PatientPendingDialog() {
    }

    static void show(Context context, AppCoordinator coordinator, PatientReminderSummary summary) {
        if (context == null || coordinator == null || summary == null) return;
        UiTheme theme = coordinator.getUiTheme();
        String lang = coordinator.getAppLanguage();

        ScrollView sv = new ScrollView(context);
        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(theme.dp(16), theme.dp(10), theme.dp(16), theme.dp(12));
        sv.addView(col);

        // Summary badge row
        LinearLayout headerRow = new LinearLayout(context);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hrLp.bottomMargin = theme.dp(10);
        headerRow.setLayoutParams(hrLp);

        if (summary.redCount > 0) {
            TextView redBadge = theme.makeBadge(
                    UiI18n.pick(lang, "红线 " + summary.redCount, summary.redCount + " Veto"),
                    UiTheme.COLOR_RED_BG, UiTheme.COLOR_RED_TEXT);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rLp.rightMargin = theme.dp(6);
            redBadge.setLayoutParams(rLp);
            headerRow.addView(redBadge);
        }
        if (summary.yellowCount > 0) {
            TextView amberBadge = theme.makeBadge(
                    UiI18n.pick(lang, "黄灯 " + summary.yellowCount, summary.yellowCount + " QC"),
                    UiTheme.COLOR_AMBER_BG, UiTheme.COLOR_AMBER_TEXT);
            headerRow.addView(amberBadge);
        }
        if (summary.totalPendingCount == 0) {
            headerRow.addView(theme.makeBadge(
                    UiI18n.pick(lang, "当前无待写项", "All Clear"),
                    UiTheme.COLOR_GREEN_BG, UiTheme.COLOR_GREEN_TEXT));
        }

        TextView tvHint = theme.makeMutedLabel(UiI18n.pick(lang,
                "点击任意条目直接书写并核对病历时间",
                "Tap any item to write and verify record time"));
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        hLp.leftMargin = theme.dp(8);
        tvHint.setLayoutParams(hLp);
        headerRow.addView(tvHint);
        col.addView(headerRow);

        final AlertDialog[] dlgRef = new AlertDialog[1];
        List<ReminderItem> items = summary.pendingItems;
        if (items == null || items.isEmpty()) {
            TextView empty = theme.makeMutedLabel(UiI18n.pick(lang,
                    "该患者当前病历书写均在时限要求内，暂无待补写文书。",
                    "All documentation deadlines are currently satisfied for this patient."));
            empty.setPadding(0, theme.dp(12), 0, theme.dp(12));
            col.addView(empty);
        } else {
            for (int i = 0; i < items.size(); i++) {
                final ReminderItem item = items.get(i);
                boolean isRed = item.severity == ClinicalReminderEngine.Severity.VETO_RED;

                LinearLayout row = new LinearLayout(context);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setBackground(theme.rounded(
                        isRed ? UiTheme.COLOR_RED_BG : UiTheme.COLOR_AMBER_BG,
                        UiTheme.RADIUS_CONTROL,
                        isRed ? Color.parseColor("#FECACA") : UiTheme.COLOR_AMBER_BORDER,
                        1));
                row.setPadding(theme.dp(12), theme.dp(10), theme.dp(12), theme.dp(10));
                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) rLp.topMargin = theme.dp(8);
                row.setLayoutParams(rLp);

                LinearLayout top = new LinearLayout(context);
                top.setOrientation(LinearLayout.HORIZONTAL);
                top.setGravity(Gravity.CENTER_VERTICAL);

                View dot = new View(context);
                dot.setBackground(theme.rounded(isRed ? UiTheme.COLOR_RED_SOLID : UiTheme.COLOR_AMBER_TEXT, 999));
                LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(theme.dp(7), theme.dp(7));
                dLp.rightMargin = theme.dp(8);
                dot.setLayoutParams(dLp);
                top.addView(dot);

                TextView tvTitle = new TextView(context);
                tvTitle.setText(UiI18n.reminderTitle(item, lang));
                tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
                tvTitle.setTextColor(isRed ? UiTheme.COLOR_RED_TEXT : UiTheme.COLOR_AMBER_TEXT);
                tvTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                top.addView(tvTitle);

                TextView tvTime = theme.makeBadge(
                        UiI18n.formatReminderHoursCompact(item, lang),
                        Color.WHITE,
                        isRed ? UiTheme.COLOR_RED_TEXT : UiTheme.COLOR_AMBER_TEXT);
                LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tLp.leftMargin = theme.dp(6);
                tvTime.setLayoutParams(tLp);
                top.addView(tvTime);
                row.addView(top);

                TextView tvDetail = theme.makeSecondaryLabel(UiI18n.reminderDetail(item, lang));
                tvDetail.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                tvDetail.setPadding(0, theme.dp(5), 0, theme.dp(6));
                row.addView(tvDetail);

                LinearLayout foot = new LinearLayout(context);
                foot.setOrientation(LinearLayout.HORIZONTAL);
                foot.setGravity(Gravity.CENTER_VERTICAL);

                TextView tvDoc = theme.makeMutedLabel(
                        (isRed ? UiI18n.t(lang, "deadline_veto_red") : UiI18n.t(lang, "deadline_qc_amber"))
                                + " · " + UiI18n.docTitleById(item.targetDocTypeId, lang));
                tvDoc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                tvDoc.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                foot.addView(tvDoc);

                TextView tvGo = new TextView(context);
                tvGo.setText(UiI18n.pick(lang, "去书写 ›", "Write ›"));
                tvGo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                tvGo.setTypeface(Typeface.DEFAULT_BOLD);
                tvGo.setTextColor(theme.accentColor());
                foot.addView(tvGo);
                row.addView(foot);

                row.setOnClickListener(v -> {
                    if (dlgRef[0] != null) dlgRef[0].dismiss();
                    coordinator.navigateToPatientDocType(summary.patientId, item.targetDocTypeId, true);
                });
                col.addView(row);
            }
        }

        String label = ((summary.bed != null && !summary.bed.isEmpty()) ? (summary.bed + " ") : "")
                + (summary.name != null && !summary.name.isEmpty()
                ? summary.name : UiI18n.pick(lang, "未命名患者", "Unnamed"));
        dlgRef[0] = new AlertDialog.Builder(context)
                .setTitle(label + UiI18n.pick(lang, " · 待办病历清单", " · Pending Notes"))
                .setView(sv)
                .setNegativeButton(UiI18n.t(lang, "close"), null)
                .setPositiveButton(UiI18n.pick(lang, "进入患者工作台", "Open Workspace"), (d, w) -> {
                    coordinator.setActivePatientById(summary.patientId);
                    coordinator.switchTab(AppCoordinator.TAB_DOC);
                    coordinator.refreshAllTabs();
                })
                .show();
    }
}

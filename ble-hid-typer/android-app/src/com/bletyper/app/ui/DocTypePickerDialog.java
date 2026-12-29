package com.bletyper.app.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.bletyper.app.model.ClinicalDocCatalog;
import com.bletyper.app.model.ClinicalDocCatalog.ClinicalDocumentSpec;
import com.bletyper.app.model.ClinicalDocCatalog.DocumentGroup;

import java.util.List;
import java.util.Locale;

/**
 * Full-screen grouped picker for all 20 standard clinical document templates across 5 clinical
 * categories, with live bilingual keyword filtering. Zero gradients, zero decorative emojis.
 */
public final class DocTypePickerDialog {

    public interface OnDocTypeSelectedListener {
        void onDocTypeSelected(ClinicalDocumentSpec spec);
    }

    private final Context context;
    private final AppCoordinator coordinator;
    private final UiTheme theme;
    private final String selectedDocTypeId;
    private final OnDocTypeSelectedListener listener;

    private Dialog dialog;
    private LinearLayout listContainer;
    private String query = "";

    public DocTypePickerDialog(
            Context context,
            AppCoordinator coordinator,
            String selectedDocTypeId,
            OnDocTypeSelectedListener listener) {
        this.context = context;
        this.coordinator = coordinator;
        this.theme = coordinator.getUiTheme();
        this.selectedDocTypeId = ClinicalDocCatalog.resolveDocTypeId(selectedDocTypeId);
        this.listener = listener;
    }

    public void show() {
        dialog = new Dialog(context, android.R.style.Theme_Material_Light_NoActionBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(buildRoot());
        renderList();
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
        topbar.setPadding(theme.dp(16), theme.dp(14), theme.dp(16), theme.dp(14));

        LinearLayout titleCol = new LinearLayout(context);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvTitle = theme.makeSectionTitle(UiI18n.pick(
                lang, "全部 20 类标准病历文书", "All 20 Standard Clinical Templates"));
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        titleCol.addView(tvTitle);

        TextView tvSub = theme.makeMutedLabel(UiI18n.pick(
                lang, "2025 通用临床病历规范 · 5 大类全周期覆盖", "2025 Clinical Documentation Standard · 5 Categories"));
        tvSub.setPadding(0, theme.dp(2), 0, 0);
        titleCol.addView(tvSub);
        topbar.addView(titleCol);

        TextView btnClose = new TextView(context);
        btnClose.setText(UiI18n.t(lang, "close"));
        btnClose.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btnClose.setTypeface(Typeface.DEFAULT_BOLD);
        btnClose.setTextColor(UiTheme.COLOR_TEXT_SECONDARY);
        btnClose.setPadding(theme.dp(10), theme.dp(4), theme.dp(4), theme.dp(4));
        btnClose.setOnClickListener(v -> {
            if (dialog != null && dialog.isShowing()) dialog.dismiss();
        });
        topbar.addView(btnClose);
        root.addView(topbar);
        root.addView(theme.makeDivider());

        // Search input bar
        LinearLayout searchContainer = new LinearLayout(context);
        searchContainer.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(8));

        LinearLayout searchWrap = new LinearLayout(context);
        searchWrap.setOrientation(LinearLayout.HORIZONTAL);
        searchWrap.setGravity(Gravity.CENTER_VERTICAL);
        searchWrap.setBackground(theme.cardDrawable());
        searchWrap.setPadding(theme.dp(12), theme.dp(2), theme.dp(12), theme.dp(2));
        searchWrap.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageView ivSearch = UiIcons.makeIconView(context, UiIcons.Icon.SEARCH, 17, UiTheme.COLOR_TEXT_MUTED);
        LinearLayout.LayoutParams isLp = new LinearLayout.LayoutParams(theme.dp(17), theme.dp(17));
        isLp.rightMargin = theme.dp(8);
        ivSearch.setLayoutParams(isLp);
        searchWrap.addView(ivSearch);

        EditText etSearch = new EditText(context);
        etSearch.setHint(UiI18n.pick(lang,
                "搜索文书名称、分类或时限关键词（如 手术 / 输血 / 抢救 / MDT）",
                "Filter templates by name, category, or rule (e.g. Surgery, Transfusion, MDT)"));
        etSearch.setHintTextColor(UiTheme.COLOR_TEXT_MUTED);
        etSearch.setSingleLine(true);
        etSearch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        etSearch.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        etSearch.setBackground(null);
        etSearch.setPadding(0, theme.dp(10), 0, theme.dp(10));
        etSearch.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                query = s.toString().trim();
                renderList();
            }
        });
        searchWrap.addView(etSearch);
        searchContainer.addView(searchWrap);
        root.addView(searchContainer);

        ScrollView sv = new ScrollView(context);
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        listContainer = new LinearLayout(context);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        listContainer.setPadding(theme.dp(16), theme.dp(4), theme.dp(16), theme.dp(24));
        sv.addView(listContainer);
        root.addView(sv);

        return root;
    }

    private void renderList() {
        listContainer.removeAllViews();
        String lang = coordinator.getAppLanguage();
        String kw = query.toLowerCase(Locale.ROOT);
        int totalMatched = 0;

        List<DocumentGroup> groups = ClinicalDocCatalog.groups();
        for (int gIdx = 0; gIdx < groups.size(); gIdx++) {
            DocumentGroup group = groups.get(gIdx);
            String grpTitle = UiI18n.groupTitle(group, lang);
            boolean groupMatches = !kw.isEmpty()
                    && (group.titleZh.toLowerCase(Locale.ROOT).contains(kw)
                    || group.titleEn.toLowerCase(Locale.ROOT).contains(kw));

            LinearLayout groupCard = null;
            int groupShown = 0;

            for (ClinicalDocumentSpec spec : group.documents) {
                if (!kw.isEmpty() && !groupMatches) {
                    String hay = (spec.id + " " + spec.titleZh + " " + spec.titleEn + " "
                            + spec.timeRuleZh + " " + spec.timeRuleEn).toLowerCase(Locale.ROOT);
                    if (!hay.contains(kw)) continue;
                }

                if (groupCard == null) {
                    TextView tvGroup = theme.makeMutedLabel(grpTitle + " (" + group.documents.size() + ")");
                    tvGroup.setTypeface(Typeface.DEFAULT_BOLD);
                    tvGroup.setTextColor(UiTheme.COLOR_TEXT_SECONDARY);
                    theme.applyTabularNums(tvGroup);
                    tvGroup.setPadding(theme.dp(2), gIdx == 0 ? theme.dp(4) : theme.dp(12), 0, theme.dp(6));
                    listContainer.addView(tvGroup);

                    groupCard = theme.makeCard();
                    groupCard.setPadding(theme.dp(12), theme.dp(6), theme.dp(12), theme.dp(6));
                    ((LinearLayout.LayoutParams) groupCard.getLayoutParams()).bottomMargin = theme.dp(4);
                    listContainer.addView(groupCard);
                }

                if (groupShown > 0) {
                    groupCard.addView(theme.makeDivider());
                }
                groupShown++;
                totalMatched++;
                groupCard.addView(buildSpecRow(spec, lang));
            }
        }

        if (totalMatched == 0) {
            LinearLayout empty = theme.makeCard();
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(theme.dp(16), theme.dp(28), theme.dp(16), theme.dp(28));
            empty.addView(theme.makeMutedLabel(UiI18n.pick(
                    lang, "未找到匹配的病历文书模板", "No matching clinical templates found")));
            listContainer.addView(empty);
        }
    }

    private View buildSpecRow(ClinicalDocumentSpec spec, String lang) {
        boolean isSelected = spec.id.equals(selectedDocTypeId);
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(theme.dp(4), theme.dp(10), theme.dp(4), theme.dp(10));

        LinearLayout top = new LinearLayout(context);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvTitle = new TextView(context);
        tvTitle.setText(UiI18n.docTitle(spec, lang));
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setTextColor(isSelected ? theme.accentColor() : UiTheme.COLOR_TEXT_PRIMARY);
        tvTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(tvTitle);

        if (spec.isPinned()) {
            TextView pinBadge = theme.makeBadge(
                    UiI18n.pick(lang, "置顶", "Pinned"),
                    UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_SECONDARY);
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pLp.leftMargin = theme.dp(6);
            pinBadge.setLayoutParams(pLp);
            top.addView(pinBadge);
        }
        if (isSelected) {
            TextView curBadge = theme.makeBadge(
                    UiI18n.pick(lang, "当前", "Active"),
                    theme.accentSoftBg(), theme.accentColor());
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cLp.leftMargin = theme.dp(6);
            curBadge.setLayoutParams(cLp);
            top.addView(curBadge);
        }
        row.addView(top);

        TextView tvRule = theme.makeMutedLabel(UiI18n.timeRule(spec, lang));
        tvRule.setPadding(0, theme.dp(3), 0, 0);
        row.addView(tvRule);

        row.setOnClickListener(v -> {
            if (dialog != null && dialog.isShowing()) dialog.dismiss();
            if (listener != null) listener.onDocTypeSelected(spec);
        });
        return row;
    }
}

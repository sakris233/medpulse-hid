package com.bletyper.app.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import com.bletyper.app.AiMedicalClient;
import com.bletyper.app.MainActivity;
import com.bletyper.app.R;
import com.bletyper.app.ai.AiProtocol;
import com.bletyper.app.ble.BleDeviceMatcher;
import com.bletyper.app.ble.BleSessionManager;
import com.bletyper.app.model.ApiProviderPreset;
import com.bletyper.app.model.ThemePalette;
import com.bletyper.app.store.DischargePurgePolicy;

import java.util.List;

/**
 * Tab 4: Settings & Profile (v0.7).
 * Includes bilingual Simplified Chinese / English toggle in Appearance card right next to the 4
 * switchable accents and dual App Icon switcher (Formal + Tired Maid), minimal single-key API
 * settings, privacy redaction, 14-day retention scan, JSON backup export/import, and BLE management.
 */
public final class SettingsTabView {

    private final Context context;
    private final AppCoordinator coordinator;
    private final UiTheme theme;

    private final ScrollView rootView;

    // Doctor info
    private TextView tvDoctorTitle;
    private EditText etDoctorName;
    private EditText etDoctorDept;
    private Button btnSaveDoctor;

    // Appearance: Theme accents, Language switch, Dual App Icon
    private TextView tvAppearTitle;
    private TextView tvAppearSub;
    private LinearLayout accentRow;
    private TextView tvLangTitle;
    private TextView tvLangSub;
    private TextView btnLangZh;
    private TextView btnLangEn;
    private TextView tvIconTitle;
    private TextView tvIconSub;
    private LinearLayout iconPickerRow;

    // API config (Minimal Single-Key + Collapsible Advanced)
    private TextView tvApiTitle;
    private TextView tvPasteKey;
    private Spinner spPresets;
    private LinearLayout llCapabilityRow;
    private ImageView ivCapabilityIcon;
    private TextView tvCapabilityBadge;
    private EditText etApiKey;
    private ImageView ivKeyVisibility;
    private Button btnTestConn;
    private TextView tvTestResult;
    private LinearLayout llAdvancedHeader;
    private TextView tvAdvLabel;
    private TextView tvAdvancedTag;
    private ImageView ivAdvancedChevron;
    private LinearLayout llAdvancedBody;
    private LinearLayout llOverrideSwitchRow;
    private TextView tvOverrideTitle;
    private TextView tvOverrideSub;
    private Switch swCustomOverride;
    private TextView tvCustomEndpointNote;
    private EditText etBaseUrl;
    private EditText etChatModel;
    private EditText etAsrModel;
    private EditText etOcrModel;
    private TextView tvEndpointSummary;
    private Button btnResetAdvanced;
    private Button btnSaveAi;
    private int lastBoundPresetIndex = -1;
    private String activePresetId = null;
    private boolean apiKeyVisible = false;
    private boolean advancedExpanded = false;
    private boolean syncingApiFields = false;

    // Privacy & Backup
    private TextView tvPrivacyTitle;
    private TextView tvMaskTitle;
    private TextView tvMaskSub;
    private Switch swMaskPrivacy;
    private TextView tvPurgeTitle;
    private TextView tvPurgeSub;
    private Button btnScanPurge;
    private TextView tvPurgeResult;
    private TextView tvBackupTitle;
    private Button btnExportBackup;
    private Button btnImportBackup;

    // Multi-board BLE
    private TextView tvBleTitle;
    private TextView tvBleCompat;
    private Button btnBleConnect;
    private TextView tvBleStatus;
    private LinearLayout llBleDeviceList;
    private TextView tvUsbBadge;
    private TextView tvNumBadge;
    private TextView tvSpeedLabel;
    private final TextView[] speedPills = new TextView[3];
    private TextView tvEncLabel;
    private final TextView[] encodingPills = new TextView[2];
    private EditText etLcdName;
    private Button btnUpdateLcdName;
    private TextView tvVersionFooter;

    public SettingsTabView(Context context, AppCoordinator coordinator) {
        this.context = context;
        this.coordinator = coordinator;
        this.theme = coordinator.getUiTheme();
        this.rootView = buildView();
    }

    public View getView() {
        return rootView;
    }

    private String lang() {
        return coordinator.getAppLanguage();
    }

    private ScrollView buildView() {
        ScrollView sv = new ScrollView(context);
        sv.setBackgroundColor(UiTheme.COLOR_CANVAS);
        sv.setVerticalScrollBarEnabled(false);

        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(24));
        sv.addView(col);

        col.addView(buildDoctorProfileCard());
        col.addView(buildThemeAccentCard());
        col.addView(buildApiConfigCard());
        col.addView(buildPrivacyAndBackupCard());
        col.addView(buildBleCard());

        tvVersionFooter = theme.makeMutedLabel("medpulse～HID v0.7（v0.7.0） · 纯本地离线病历与蓝牙打字助手");
        tvVersionFooter.setGravity(Gravity.CENTER);
        tvVersionFooter.setPadding(0, theme.dp(8), 0, theme.dp(8));
        theme.applyTabularNums(tvVersionFooter);
        col.addView(tvVersionFooter);
        return sv;
    }

    private LinearLayout buildDoctorProfileCard() {
        LinearLayout card = theme.makeCard();
        tvDoctorTitle = theme.makeSectionTitle("医生信息（仅本地保存）");
        card.addView(tvDoctorTitle);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rLp.topMargin = theme.dp(8);
        row.setLayoutParams(rLp);

        etDoctorName = theme.makeInput("姓名（选填）", coordinator.getPrefs().getString("doctor_name", ""));
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nLp.rightMargin = theme.dp(8);
        etDoctorName.setLayoutParams(nLp);

        etDoctorDept = theme.makeInput("科室（选填）", coordinator.getPrefs().getString("doctor_dept", ""));
        etDoctorDept.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        row.addView(etDoctorName);
        row.addView(etDoctorDept);
        card.addView(row);

        btnSaveDoctor = theme.makeSecondaryButton("保存医生信息");
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = theme.dp(10);
        btnSaveDoctor.setLayoutParams(bLp);
        btnSaveDoctor.setOnClickListener(v -> {
            coordinator.getPrefs().edit()
                    .putString("doctor_name", etDoctorName.getText().toString().trim())
                    .putString("doctor_dept", etDoctorDept.getText().toString().trim())
                    .apply();
            coordinator.refreshAllTabs();
            coordinator.toast(UiI18n.pick(lang(), "医生信息已保存在本机", "Clinician profile saved locally"));
        });
        card.addView(btnSaveDoctor);
        return card;
    }

    private LinearLayout buildThemeAccentCard() {
        LinearLayout card = theme.makeCard();
        tvAppearTitle = theme.makeSectionTitle("外观");
        card.addView(tvAppearTitle);
        tvAppearSub = theme.makeMutedLabel("纯中性浅色画布搭配单主色，即时生效并本地持久化");
        tvAppearSub.setPadding(0, theme.dp(4), 0, theme.dp(10));
        card.addView(tvAppearSub);

        accentRow = new LinearLayout(context);
        accentRow.setOrientation(LinearLayout.HORIZONTAL);
        card.addView(accentRow);

        // Language Switcher Section (Simplified Chinese / English)
        View divLang = theme.makeDivider();
        ((LinearLayout.LayoutParams) divLang.getLayoutParams()).topMargin = theme.dp(14);
        ((LinearLayout.LayoutParams) divLang.getLayoutParams()).bottomMargin = theme.dp(12);
        card.addView(divLang);

        tvLangTitle = new TextView(context);
        tvLangTitle.setText("界面语言 / Language");
        tvLangTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvLangTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvLangTitle.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        card.addView(tvLangTitle);

        tvLangSub = theme.makeMutedLabel("切换中/英文界面、20 套标准文书、时限提醒与 AI 病历输出语言");
        tvLangSub.setPadding(0, theme.dp(2), 0, theme.dp(10));
        card.addView(tvLangSub);

        LinearLayout langSeg = new LinearLayout(context);
        langSeg.setOrientation(LinearLayout.HORIZONTAL);
        langSeg.setBackground(theme.subtleSurfaceDrawable(UiTheme.RADIUS_CONTROL));
        langSeg.setPadding(theme.dp(3), theme.dp(3), theme.dp(3), theme.dp(3));

        btnLangZh = new TextView(context);
        btnLangZh.setText("简体中文");
        btnLangZh.setGravity(Gravity.CENTER);
        btnLangZh.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        btnLangZh.setPadding(theme.dp(8), theme.dp(8), theme.dp(8), theme.dp(8));
        btnLangZh.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnLangZh.setOnClickListener(v -> coordinator.setAppLanguage(UiI18n.LANG_ZH));

        btnLangEn = new TextView(context);
        btnLangEn.setText("English");
        btnLangEn.setGravity(Gravity.CENTER);
        btnLangEn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        btnLangEn.setPadding(theme.dp(8), theme.dp(8), theme.dp(8), theme.dp(8));
        btnLangEn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnLangEn.setOnClickListener(v -> coordinator.setAppLanguage(UiI18n.LANG_EN));

        langSeg.addView(btnLangZh);
        langSeg.addView(btnLangEn);
        card.addView(langSeg);

        // Dual App Icon Switcher (preserved intact: Formal + Tired Maid)
        View divIcon = theme.makeDivider();
        ((LinearLayout.LayoutParams) divIcon.getLayoutParams()).topMargin = theme.dp(14);
        ((LinearLayout.LayoutParams) divIcon.getLayoutParams()).bottomMargin = theme.dp(12);
        card.addView(divIcon);

        tvIconTitle = new TextView(context);
        tvIconTitle.setText("应用图标");
        tvIconTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvIconTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvIconTitle.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        card.addView(tvIconTitle);

        tvIconSub = theme.makeMutedLabel("切换桌面启动图标，保留全部本地病历草稿");
        tvIconSub.setPadding(0, theme.dp(2), 0, theme.dp(10));
        card.addView(tvIconSub);

        iconPickerRow = new LinearLayout(context);
        iconPickerRow.setOrientation(LinearLayout.HORIZONTAL);
        card.addView(iconPickerRow);
        return card;
    }

    private void renderLanguageSegmented() {
        boolean isEn = UiI18n.isEn(lang());
        btnLangZh.setBackground(!isEn ? theme.rounded(UiTheme.COLOR_CARD, 8) : null);
        btnLangZh.setTextColor(!isEn ? theme.accentColor() : UiTheme.COLOR_TEXT_SECONDARY);
        btnLangZh.setTypeface(!isEn ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);

        btnLangEn.setBackground(isEn ? theme.rounded(UiTheme.COLOR_CARD, 8) : null);
        btnLangEn.setTextColor(isEn ? theme.accentColor() : UiTheme.COLOR_TEXT_SECONDARY);
        btnLangEn.setTypeface(isEn ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    private void renderAppIconPicker() {
        if (iconPickerRow == null) return;
        String lang = lang();
        iconPickerRow.removeAllViews();
        String activeStyle = coordinator.getAppIconStyle();
        String[][] options = {
                {MainActivity.ICON_STYLE_FORMAL,
                        UiI18n.pick(lang, "正式临床版", "Clinical Formal"),
                        UiI18n.pick(lang, "默认桌面图标", "Default Launcher Icon")},
                {MainActivity.ICON_STYLE_MAID,
                        UiI18n.pick(lang, "累趴下的女仆", "Tired Maid"),
                        UiI18n.pick(lang, "硬件同款趣味图标", "Matching Hardware Icon")}
        };
        int[] drawables = {
                R.drawable.ic_icon_preview_formal,
                R.drawable.ic_icon_preview_maid
        };

        for (int i = 0; i < options.length; i++) {
            final String styleKey = options[i][0];
            final boolean selected = styleKey.equals(activeStyle);

            LinearLayout tile = new LinearLayout(context);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER_HORIZONTAL);
            tile.setBackground(selected
                    ? theme.rounded(UiTheme.COLOR_CARD, UiTheme.RADIUS_CONTROL, theme.accentColor(), 2)
                    : theme.rounded(UiTheme.COLOR_CARD, UiTheme.RADIUS_CONTROL, UiTheme.COLOR_BORDER_SUBTLE, 1));
            tile.setPadding(theme.dp(12), theme.dp(12), theme.dp(12), theme.dp(12));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = theme.dp(8);
            tile.setLayoutParams(lp);

            ImageView iv = new ImageView(context);
            iv.setImageResource(drawables[i]);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setClipToOutline(true);
            iv.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), theme.dp(12));
                }
            });
            LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(theme.dp(56), theme.dp(56));
            ivLp.bottomMargin = theme.dp(8);
            iv.setLayoutParams(ivLp);
            tile.addView(iv);

            TextView tvTitle = new TextView(context);
            tvTitle.setText(options[i][1]);
            tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
            tvTitle.setTextColor(selected ? theme.accentColor() : UiTheme.COLOR_TEXT_PRIMARY);
            tvTitle.setGravity(Gravity.CENTER);
            tile.addView(tvTitle);

            TextView tvSub = theme.makeMutedLabel(options[i][2]);
            tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            tvSub.setGravity(Gravity.CENTER);
            tvSub.setPadding(0, theme.dp(2), 0, 0);
            tile.addView(tvSub);

            if (selected) {
                TextView badge = theme.makeBadge(
                        UiI18n.pick(lang, "当前使用", "Active"),
                        theme.accentSoftBg(), theme.accentColor());
                LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                bLp.topMargin = theme.dp(6);
                badge.setLayoutParams(bLp);
                tile.addView(badge);
            }

            tile.setOnClickListener(v -> coordinator.applyAppIconStyle(styleKey));
            iconPickerRow.addView(tile);
        }
    }

    private void renderAccentSwatches() {
        String lang = lang();
        accentRow.removeAllViews();
        ThemePalette.Accent current = theme.getAccent();
        ThemePalette.Accent[] accents = ThemePalette.Accent.values();
        for (int i = 0; i < accents.length; i++) {
            final ThemePalette.Accent a = accents[i];
            boolean selected = (a == current);

            LinearLayout tile = new LinearLayout(context);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setBackground(selected
                    ? theme.rounded(UiTheme.COLOR_CARD, UiTheme.RADIUS_CONTROL, a.argb(), 2)
                    : theme.subtleSurfaceDrawable(UiTheme.RADIUS_CONTROL));
            tile.setPadding(theme.dp(6), theme.dp(10), theme.dp(6), theme.dp(10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = theme.dp(8);
            tile.setLayoutParams(lp);

            View swatch = new View(context);
            swatch.setBackground(theme.rounded(a.argb(), 999));
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(theme.dp(22), theme.dp(22));
            sLp.bottomMargin = theme.dp(6);
            swatch.setLayoutParams(sLp);
            tile.addView(swatch);

            TextView lbl = new TextView(context);
            lbl.setText(UiI18n.accentDisplayName(a, lang));
            lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            lbl.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            lbl.setTextColor(selected ? a.argb() : UiTheme.COLOR_TEXT_SECONDARY);
            lbl.setSingleLine(true);
            tile.addView(lbl);

            tile.setOnClickListener(v -> coordinator.applyThemeAccent(a));
            accentRow.addView(tile);
        }
    }

    private LinearLayout buildApiConfigCard() {
        LinearLayout card = theme.makeCard();

        LinearLayout head = new LinearLayout(context);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        tvApiTitle = theme.makeSectionTitle("大模型 API 配置");
        tvApiTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(tvApiTitle);

        tvPasteKey = new TextView(context);
        tvPasteKey.setText("粘贴 Key");
        tvPasteKey.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvPasteKey.setTypeface(Typeface.DEFAULT_BOLD);
        tvPasteKey.setTextColor(theme.accentColor());
        tvPasteKey.setPadding(theme.dp(8), theme.dp(4), theme.dp(2), theme.dp(4));
        tvPasteKey.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence txt = cm.getPrimaryClip().getItemAt(0).coerceToText(context);
                if (txt != null && !txt.toString().trim().isEmpty()) {
                    etApiKey.setText(txt.toString().trim());
                    persistApiConfigSilently();
                    coordinator.toast(UiI18n.pick(lang(), "已粘贴 API Key", "API key pasted"));
                    return;
                }
            }
            coordinator.toast(UiI18n.pick(lang(), "剪贴板为空", "Clipboard is empty"));
        });
        head.addView(tvPasteKey);
        card.addView(head);

        List<ApiProviderPreset> presets = ApiProviderPreset.presets();
        String[] presetLabels = new String[presets.size()];
        for (int i = 0; i < presets.size(); i++) {
            presetLabels[i] = presets.get(i).displayName;
        }

        spPresets = new Spinner(context);
        spPresets.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, presetLabels));
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        spLp.topMargin = theme.dp(10);
        spPresets.setLayoutParams(spLp);
        card.addView(spPresets);

        llCapabilityRow = new LinearLayout(context);
        llCapabilityRow.setOrientation(LinearLayout.HORIZONTAL);
        llCapabilityRow.setGravity(Gravity.CENTER_VERTICAL);
        llCapabilityRow.setBackground(theme.rounded(theme.accentSoftBg(), 8));
        llCapabilityRow.setPadding(theme.dp(10), theme.dp(8), theme.dp(10), theme.dp(8));
        LinearLayout.LayoutParams capLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        capLp.topMargin = theme.dp(8);
        llCapabilityRow.setLayoutParams(capLp);

        ivCapabilityIcon = UiIcons.makeIconView(context, UiIcons.Icon.SHIELD, 14, theme.accentColor());
        LinearLayout.LayoutParams ciLp = new LinearLayout.LayoutParams(theme.dp(14), theme.dp(14));
        ciLp.rightMargin = theme.dp(6);
        ivCapabilityIcon.setLayoutParams(ciLp);
        llCapabilityRow.addView(ivCapabilityIcon);

        tvCapabilityBadge = new TextView(context);
        tvCapabilityBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvCapabilityBadge.setTypeface(Typeface.DEFAULT_BOLD);
        tvCapabilityBadge.setTextColor(theme.accentColor());
        tvCapabilityBadge.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        llCapabilityRow.addView(tvCapabilityBadge);
        card.addView(llCapabilityRow);

        LinearLayout keyRow = new LinearLayout(context);
        keyRow.setOrientation(LinearLayout.HORIZONTAL);
        keyRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams krLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        krLp.topMargin = theme.dp(10);
        keyRow.setLayoutParams(krLp);

        LinearLayout keyInputWrap = new LinearLayout(context);
        keyInputWrap.setOrientation(LinearLayout.HORIZONTAL);
        keyInputWrap.setGravity(Gravity.CENTER_VERTICAL);
        keyInputWrap.setBackground(theme.inputDrawable());
        keyInputWrap.setPadding(theme.dp(12), theme.dp(2), theme.dp(4), theme.dp(2));
        LinearLayout.LayoutParams kiwLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        kiwLp.rightMargin = theme.dp(8);
        keyInputWrap.setLayoutParams(kiwLp);

        etApiKey = new EditText(context);
        etApiKey.setHintTextColor(UiTheme.COLOR_TEXT_MUTED);
        etApiKey.setSingleLine(true);
        etApiKey.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        etApiKey.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        etApiKey.setBackgroundColor(Color.TRANSPARENT);
        etApiKey.setPadding(0, theme.dp(8), theme.dp(4), theme.dp(8));
        etApiKey.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        etApiKey.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        keyInputWrap.addView(etApiKey);

        ivKeyVisibility = UiIcons.makeIconView(context, UiIcons.Icon.EYE, 18, UiTheme.COLOR_TEXT_SECONDARY);
        ivKeyVisibility.setPadding(theme.dp(8), theme.dp(8), theme.dp(8), theme.dp(8));
        ivKeyVisibility.setLayoutParams(new LinearLayout.LayoutParams(theme.dp(34), theme.dp(34)));
        ivKeyVisibility.setOnClickListener(v -> {
            apiKeyVisible = !apiKeyVisible;
            applyApiKeyMaskStyle();
        });
        keyInputWrap.addView(ivKeyVisibility);
        keyRow.addView(keyInputWrap);

        btnTestConn = theme.makeCompactButton("测试连接", theme.accentColor(), Color.WHITE);
        btnTestConn.setMinHeight(theme.dp(40));
        btnTestConn.setMinimumHeight(theme.dp(40));
        btnTestConn.setPadding(theme.dp(12), theme.dp(8), theme.dp(12), theme.dp(8));
        btnTestConn.setOnClickListener(v -> runConnectionTest());
        keyRow.addView(btnTestConn);
        card.addView(keyRow);

        tvTestResult = theme.makeMutedLabel("");
        tvTestResult.setVisibility(View.GONE);
        tvTestResult.setPadding(theme.dp(10), theme.dp(7), theme.dp(10), theme.dp(7));
        theme.applyTabularNums(tvTestResult);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trLp.topMargin = theme.dp(8);
        tvTestResult.setLayoutParams(trLp);
        card.addView(tvTestResult);

        View advDiv = theme.makeDivider();
        ((LinearLayout.LayoutParams) advDiv.getLayoutParams()).topMargin = theme.dp(12);
        card.addView(advDiv);

        llAdvancedHeader = new LinearLayout(context);
        llAdvancedHeader.setOrientation(LinearLayout.HORIZONTAL);
        llAdvancedHeader.setGravity(Gravity.CENTER_VERTICAL);
        llAdvancedHeader.setPadding(theme.dp(2), theme.dp(10), theme.dp(2), theme.dp(2));
        llAdvancedHeader.setOnClickListener(v -> {
            ApiProviderPreset cur = getSelectedPreset();
            advancedExpanded = cur.doesRequireCustomEndpoint() || !advancedExpanded;
            updateAdvancedSectionUi(cur);
        });

        tvAdvLabel = new TextView(context);
        tvAdvLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvAdvLabel.setTypeface(Typeface.DEFAULT_BOLD);
        tvAdvLabel.setTextColor(UiTheme.COLOR_TEXT_SECONDARY);
        tvAdvLabel.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        llAdvancedHeader.addView(tvAdvLabel);

        tvAdvancedTag = theme.makeBadge("默认路由", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_MUTED);
        LinearLayout.LayoutParams atLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        atLp.rightMargin = theme.dp(6);
        tvAdvancedTag.setLayoutParams(atLp);
        llAdvancedHeader.addView(tvAdvancedTag);

        ivAdvancedChevron = UiIcons.makeIconView(context, UiIcons.Icon.CHEVRON_RIGHT, 16, UiTheme.COLOR_TEXT_MUTED);
        llAdvancedHeader.addView(ivAdvancedChevron, new LinearLayout.LayoutParams(theme.dp(16), theme.dp(16)));
        card.addView(llAdvancedHeader);

        llAdvancedBody = new LinearLayout(context);
        llAdvancedBody.setOrientation(LinearLayout.VERTICAL);
        llAdvancedBody.setVisibility(View.GONE);
        LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        abLp.topMargin = theme.dp(8);
        llAdvancedBody.setLayoutParams(abLp);

        llOverrideSwitchRow = new LinearLayout(context);
        llOverrideSwitchRow.setOrientation(LinearLayout.HORIZONTAL);
        llOverrideSwitchRow.setGravity(Gravity.CENTER_VERTICAL);
        llOverrideSwitchRow.setBackground(theme.subtleSurfaceDrawable(8));
        llOverrideSwitchRow.setPadding(theme.dp(10), theme.dp(8), theme.dp(10), theme.dp(8));

        LinearLayout swTextCol = new LinearLayout(context);
        swTextCol.setOrientation(LinearLayout.VERTICAL);
        swTextCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvOverrideTitle = new TextView(context);
        tvOverrideTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvOverrideTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvOverrideTitle.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        swTextCol.addView(tvOverrideTitle);
        tvOverrideSub = theme.makeMutedLabel("");
        tvOverrideSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        swTextCol.addView(tvOverrideSub);
        llOverrideSwitchRow.addView(swTextCol);

        swCustomOverride = new Switch(context);
        swCustomOverride.setChecked(false);
        swCustomOverride.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (syncingApiFields) return;
            ApiProviderPreset cur = getSelectedPreset();
            updateAdvancedSectionUi(cur);
            persistApiConfigSilently();
            updateEndpointSummary(readConfigFromFields());
        });
        llOverrideSwitchRow.addView(swCustomOverride);
        llAdvancedBody.addView(llOverrideSwitchRow);

        tvCustomEndpointNote = theme.makeMutedLabel("");
        tvCustomEndpointNote.setBackground(theme.rounded(UiTheme.COLOR_AMBER_BG, 8));
        tvCustomEndpointNote.setTextColor(UiTheme.COLOR_AMBER_TEXT);
        tvCustomEndpointNote.setPadding(theme.dp(10), theme.dp(8), theme.dp(10), theme.dp(8));
        tvCustomEndpointNote.setVisibility(View.GONE);
        llAdvancedBody.addView(tvCustomEndpointNote);

        etBaseUrl = theme.makeInput("", "");
        etChatModel = theme.makeInput("", "");
        etAsrModel = theme.makeInput("", "");
        etOcrModel = theme.makeInput("", "");
        llAdvancedBody.addView(etBaseUrl);
        llAdvancedBody.addView(etChatModel);
        llAdvancedBody.addView(etAsrModel);
        llAdvancedBody.addView(etOcrModel);

        tvEndpointSummary = theme.makeMutedLabel("");
        tvEndpointSummary.setBackground(theme.subtleSurfaceDrawable(8));
        tvEndpointSummary.setPadding(theme.dp(10), theme.dp(8), theme.dp(10), theme.dp(8));
        tvEndpointSummary.setLineSpacing(theme.dp(3), 1.0f);
        LinearLayout.LayoutParams esLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        esLp.topMargin = theme.dp(8);
        tvEndpointSummary.setLayoutParams(esLp);
        llAdvancedBody.addView(tvEndpointSummary);

        LinearLayout advBtns = new LinearLayout(context);
        advBtns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams advBLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        advBLp.topMargin = theme.dp(10);
        advBtns.setLayoutParams(advBLp);

        btnResetAdvanced = theme.makeSecondaryButton("恢复默认");
        LinearLayout.LayoutParams rstLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rstLp.rightMargin = theme.dp(8);
        btnResetAdvanced.setLayoutParams(rstLp);
        btnResetAdvanced.setOnClickListener(v -> resetCurrentPresetOverrides());

        btnSaveAi = theme.makePrimaryButton("保存配置");
        btnSaveAi.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnSaveAi.setOnClickListener(v -> saveCurrentApiConfig());

        advBtns.addView(btnResetAdvanced);
        advBtns.addView(btnSaveAi);
        llAdvancedBody.addView(advBtns);
        card.addView(llAdvancedBody);

        TextWatcher liveSaver = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (syncingApiFields) return;
                persistApiConfigSilently();
                updateEndpointSummary(readConfigFromFields());
            }
        };
        etApiKey.addTextChangedListener(liveSaver);
        etBaseUrl.addTextChangedListener(liveSaver);
        etChatModel.addTextChangedListener(liveSaver);
        etAsrModel.addTextChangedListener(liveSaver);
        etOcrModel.addTextChangedListener(liveSaver);

        spPresets.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                if (syncingApiFields) return;
                ApiProviderPreset nextPreset = presets.get(pos);
                if (activePresetId != null && !activePresetId.equals(nextPreset.id)) {
                    persistPresetFieldsForId(activePresetId);
                    lastBoundPresetIndex = pos;
                    bindPresetFields(nextPreset);
                    persistApiConfigSilently();
                    tvTestResult.setVisibility(View.GONE);
                    coordinator.refreshAllTabs();
                } else {
                    activePresetId = nextPreset.id;
                    lastBoundPresetIndex = pos;
                    updateCapabilityBadgeUi(nextPreset);
                    updateAdvancedSectionUi(nextPreset);
                    updateEndpointSummary(readConfigFromFields());
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        return card;
    }

    private ApiProviderPreset getSelectedPreset() {
        if (activePresetId != null && !activePresetId.isEmpty()) {
            ApiProviderPreset active = ApiProviderPreset.findById(activePresetId);
            if (active != null) return active;
        }
        List<ApiProviderPreset> presets = ApiProviderPreset.presets();
        int idx = spPresets != null ? spPresets.getSelectedItemPosition() : 0;
        if (idx < 0 || idx >= presets.size()) idx = 0;
        return presets.get(idx);
    }

    private void applyApiKeyMaskStyle() {
        if (etApiKey == null || ivKeyVisibility == null) return;
        int selStart = Math.max(0, etApiKey.getSelectionStart());
        int selEnd = Math.max(0, etApiKey.getSelectionEnd());
        if (apiKeyVisible) {
            etApiKey.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
            ivKeyVisibility.setImageDrawable(UiIcons.create(context, UiIcons.Icon.EYE_OFF, 18, theme.accentColor()));
        } else {
            etApiKey.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            ivKeyVisibility.setImageDrawable(UiIcons.create(context, UiIcons.Icon.EYE, 18, UiTheme.COLOR_TEXT_SECONDARY));
        }
        etApiKey.setSelection(Math.min(selStart, etApiKey.length()), Math.min(selEnd, etApiKey.length()));
    }

    private void updateCapabilityBadgeUi(ApiProviderPreset preset) {
        if (tvCapabilityBadge == null || preset == null) return;
        String lang = lang();
        boolean isCustom = preset.doesRequireCustomEndpoint();
        tvCapabilityBadge.setText(UiI18n.isEn(lang)
                ? (isCustom
                        ? "Custom Endpoint: configure Chat, ASR, and OCR manually"
                        : "Single Key covers: Voice ASR · HD OCR · Clinical Drafting")
                : preset.getCapabilityBadge());
        int bg = isCustom ? UiTheme.COLOR_AMBER_BG : theme.accentSoftBg();
        int fg = isCustom ? UiTheme.COLOR_AMBER_TEXT : theme.accentColor();
        llCapabilityRow.setBackground(theme.rounded(bg, 8));
        tvCapabilityBadge.setTextColor(fg);
        ivCapabilityIcon.setImageDrawable(UiIcons.create(
                context, isCustom ? UiIcons.Icon.ALERT : UiIcons.Icon.SHIELD, 14, fg));
    }

    private void updateAdvancedSectionUi(ApiProviderPreset preset) {
        if (llAdvancedBody == null || preset == null) return;
        String lang = lang();
        boolean isCustom = preset.doesRequireCustomEndpoint();
        if (isCustom) advancedExpanded = true;
        boolean effectiveOverride = isCustom || (swCustomOverride != null && swCustomOverride.isChecked());

        llAdvancedBody.setVisibility(advancedExpanded ? View.VISIBLE : View.GONE);
        ivAdvancedChevron.setImageDrawable(UiIcons.create(
                context,
                advancedExpanded ? UiIcons.Icon.CHEVRON_DOWN : UiIcons.Icon.CHEVRON_RIGHT,
                16,
                UiTheme.COLOR_TEXT_MUTED));

        if (isCustom) {
            tvAdvancedTag.setText(UiI18n.pick(lang, "需配置", "Required"));
            tvAdvancedTag.setBackground(theme.rounded(UiTheme.COLOR_AMBER_BG, UiTheme.RADIUS_BADGE));
            tvAdvancedTag.setTextColor(UiTheme.COLOR_AMBER_TEXT);
        } else if (effectiveOverride) {
            tvAdvancedTag.setText(UiI18n.pick(lang, "已覆写", "Custom"));
            tvAdvancedTag.setBackground(theme.rounded(theme.accentSoftBg(), UiTheme.RADIUS_BADGE));
            tvAdvancedTag.setTextColor(theme.accentColor());
        } else {
            tvAdvancedTag.setText(UiI18n.pick(lang, "默认路由", "Default"));
            tvAdvancedTag.setBackground(theme.rounded(UiTheme.COLOR_SURFACE, UiTheme.RADIUS_BADGE));
            tvAdvancedTag.setTextColor(UiTheme.COLOR_TEXT_MUTED);
        }

        llOverrideSwitchRow.setVisibility(isCustom ? View.GONE : View.VISIBLE);
        tvCustomEndpointNote.setVisibility(isCustom ? View.VISIBLE : View.GONE);
        updateAdvancedInputsEnabled(preset, effectiveOverride);
    }

    private void updateAdvancedInputsEnabled(ApiProviderPreset preset, boolean overrideEnabled) {
        String lang = lang();
        boolean editable = preset.doesRequireCustomEndpoint() || overrideEnabled;
        float alpha = editable ? 1.0f : 0.55f;
        etBaseUrl.setEnabled(editable);
        etChatModel.setEnabled(editable);
        etAsrModel.setEnabled(editable);
        etOcrModel.setEnabled(editable);
        etBaseUrl.setAlpha(alpha);
        etChatModel.setAlpha(alpha);
        etAsrModel.setAlpha(alpha);
        etOcrModel.setAlpha(alpha);

        String defLbl = UiI18n.pick(lang, "默认：", "Default: ");
        etBaseUrl.setHint(preset.baseUrl.isEmpty()
                ? UiI18n.pick(lang, "API Base URL（例如 https://api.example.com）", "API Base URL (e.g. https://api.example.com)")
                : (defLbl + preset.baseUrl));
        etChatModel.setHint("Chat " + defLbl + preset.chatModel);
        etAsrModel.setHint("ASR " + defLbl + preset.asrModel);
        etOcrModel.setHint("OCR " + defLbl + preset.ocrModel);
    }

    private void bindPresetFields(ApiProviderPreset preset) {
        SharedPreferences prefs = coordinator.getPrefs();
        String pKey = preset.id;
        boolean savedOverride = preset.doesRequireCustomEndpoint()
                || prefs.getBoolean("ai_override_enabled_" + pKey, false);
        String savedBase = prefs.getString("ai_override_base_" + pKey, "");
        String savedChat = prefs.getString("ai_override_chat_" + pKey, "");
        String savedAsr = prefs.getString("ai_override_asr_" + pKey, "");
        String savedOcr = prefs.getString("ai_override_ocr_" + pKey, "");
        String savedApiKey = prefs.getString("ai_api_key_" + pKey, "");

        syncingApiFields = true;
        activePresetId = pKey;
        swCustomOverride.setChecked(savedOverride);
        etApiKey.setText(savedApiKey);
        etBaseUrl.setText(savedBase);
        etChatModel.setText(savedChat);
        etAsrModel.setText(savedAsr);
        etOcrModel.setText(savedOcr);
        advancedExpanded = preset.doesRequireCustomEndpoint() || savedOverride;
        syncingApiFields = false;

        updateCapabilityBadgeUi(preset);
        updateAdvancedSectionUi(preset);
        updateEndpointSummary(readConfigFromFields());
    }

    private void persistPresetFieldsForId(String presetId) {
        if (presetId == null || presetId.trim().isEmpty()) return;
        ApiProviderPreset p = ApiProviderPreset.findById(presetId);
        if (p == null) return;
        boolean ov = p.doesRequireCustomEndpoint() || swCustomOverride.isChecked();
        coordinator.getPrefs().edit()
                .putBoolean("v05_api_key_migrated", true)
                .putBoolean("ai_override_enabled_" + p.id, ov)
                .putString("ai_api_key_" + p.id, etApiKey.getText().toString().trim())
                .putString("ai_override_base_" + p.id, etBaseUrl.getText().toString().trim())
                .putString("ai_override_chat_" + p.id, etChatModel.getText().toString().trim())
                .putString("ai_override_asr_" + p.id, etAsrModel.getText().toString().trim())
                .putString("ai_override_ocr_" + p.id, etOcrModel.getText().toString().trim())
                .apply();
    }

    private void persistApiConfigSilently() {
        AppCoordinator.ApiConfig cfg = readConfigFromFields();
        coordinator.saveApiConfig(cfg);
    }

    private void resetCurrentPresetOverrides() {
        ApiProviderPreset preset = getSelectedPreset();
        syncingApiFields = true;
        swCustomOverride.setChecked(preset.doesRequireCustomEndpoint());
        etBaseUrl.setText("");
        etChatModel.setText("");
        etAsrModel.setText("");
        etOcrModel.setText("");
        if (!preset.doesRequireCustomEndpoint()) {
            advancedExpanded = false;
        }
        syncingApiFields = false;
        persistApiConfigSilently();
        updateAdvancedSectionUi(preset);
        updateEndpointSummary(readConfigFromFields());
        coordinator.toast(UiI18n.pick(lang(),
                "已恢复 " + preset.displayName + " 官方默认路由",
                "Restored official defaults for " + preset.displayName));
    }

    private void updateEndpointSummary(AppCoordinator.ApiConfig cfg) {
        if (tvEndpointSummary == null || cfg == null) return;
        String missing = UiI18n.pick(lang(), "未填写地址", "Not set");
        String chatUrl = AiProtocol.resolveChatUrl(cfg.preset, cfg.baseUrl);
        String asrUrl = AiProtocol.resolveAsrUrl(cfg.preset, cfg.baseUrl);
        String ocrUrl = AiProtocol.resolveOcrUrl(cfg.preset, cfg.baseUrl);
        String summary = "Chat: " + cfg.chatModel + "  (" + (chatUrl.isEmpty() ? missing : chatUrl) + ")\n"
                + "ASR: " + cfg.asrModel + "  (" + (asrUrl.isEmpty() ? missing : asrUrl) + ")\n"
                + "OCR: " + cfg.ocrModel + "  (" + (ocrUrl.isEmpty() ? missing : ocrUrl) + ")";
        tvEndpointSummary.setText(summary);
    }

    private AppCoordinator.ApiConfig readConfigFromFields() {
        ApiProviderPreset p = getSelectedPreset();
        boolean ovEnabled = p.doesRequireCustomEndpoint() || (swCustomOverride != null && swCustomOverride.isChecked());
        return new AppCoordinator.ApiConfig(
                p,
                etBaseUrl.getText().toString().trim(),
                etChatModel.getText().toString().trim(),
                etAsrModel.getText().toString().trim(),
                etOcrModel.getText().toString().trim(),
                etApiKey.getText().toString().trim(),
                ovEnabled
        );
    }

    private void saveCurrentApiConfig() {
        AppCoordinator.ApiConfig cfg = readConfigFromFields();
        coordinator.saveApiConfig(cfg);
        updateEndpointSummary(cfg);
        updateAdvancedSectionUi(cfg.preset);
        coordinator.refreshAllTabs();
        coordinator.toast(UiI18n.pick(lang(), "接口配置已保存：", "Saved API config: ") + cfg.preset.displayName);
    }

    private void runConnectionTest() {
        String lang = lang();
        AppCoordinator.ApiConfig cfg = readConfigFromFields();
        coordinator.saveApiConfig(cfg);
        btnTestConn.setEnabled(false);
        btnTestConn.setText(UiI18n.pick(lang, "检测中...", "Testing..."));
        tvTestResult.setVisibility(View.VISIBLE);
        tvTestResult.setBackground(theme.subtleSurfaceDrawable(8));
        tvTestResult.setTextColor(UiTheme.COLOR_TEXT_SECONDARY);
        tvTestResult.setText(UiI18n.pick(lang,
                "正在探测 " + cfg.preset.displayName + " 连通性...",
                "Testing " + cfg.preset.displayName + "..."));

        AiMedicalClient.testConnection(cfg.preset, cfg.baseUrl, cfg.chatModel, cfg.apiKey, result ->
                coordinator.runOnUi(() -> {
                    String curLang = lang();
                    btnTestConn.setEnabled(true);
                    btnTestConn.setText(UiI18n.pick(curLang, "测试连接", "Test"));
                    tvTestResult.setVisibility(View.VISIBLE);
                    if (result.success) {
                        tvTestResult.setBackground(theme.rounded(UiTheme.COLOR_GREEN_BG, 8));
                        tvTestResult.setTextColor(UiTheme.COLOR_GREEN_TEXT);
                        tvTestResult.setText(UiI18n.pick(curLang, "已连接 · ", "Connected · ")
                                + result.latencyMs + "ms · " + cfg.preset.displayName);
                    } else {
                        tvTestResult.setBackground(theme.rounded(UiTheme.COLOR_RED_BG, 8));
                        tvTestResult.setTextColor(UiTheme.COLOR_RED_TEXT);
                        tvTestResult.setText(result.message);
                    }
                }));
    }

    private LinearLayout buildPrivacyAndBackupCard() {
        LinearLayout card = theme.makeCard();
        tvPrivacyTitle = theme.makeSectionTitle("隐私与本地数据");
        card.addView(tvPrivacyTitle);

        LinearLayout maskRow = new LinearLayout(context);
        maskRow.setOrientation(LinearLayout.HORIZONTAL);
        maskRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams mrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mrLp.topMargin = theme.dp(12);
        maskRow.setLayoutParams(mrLp);

        LinearLayout maskText = new LinearLayout(context);
        maskText.setOrientation(LinearLayout.VERTICAL);
        maskText.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tvMaskTitle = new TextView(context);
        tvMaskTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvMaskTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvMaskTitle.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        maskText.addView(tvMaskTitle);

        tvMaskSub = theme.makeMutedLabel("");
        tvMaskSub.setPadding(0, theme.dp(2), theme.dp(8), 0);
        maskText.addView(tvMaskSub);
        maskRow.addView(maskText);

        swMaskPrivacy = new Switch(context);
        swMaskPrivacy.setChecked(coordinator.getStore().getMaskPhoneAndId());
        swMaskPrivacy.setOnCheckedChangeListener((buttonView, isChecked) -> coordinator.setMaskPhoneAndId(isChecked));
        maskRow.addView(swMaskPrivacy);
        card.addView(maskRow);

        View div1 = theme.makeDivider();
        ((LinearLayout.LayoutParams) div1.getLayoutParams()).topMargin = theme.dp(12);
        ((LinearLayout.LayoutParams) div1.getLayoutParams()).bottomMargin = theme.dp(12);
        card.addView(div1);

        LinearLayout purgeRow = new LinearLayout(context);
        purgeRow.setOrientation(LinearLayout.HORIZONTAL);
        purgeRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout purgeText = new LinearLayout(context);
        purgeText.setOrientation(LinearLayout.VERTICAL);
        purgeText.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tvPurgeTitle = new TextView(context);
        tvPurgeTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvPurgeTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvPurgeTitle.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        theme.applyTabularNums(tvPurgeTitle);
        purgeText.addView(tvPurgeTitle);

        tvPurgeSub = theme.makeMutedLabel("");
        tvPurgeSub.setPadding(0, theme.dp(2), theme.dp(8), 0);
        purgeText.addView(tvPurgeSub);
        purgeRow.addView(purgeText);

        btnScanPurge = theme.makeCompactButton("立即扫描清理", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_PRIMARY);
        btnScanPurge.setOnClickListener(v -> {
            DischargePurgePolicy.PurgeResult res = coordinator.getStore()
                    .refreshDischargeRetention(System.currentTimeMillis());
            coordinator.refreshAllTabs();
            tvPurgeResult.setVisibility(View.VISIBLE);
            tvPurgeResult.setText(UiI18n.pick(lang(),
                    "扫描完成：已清理到期出院记录 " + res.deletedCount + " 条",
                    "Scan complete: purged " + res.deletedCount + " expired record(s)"));
            coordinator.toast(tvPurgeResult.getText().toString());
        });
        purgeRow.addView(btnScanPurge);
        card.addView(purgeRow);

        tvPurgeResult = theme.makeMutedLabel("");
        tvPurgeResult.setVisibility(View.GONE);
        tvPurgeResult.setPadding(0, theme.dp(6), 0, 0);
        theme.applyTabularNums(tvPurgeResult);
        card.addView(tvPurgeResult);

        View div2 = theme.makeDivider();
        ((LinearLayout.LayoutParams) div2.getLayoutParams()).topMargin = theme.dp(12);
        ((LinearLayout.LayoutParams) div2.getLayoutParams()).bottomMargin = theme.dp(12);
        card.addView(div2);

        tvBackupTitle = new TextView(context);
        tvBackupTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvBackupTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvBackupTitle.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        card.addView(tvBackupTitle);

        LinearLayout bkBtns = new LinearLayout(context);
        bkBtns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = theme.dp(10);
        bkBtns.setLayoutParams(bLp);

        btnExportBackup = theme.makeSecondaryButton("导出 JSON 备份");
        LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        eLp.rightMargin = theme.dp(8);
        btnExportBackup.setLayoutParams(eLp);
        btnExportBackup.setOnClickListener(v -> coordinator.launchBackupExport());

        btnImportBackup = theme.makeSecondaryButton("从 JSON 导入");
        btnImportBackup.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnImportBackup.setOnClickListener(v -> coordinator.launchBackupImport());

        bkBtns.addView(btnExportBackup);
        bkBtns.addView(btnImportBackup);
        card.addView(bkBtns);
        return card;
    }

    private LinearLayout buildBleCard() {
        LinearLayout card = theme.makeCard();

        LinearLayout head = new LinearLayout(context);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        tvBleTitle = theme.makeSectionTitle("medpulse～HID 硬件打字机");
        tvBleTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(tvBleTitle);

        btnBleConnect = theme.makeCompactButton("连接设备", theme.accentColor(), Color.WHITE);
        btnBleConnect.setOnClickListener(v -> {
            if (coordinator.getBle().isConnected()) {
                coordinator.getBle().disconnect();
                coordinator.toast(UiI18n.pick(lang(), "已断开蓝牙打字机", "Disconnected BLE typer"));
            } else {
                coordinator.getBle().startScanAndConnect(coordinator);
            }
        });
        head.addView(btnBleConnect);
        card.addView(head);

        tvBleCompat = theme.makeMutedLabel("");
        tvBleCompat.setPadding(0, theme.dp(4), 0, theme.dp(2));
        card.addView(tvBleCompat);

        tvBleStatus = theme.makeMutedLabel("");
        tvBleStatus.setPadding(0, theme.dp(2), 0, theme.dp(8));
        theme.applyTabularNums(tvBleStatus);
        card.addView(tvBleStatus);

        llBleDeviceList = new LinearLayout(context);
        llBleDeviceList.setOrientation(LinearLayout.VERTICAL);
        llBleDeviceList.setVisibility(View.GONE);
        LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlLp.bottomMargin = theme.dp(8);
        llBleDeviceList.setLayoutParams(dlLp);
        card.addView(llBleDeviceList);
        coordinator.getBle().setScanDeviceListener(this::renderDiscoveredDevices);

        LinearLayout badges = new LinearLayout(context);
        badges.setOrientation(LinearLayout.HORIZONTAL);
        tvUsbBadge = theme.makeBadge("USB: --", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_SECONDARY);
        tvNumBadge = theme.makeBadge("NumLock: --", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_SECONDARY);
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nLp.leftMargin = theme.dp(8);
        tvNumBadge.setLayoutParams(nLp);
        badges.addView(tvUsbBadge);
        badges.addView(tvNumBadge);
        card.addView(badges);

        LinearLayout spdRow = new LinearLayout(context);
        spdRow.setOrientation(LinearLayout.HORIZONTAL);
        spdRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.topMargin = theme.dp(12);
        spdRow.setLayoutParams(srLp);

        tvSpeedLabel = theme.makeSecondaryLabel("打字速度");
        LinearLayout.LayoutParams slLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slLp.rightMargin = theme.dp(10);
        tvSpeedLabel.setLayoutParams(slLp);
        spdRow.addView(tvSpeedLabel);

        String[] spdNames = {"极速", "标准", "稳妥"};
        for (int i = 0; i < 3; i++) {
            final int level = i + 1;
            TextView pill = theme.makeFilterPill(spdNames[i], level == coordinator.getBle().getSpeedLevel());
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) pLp.leftMargin = theme.dp(8);
            pill.setLayoutParams(pLp);
            pill.setOnClickListener(v -> {
                coordinator.getBle().setSpeedLevel(level);
                refreshBleSnapshot(coordinator.getBleSession().getSnapshot());
                coordinator.refreshAllTabs();
            });
            speedPills[i] = pill;
            spdRow.addView(pill);
        }
        card.addView(spdRow);

        tvEncLabel = theme.makeSecondaryLabel("输入编码模式");
        tvEncLabel.setPadding(0, theme.dp(12), 0, theme.dp(6));
        card.addView(tvEncLabel);

        LinearLayout encRow = new LinearLayout(context);
        encRow.setOrientation(LinearLayout.HORIZONTAL);
        int[] encModes = {BleSessionManager.TYPING_MODE_GBK, BleSessionManager.TYPING_MODE_UNICODE};
        for (int i = 0; i < 2; i++) {
            final int mode = encModes[i];
            TextView pill = theme.makeFilterPill("", mode == coordinator.getBle().getTypingMode());
            pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            pill.setPadding(theme.dp(8), theme.dp(8), theme.dp(8), theme.dp(8));
            pill.setSingleLine(true);
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) pLp.leftMargin = theme.dp(8);
            pill.setLayoutParams(pLp);
            pill.setOnClickListener(v -> {
                coordinator.getBle().setTypingMode(mode);
                refreshBleSnapshot(coordinator.getBleSession().getSnapshot());
                coordinator.refreshAllTabs();
                coordinator.toast(UiI18n.pick(lang(), "已切换输入编码：", "Input encoding: ")
                        + (mode == BleSessionManager.TYPING_MODE_UNICODE
                        ? UiI18n.pick(lang(), "Unicode（Word / Win11）", "Unicode (Word / Win11)")
                        : UiI18n.pick(lang(), "GBK（医院 HIS / Win10）", "GBK (HIS / Win10)")));
            });
            encodingPills[i] = pill;
            encRow.addView(pill);
        }
        card.addView(encRow);

        LinearLayout lcdRow = new LinearLayout(context);
        lcdRow.setOrientation(LinearLayout.HORIZONTAL);
        lcdRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lrLp.topMargin = theme.dp(12);
        lcdRow.setLayoutParams(lrLp);

        etLcdName = theme.makeInput("", coordinator.getBle().getLcdName());
        etLcdName.setFilters(new InputFilter[]{
                new InputFilter.LengthFilter(12),
                (src, st, en, dst, ds, de) -> {
                    StringBuilder sb = new StringBuilder();
                    for (int i = st; i < en; i++) {
                        char c = Character.toUpperCase(src.charAt(i));
                        if ((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                                || c == ' ' || c == '-' || c == '_' || c == '.') {
                            sb.append(c);
                        }
                    }
                    return sb.toString();
                }
        });
        LinearLayout.LayoutParams elLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        elLp.rightMargin = theme.dp(8);
        etLcdName.setLayoutParams(elLp);
        lcdRow.addView(etLcdName);

        btnUpdateLcdName = theme.makeCompactButton("更新屏幕名", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_PRIMARY);
        btnUpdateLcdName.setOnClickListener(v -> coordinator.getBle().sendCustomName(etLcdName.getText().toString(), coordinator));
        lcdRow.addView(btnUpdateLcdName);
        card.addView(lcdRow);

        return card;
    }

    private void renderDiscoveredDevices(List<BleHidController.DiscoveredDevice> devices) {
        if (llBleDeviceList == null) return;
        String lang = lang();
        llBleDeviceList.removeAllViews();
        if (devices == null || devices.isEmpty() || coordinator.getBle().isConnected()) {
            llBleDeviceList.setVisibility(View.GONE);
            return;
        }
        llBleDeviceList.setVisibility(View.VISIBLE);
        for (int i = 0; i < devices.size(); i++) {
            final BleHidController.DiscoveredDevice dev = devices.get(i);
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(theme.subtleSurfaceDrawable(8));
            row.setPadding(theme.dp(10), theme.dp(8), theme.dp(10), theme.dp(8));
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rLp.topMargin = theme.dp(6);
            row.setLayoutParams(rLp);

            LinearLayout info = new LinearLayout(context);
            info.setOrientation(LinearLayout.VERTICAL);
            info.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView tvName = new TextView(context);
            tvName.setText(dev.displayName);
            tvName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            tvName.setTypeface(Typeface.DEFAULT_BOLD);
            tvName.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
            info.addView(tvName);

            String meta = (dev.address.isEmpty() ? "" : dev.address + " · ")
                    + (dev.matchedByUuid ? UiI18n.pick(lang, "UUID 识别", "UUID Match")
                    : UiI18n.pick(lang, "名称识别", "Name Match"))
                    + " · " + dev.rssi + " dBm";
            TextView tvMeta = theme.makeMutedLabel(meta);
            tvMeta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            theme.applyTabularNums(tvMeta);
            info.addView(tvMeta);
            row.addView(info);

            Button btnPick = theme.makeCompactButton(UiI18n.pick(lang, "连接", "Connect"),
                    theme.accentSoftBg(), theme.accentColor());
            btnPick.setOnClickListener(v -> coordinator.getBle().connectToDiscoveredDevice(dev));
            row.addView(btnPick);

            llBleDeviceList.addView(row);
        }
    }

    public void refresh() {
        String lang = lang();

        // Localized headings, labels, hints, buttons
        tvDoctorTitle.setText(UiI18n.pick(lang, "医生信息（仅本地保存）", "Clinician Profile (Local Only)"));
        etDoctorName.setHint(UiI18n.pick(lang, "姓名（选填）", "Name (Optional)"));
        etDoctorDept.setHint(UiI18n.pick(lang, "科室（选填）", "Department (Optional)"));
        btnSaveDoctor.setText(UiI18n.pick(lang, "保存医生信息", "Save Clinician Profile"));

        tvAppearTitle.setText(UiI18n.t(lang, "settings_theme"));
        tvAppearSub.setText(UiI18n.pick(lang,
                "纯中性浅色画布搭配单主色，即时生效并本地持久化",
                "Neutral clinical surface with single accent, persisted locally"));
        tvLangTitle.setText(UiI18n.t(lang, "settings_language"));
        tvLangSub.setText(UiI18n.pick(lang,
                "切换中/英文界面、20 套标准文书、时限提醒与 AI 病历输出语言",
                "Switches UI, 20 standard templates, deadlines, and AI record language"));
        tvIconTitle.setText(UiI18n.pick(lang, "应用图标", "App Launcher Icon"));
        tvIconSub.setText(UiI18n.pick(lang,
                "切换桌面启动图标，保留全部本地病历草稿",
                "Switch launcher icon style while keeping all local clinical drafts"));

        tvApiTitle.setText(UiI18n.t(lang, "settings_api"));
        tvPasteKey.setText(UiI18n.pick(lang, "粘贴 Key", "Paste Key"));
        etApiKey.setHint(UiI18n.pick(lang, "输入 API Key（仅存本机）", "Enter API Key (stored locally)"));
        btnTestConn.setText(UiI18n.pick(lang, "测试连接", "Test"));
        tvAdvLabel.setText(UiI18n.pick(lang,
                "高级设置（自定义地址与模型覆写）", "Advanced (Custom URL & Model Overrides)"));
        tvOverrideTitle.setText(UiI18n.pick(lang, "启用自定义覆写", "Enable Custom Overrides"));
        tvOverrideSub.setText(UiI18n.pick(lang,
                "关闭时 100% 走当前厂商官方统一默认路由",
                "When off, uses official unified routes for the selected provider"));
        tvCustomEndpointNote.setText(UiI18n.pick(lang,
                "自定义兼容端点需填写 API Base URL 与对应模型名",
                "Custom OpenAI-compatible endpoints require Base URL and model names"));
        btnResetAdvanced.setText(UiI18n.pick(lang, "恢复默认", "Reset Defaults"));
        btnSaveAi.setText(UiI18n.t(lang, "save_config"));

        tvPrivacyTitle.setText(UiI18n.t(lang, "settings_data"));
        tvMaskTitle.setText(UiI18n.t(lang, "mask_phone_and_id"));
        tvMaskSub.setText(UiI18n.pick(lang,
                "患者姓名、住院号、床号保留原文不脱敏；仅自动遮蔽 11 位手机号与 18 位身份证号",
                "Preserves patient name, bed, and admission ID; auto-masks phone and ID numbers"));
        tvPurgeTitle.setText(UiI18n.pick(lang, "出院 14 天自动清理", "14-Day Discharged Auto-Purge"));
        tvPurgeSub.setText(UiI18n.pick(lang,
                "已出院患者满 14 天将自动清除全部文书与草稿，召回住院后恢复保留",
                "Discharged records auto-purge after 14 days; recalling cancels deletion"));
        btnScanPurge.setText(UiI18n.pick(lang, "立即扫描清理", "Scan Now"));
        tvBackupTitle.setText(UiI18n.pick(lang,
                "本地 JSON 备份（不含 API Key）", "Local JSON Backup (Excludes API Keys)"));
        btnExportBackup.setText(UiI18n.t(lang, "export_backup"));
        btnImportBackup.setText(UiI18n.t(lang, "import_backup"));

        tvBleTitle.setText(UiI18n.pick(lang, "medpulse～HID 硬件打字机", "medpulse～HID Hardware Typer"));
        tvBleCompat.setText(UiI18n.pick(lang,
                "兼容 ESP32-S3 彩屏 / 无屏迷你版 / XIAO ESP32S3 / OLED 等 medpulse～HID 硬件打字机",
                "Compatible with ESP32-S3 LCD / Headless Mini / XIAO ESP32S3 / OLED medpulse～HID boards"));
        tvSpeedLabel.setText(UiI18n.pick(lang, "打字速度", "Speed"));
        speedPills[0].setText(UiI18n.pick(lang, "极速", "Fast"));
        speedPills[1].setText(UiI18n.pick(lang, "标准", "Normal"));
        speedPills[2].setText(UiI18n.pick(lang, "稳妥", "Safe"));
        tvEncLabel.setText(UiI18n.pick(lang, "输入编码模式", "Input Encoding Mode"));
        encodingPills[0].setText(UiI18n.pick(lang, "GBK（医院 HIS / Win10）", "GBK (HIS / Win10)"));
        encodingPills[1].setText(UiI18n.pick(lang, "Unicode（Word / Win11）", "Unicode (Word / Win11)"));
        etLcdName.setHint(UiI18n.pick(lang,
                "屏幕名称（大写英文/数字，最多 12 位）", "LCD Name (A-Z / 0-9, max 12 chars)"));
        btnUpdateLcdName.setText(UiI18n.pick(lang, "更新屏幕名", "Update LCD"));
        tvVersionFooter.setText(UiI18n.pick(lang,
                "medpulse～HID v0.7（v0.7.0） · 纯本地离线病历与蓝牙打字助手",
                "medpulse～HID v0.7 (v0.7.0) · Local Clinical Documentation & BLE Typer"));

        renderAccentSwatches();
        renderLanguageSegmented();
        renderAppIconPicker();

        AppCoordinator.ApiConfig cfg = coordinator.getApiConfig();
        List<ApiProviderPreset> presets = ApiProviderPreset.presets();
        int idx = 0;
        for (int i = 0; i < presets.size(); i++) {
            if (presets.get(i).id.equals(cfg.preset.id)) {
                idx = i;
                break;
            }
        }
        syncingApiFields = true;
        boolean presetChanged = (activePresetId == null || !activePresetId.equals(cfg.preset.id));
        activePresetId = cfg.preset.id;
        lastBoundPresetIndex = idx;
        if (spPresets.getSelectedItemPosition() != idx) {
            spPresets.setSelection(idx, false);
        }
        if (presetChanged) {
            advancedExpanded = cfg.preset.doesRequireCustomEndpoint() || cfg.customOverrideEnabled;
        }
        swCustomOverride.setChecked(cfg.customOverrideEnabled);
        if (presetChanged || !etBaseUrl.hasFocus()) etBaseUrl.setText(cfg.overrideBaseUrl);
        if (presetChanged || !etChatModel.hasFocus()) etChatModel.setText(cfg.overrideChatModel);
        if (presetChanged || !etAsrModel.hasFocus()) etAsrModel.setText(cfg.overrideAsrModel);
        if (presetChanged || !etOcrModel.hasFocus()) etOcrModel.setText(cfg.overrideOcrModel);
        if (presetChanged || !etApiKey.hasFocus()) etApiKey.setText(cfg.apiKey);
        syncingApiFields = false;

        updateCapabilityBadgeUi(cfg.preset);
        updateAdvancedSectionUi(cfg.preset);
        updateEndpointSummary(cfg);
        applyApiKeyMaskStyle();
        if (tvPasteKey != null) tvPasteKey.setTextColor(theme.accentColor());
        btnTestConn.setBackground(theme.rounded(theme.accentColor(), 8));
        btnSaveAi.setBackground(theme.rounded(theme.accentColor(), UiTheme.RADIUS_BUTTON));

        swMaskPrivacy.setChecked(coordinator.getStore().getMaskPhoneAndId());
        refreshBleSnapshot(coordinator.getBleSession().getSnapshot());
    }

    public void refreshBleSnapshot(BleSessionManager.SessionSnapshot snapshot) {
        if (btnBleConnect == null) return;
        String lang = lang();
        boolean connected = snapshot.isConnected();
        boolean connecting = snapshot.state == BleSessionManager.ConnectionState.CONNECTING;
        btnBleConnect.setText(connected
                ? UiI18n.pick(lang, "断开连接", "Disconnect")
                : (connecting ? UiI18n.pick(lang, "搜索中...", "Scanning...") : UiI18n.pick(lang, "连接设备", "Connect")));
        btnBleConnect.setBackground(theme.rounded(
                connected ? UiTheme.COLOR_SURFACE : theme.accentColor(), 8));
        btnBleConnect.setTextColor(connected ? UiTheme.COLOR_TEXT_PRIMARY : Color.WHITE);

        if (connected) {
            String connectedLabel = BleDeviceMatcher.formatDisplayName(snapshot.deviceName, snapshot.deviceAddress);
            tvBleStatus.setText(UiI18n.pick(lang, "已连接 ", "Connected: ") + connectedLabel
                    + " · " + UiI18n.pick(lang, "单包 ", "MTU ") + coordinator.getBle().getChunkPayloadSize() + " B");
        } else if (connecting) {
            tvBleStatus.setText(UiI18n.pick(lang,
                    "正在扫描附近 medpulse～HID 硬件打字机...",
                    "Scanning for nearby medpulse～HID devices..."));
        } else {
            tvBleStatus.setText(UiI18n.pick(lang,
                    "未连接 · 点击右上角扫描兼容开发板",
                    "Disconnected · Tap Connect to scan compatible boards"));
        }
        renderDiscoveredDevices(coordinator.getBle().getDiscoveredDevices());

        int usb = coordinator.getBle().getUsbStatus();
        int num = coordinator.getBle().getNumLockStatus();
        if (usb >= 0) {
            tvUsbBadge.setText(UiI18n.pick(lang, "USB 键盘: ", "USB HID: ")
                    + (usb == 1 ? UiI18n.pick(lang, "就绪", "Ready") : UiI18n.pick(lang, "未就绪", "Not Ready")));
            tvUsbBadge.setBackground(theme.rounded(usb == 1 ? UiTheme.COLOR_GREEN_BG : UiTheme.COLOR_RED_BG, UiTheme.RADIUS_BADGE));
            tvUsbBadge.setTextColor(usb == 1 ? UiTheme.COLOR_GREEN_TEXT : UiTheme.COLOR_RED_TEXT);
        } else {
            tvUsbBadge.setText(UiI18n.pick(lang, "USB 键盘: 待检测", "USB HID: Pending"));
        }
        if (num >= 0) {
            tvNumBadge.setText("NumLock: "
                    + (num == 1 ? UiI18n.pick(lang, "开启", "ON") : UiI18n.pick(lang, "未开启", "OFF")));
            tvNumBadge.setBackground(theme.rounded(num == 1 ? UiTheme.COLOR_GREEN_BG : UiTheme.COLOR_RED_BG, UiTheme.RADIUS_BADGE));
            tvNumBadge.setTextColor(num == 1 ? UiTheme.COLOR_GREEN_TEXT : UiTheme.COLOR_RED_TEXT);
        } else {
            tvNumBadge.setText(UiI18n.pick(lang, "NumLock: 待检测", "NumLock: Pending"));
        }

        int speed = coordinator.getBle().getSpeedLevel();
        for (int i = 0; i < 3; i++) {
            theme.styleFilterPill(speedPills[i], (i + 1) == speed);
        }

        int mode = coordinator.getBle().getTypingMode();
        if (encodingPills[0] != null) {
            theme.styleFilterPill(encodingPills[0], mode == BleSessionManager.TYPING_MODE_GBK);
        }
        if (encodingPills[1] != null) {
            theme.styleFilterPill(encodingPills[1], mode == BleSessionManager.TYPING_MODE_UNICODE);
        }

        btnUpdateLcdName.setEnabled(connected && !coordinator.getBle().isBusyTyping());
        if (!etLcdName.hasFocus() && !coordinator.getBle().getLcdName().isEmpty()) {
            etLcdName.setText(coordinator.getBle().getLcdName());
        }
    }
}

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
 * Tab 4: Settings & Profile.
 * Covers doctor profile, 5 LLM presets (DeepSeek Official default #0) + one-click testConnection,
 * 4 switchable single accents, privacy redaction toggle, 14-day retention scan, JSON backup export/import,
 * and ESP32 BLE management.
 */
public final class SettingsTabView {

    private final Context context;
    private final AppCoordinator coordinator;
    private final UiTheme theme;

    private final ScrollView rootView;

    // Doctor info
    private EditText etDoctorName;
    private EditText etDoctorDept;

    // Theme accents & App Icon
    private LinearLayout accentRow;
    private LinearLayout iconPickerRow;

    // API config (Minimal Single-Key + Collapsible Advanced)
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
    private TextView tvAdvancedTag;
    private ImageView ivAdvancedChevron;
    private LinearLayout llAdvancedBody;
    private LinearLayout llOverrideSwitchRow;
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
    private Switch swMaskPrivacy;
    private TextView tvPurgeResult;

    // Multi-board BLE
    private Button btnBleConnect;
    private TextView tvBleStatus;
    private LinearLayout llBleDeviceList;
    private TextView tvUsbBadge;
    private TextView tvNumBadge;
    private final TextView[] speedPills = new TextView[3];
    private final TextView[] encodingPills = new TextView[2];
    private EditText etLcdName;
    private Button btnUpdateLcdName;

    public SettingsTabView(Context context, AppCoordinator coordinator) {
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
        col.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(24));
        sv.addView(col);

        col.addView(buildDoctorProfileCard());
        col.addView(buildThemeAccentCard());
        col.addView(buildApiConfigCard());
        col.addView(buildPrivacyAndBackupCard());
        col.addView(buildBleCard());

        TextView tvVersion = theme.makeMutedLabel("medpulse～HID v0.6（v0.6.0） · 纯本地离线病历与蓝牙打字助手");
        tvVersion.setGravity(Gravity.CENTER);
        tvVersion.setPadding(0, theme.dp(8), 0, theme.dp(8));
        theme.applyTabularNums(tvVersion);
        col.addView(tvVersion);
        return sv;
    }

    private LinearLayout buildDoctorProfileCard() {
        LinearLayout card = theme.makeCard();
        card.addView(theme.makeSectionTitle("医生信息（仅本地保存）"));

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

        Button btnSaveDoc = theme.makeSecondaryButton("保存医生信息");
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = theme.dp(10);
        btnSaveDoc.setLayoutParams(bLp);
        btnSaveDoc.setOnClickListener(v -> {
            coordinator.getPrefs().edit()
                    .putString("doctor_name", etDoctorName.getText().toString().trim())
                    .putString("doctor_dept", etDoctorDept.getText().toString().trim())
                    .apply();
            coordinator.refreshAllTabs();
            coordinator.toast("医生信息已保存在本机");
        });
        card.addView(btnSaveDoc);
        return card;
    }

    private LinearLayout buildThemeAccentCard() {
        LinearLayout card = theme.makeCard();
        card.addView(theme.makeSectionTitle("外观"));
        TextView sub = theme.makeMutedLabel("纯中性浅色画布搭配单主色，即时生效并本地持久化");
        sub.setPadding(0, theme.dp(4), 0, theme.dp(10));
        card.addView(sub);

        accentRow = new LinearLayout(context);
        accentRow.setOrientation(LinearLayout.HORIZONTAL);
        card.addView(accentRow);

        View div = theme.makeDivider();
        ((LinearLayout.LayoutParams) div.getLayoutParams()).topMargin = theme.dp(14);
        ((LinearLayout.LayoutParams) div.getLayoutParams()).bottomMargin = theme.dp(12);
        card.addView(div);

        TextView iconTitle = new TextView(context);
        iconTitle.setText("应用图标");
        iconTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        iconTitle.setTypeface(Typeface.DEFAULT_BOLD);
        iconTitle.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        card.addView(iconTitle);

        TextView iconSub = theme.makeMutedLabel("切换桌面启动图标，保留全部本地病历草稿");
        iconSub.setPadding(0, theme.dp(2), 0, theme.dp(10));
        card.addView(iconSub);

        iconPickerRow = new LinearLayout(context);
        iconPickerRow.setOrientation(LinearLayout.HORIZONTAL);
        card.addView(iconPickerRow);
        return card;
    }

    private void renderAppIconPicker() {
        if (iconPickerRow == null) return;
        iconPickerRow.removeAllViews();
        String activeStyle = coordinator.getAppIconStyle();
        String[][] options = {
                {MainActivity.ICON_STYLE_FORMAL, "正式临床版", "默认桌面图标"},
                {MainActivity.ICON_STYLE_MAID, "累趴下的女仆", "硬件同款趣味图标"}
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
                TextView badge = theme.makeBadge("当前使用", theme.accentSoftBg(), theme.accentColor());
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
            lbl.setText(UiTheme.accentDisplayName(a));
            lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            lbl.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            lbl.setTextColor(selected ? a.argb() : UiTheme.COLOR_TEXT_SECONDARY);
            tile.addView(lbl);

            tile.setOnClickListener(v -> coordinator.applyThemeAccent(a));
            accentRow.addView(tile);
        }
    }

    private LinearLayout buildApiConfigCard() {
        LinearLayout card = theme.makeCard();

        // Card header: Title + subtle Paste Key action
        LinearLayout head = new LinearLayout(context);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = theme.makeSectionTitle("大模型 API 配置");
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(title);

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
                    coordinator.toast("已粘贴 API Key");
                    return;
                }
            }
            coordinator.toast("剪贴板为空");
        });
        head.addView(tvPasteKey);
        card.addView(head);

        // 1. Provider Preset Spinner (DeepSeek Official default #0)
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

        // 2. Single-line Capability Badge (from ApiProviderPreset.getCapabilityBadge())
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

        // 3. Single-row API Key Input Group (masked input + linear eye toggle + inline Test Connection)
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
        etApiKey.setHint("输入 API Key（仅存本机）");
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
        ivKeyVisibility.setContentDescription("切换 API Key 显隐");
        LinearLayout.LayoutParams eyeLp = new LinearLayout.LayoutParams(theme.dp(34), theme.dp(34));
        ivKeyVisibility.setLayoutParams(eyeLp);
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

        // Instant connection status line
        tvTestResult = theme.makeMutedLabel("");
        tvTestResult.setVisibility(View.GONE);
        tvTestResult.setPadding(theme.dp(10), theme.dp(7), theme.dp(10), theme.dp(7));
        theme.applyTabularNums(tvTestResult);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trLp.topMargin = theme.dp(8);
        tvTestResult.setLayoutParams(trLp);
        card.addView(tvTestResult);

        // 4. Collapsible Advanced Accordion (default collapsed for unified single-key providers)
        View advDiv = theme.makeDivider();
        ((LinearLayout.LayoutParams) advDiv.getLayoutParams()).topMargin = theme.dp(12);
        card.addView(advDiv);

        llAdvancedHeader = new LinearLayout(context);
        llAdvancedHeader.setOrientation(LinearLayout.HORIZONTAL);
        llAdvancedHeader.setGravity(Gravity.CENTER_VERTICAL);
        llAdvancedHeader.setPadding(theme.dp(2), theme.dp(10), theme.dp(2), theme.dp(2));
        llAdvancedHeader.setOnClickListener(v -> {
            ApiProviderPreset cur = getSelectedPreset();
            if (cur.doesRequireCustomEndpoint()) {
                advancedExpanded = true;
            } else {
                advancedExpanded = !advancedExpanded;
            }
            updateAdvancedSectionUi(cur);
        });

        TextView tvAdvLabel = new TextView(context);
        tvAdvLabel.setText("高级设置（自定义地址与模型覆写）");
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

        // Collapsible Advanced Body
        llAdvancedBody = new LinearLayout(context);
        llAdvancedBody.setOrientation(LinearLayout.VERTICAL);
        llAdvancedBody.setVisibility(View.GONE);
        LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        abLp.topMargin = theme.dp(8);
        llAdvancedBody.setLayoutParams(abLp);

        // Override toggle switch (for non-custom presets)
        llOverrideSwitchRow = new LinearLayout(context);
        llOverrideSwitchRow.setOrientation(LinearLayout.HORIZONTAL);
        llOverrideSwitchRow.setGravity(Gravity.CENTER_VERTICAL);
        llOverrideSwitchRow.setBackground(theme.subtleSurfaceDrawable(8));
        llOverrideSwitchRow.setPadding(theme.dp(10), theme.dp(8), theme.dp(10), theme.dp(8));

        LinearLayout swTextCol = new LinearLayout(context);
        swTextCol.setOrientation(LinearLayout.VERTICAL);
        swTextCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView swTitle = new TextView(context);
        swTitle.setText("启用自定义覆写");
        swTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        swTitle.setTypeface(Typeface.DEFAULT_BOLD);
        swTitle.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        swTextCol.addView(swTitle);
        TextView swSub = theme.makeMutedLabel("关闭时 100% 走当前厂商官方统一默认路由");
        swSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        swTextCol.addView(swSub);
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

        tvCustomEndpointNote = theme.makeMutedLabel("自定义兼容端点需填写 API Base URL 与对应模型名");
        tvCustomEndpointNote.setBackground(theme.rounded(UiTheme.COLOR_AMBER_BG, 8));
        tvCustomEndpointNote.setTextColor(UiTheme.COLOR_AMBER_TEXT);
        tvCustomEndpointNote.setPadding(theme.dp(10), theme.dp(8), theme.dp(10), theme.dp(8));
        tvCustomEndpointNote.setVisibility(View.GONE);
        llAdvancedBody.addView(tvCustomEndpointNote);

        etBaseUrl = theme.makeInput("API Base URL（留空使用厂商默认）", "");
        etChatModel = theme.makeInput("文书生成模型 (Chat)", "");
        etAsrModel = theme.makeInput("语音转写模型 (ASR)", "");
        etOcrModel = theme.makeInput("报告识别模型 (OCR)", "");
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

        // Auto-persist edits silently and keep resolved route summary live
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
                    // Persist previous vendor's own API Key and overrides before switching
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
            public void onNothingSelected(AdapterView<?> parent) {
            }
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
        tvCapabilityBadge.setText(preset.getCapabilityBadge());
        boolean isCustom = preset.doesRequireCustomEndpoint();
        int bg = isCustom ? UiTheme.COLOR_AMBER_BG : theme.accentSoftBg();
        int fg = isCustom ? UiTheme.COLOR_AMBER_TEXT : theme.accentColor();
        llCapabilityRow.setBackground(theme.rounded(bg, 8));
        tvCapabilityBadge.setTextColor(fg);
        ivCapabilityIcon.setImageDrawable(UiIcons.create(
                context, isCustom ? UiIcons.Icon.ALERT : UiIcons.Icon.SHIELD, 14, fg));
    }

    private void updateAdvancedSectionUi(ApiProviderPreset preset) {
        if (llAdvancedBody == null || preset == null) return;
        boolean isCustom = preset.doesRequireCustomEndpoint();
        if (isCustom) {
            advancedExpanded = true;
        }
        boolean effectiveOverride = isCustom || (swCustomOverride != null && swCustomOverride.isChecked());

        llAdvancedBody.setVisibility(advancedExpanded ? View.VISIBLE : View.GONE);
        ivAdvancedChevron.setImageDrawable(UiIcons.create(
                context,
                advancedExpanded ? UiIcons.Icon.CHEVRON_DOWN : UiIcons.Icon.CHEVRON_RIGHT,
                16,
                UiTheme.COLOR_TEXT_MUTED));

        if (isCustom) {
            tvAdvancedTag.setText("需配置");
            tvAdvancedTag.setBackground(theme.rounded(UiTheme.COLOR_AMBER_BG, UiTheme.RADIUS_BADGE));
            tvAdvancedTag.setTextColor(UiTheme.COLOR_AMBER_TEXT);
        } else if (effectiveOverride) {
            tvAdvancedTag.setText("已覆写");
            tvAdvancedTag.setBackground(theme.rounded(theme.accentSoftBg(), UiTheme.RADIUS_BADGE));
            tvAdvancedTag.setTextColor(theme.accentColor());
        } else {
            tvAdvancedTag.setText("默认路由");
            tvAdvancedTag.setBackground(theme.rounded(UiTheme.COLOR_SURFACE, UiTheme.RADIUS_BADGE));
            tvAdvancedTag.setTextColor(UiTheme.COLOR_TEXT_MUTED);
        }

        llOverrideSwitchRow.setVisibility(isCustom ? View.GONE : View.VISIBLE);
        tvCustomEndpointNote.setVisibility(isCustom ? View.VISIBLE : View.GONE);
        updateAdvancedInputsEnabled(preset, effectiveOverride);
    }

    private void updateAdvancedInputsEnabled(ApiProviderPreset preset, boolean overrideEnabled) {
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

        etBaseUrl.setHint(preset.baseUrl.isEmpty() ? "API Base URL（例如 https://api.example.com）" : ("默认：" + preset.baseUrl));
        etChatModel.setHint("Chat 默认：" + preset.chatModel);
        etAsrModel.setHint("ASR 默认：" + preset.asrModel);
        etOcrModel.setHint("OCR 默认：" + preset.ocrModel);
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
        // Auto-expand for custom endpoint; auto-collapse for standard vendor unless user explicitly enabled override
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
        coordinator.toast("已恢复 " + preset.displayName + " 官方默认路由");
    }

    private void updateEndpointSummary(AppCoordinator.ApiConfig cfg) {
        if (tvEndpointSummary == null || cfg == null) return;
        String chatUrl = AiProtocol.resolveChatUrl(cfg.preset, cfg.baseUrl);
        String asrUrl = AiProtocol.resolveAsrUrl(cfg.preset, cfg.baseUrl);
        String ocrUrl = AiProtocol.resolveOcrUrl(cfg.preset, cfg.baseUrl);
        String summary = "Chat: " + cfg.chatModel + "  (" + (chatUrl.isEmpty() ? "未填写地址" : chatUrl) + ")\n"
                + "ASR: " + cfg.asrModel + "  (" + (asrUrl.isEmpty() ? "未填写地址" : asrUrl) + ")\n"
                + "OCR: " + cfg.ocrModel + "  (" + (ocrUrl.isEmpty() ? "未填写地址" : ocrUrl) + ")";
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
        coordinator.toast("接口配置已保存：" + cfg.preset.displayName);
    }

    private void runConnectionTest() {
        AppCoordinator.ApiConfig cfg = readConfigFromFields();
        coordinator.saveApiConfig(cfg);
        btnTestConn.setEnabled(false);
        btnTestConn.setText("检测中...");
        tvTestResult.setVisibility(View.VISIBLE);
        tvTestResult.setBackground(theme.subtleSurfaceDrawable(8));
        tvTestResult.setTextColor(UiTheme.COLOR_TEXT_SECONDARY);
        tvTestResult.setText("正在探测 " + cfg.preset.displayName + " 连通性...");

        AiMedicalClient.testConnection(cfg.preset, cfg.baseUrl, cfg.chatModel, cfg.apiKey, result ->
                coordinator.runOnUi(() -> {
                    btnTestConn.setEnabled(true);
                    btnTestConn.setText("测试连接");
                    tvTestResult.setVisibility(View.VISIBLE);
                    if (result.success) {
                        tvTestResult.setBackground(theme.rounded(UiTheme.COLOR_GREEN_BG, 8));
                        tvTestResult.setTextColor(UiTheme.COLOR_GREEN_TEXT);
                        tvTestResult.setText("已连接 · " + result.latencyMs + "ms · " + cfg.preset.displayName);
                    } else {
                        tvTestResult.setBackground(theme.rounded(UiTheme.COLOR_RED_BG, 8));
                        tvTestResult.setTextColor(UiTheme.COLOR_RED_TEXT);
                        tvTestResult.setText(result.message);
                    }
                }));
    }

    private LinearLayout buildPrivacyAndBackupCard() {
        LinearLayout card = theme.makeCard();
        card.addView(theme.makeSectionTitle("隐私与本地数据"));

        // Privacy redaction switch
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

        TextView mt1 = new TextView(context);
        mt1.setText("自动遮蔽手机号与身份证号");
        mt1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        mt1.setTypeface(Typeface.DEFAULT_BOLD);
        mt1.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        maskText.addView(mt1);

        TextView mt2 = theme.makeMutedLabel("患者姓名、住院号、床号保留原文不脱敏；仅自动遮蔽 11 位手机号与 18 位身份证号");
        mt2.setPadding(0, theme.dp(2), theme.dp(8), 0);
        maskText.addView(mt2);
        maskRow.addView(maskText);

        swMaskPrivacy = new Switch(context);
        swMaskPrivacy.setChecked(coordinator.getStore().getMaskPhoneAndId());
        swMaskPrivacy.setOnCheckedChangeListener((buttonView, isChecked) -> coordinator.setMaskPhoneAndId(isChecked));
        maskRow.addView(swMaskPrivacy);
        card.addView(maskRow);

        // Divider
        View div1 = theme.makeDivider();
        ((LinearLayout.LayoutParams) div1.getLayoutParams()).topMargin = theme.dp(12);
        ((LinearLayout.LayoutParams) div1.getLayoutParams()).bottomMargin = theme.dp(12);
        card.addView(div1);

        // 14-day retention rule + Scan Now
        LinearLayout purgeRow = new LinearLayout(context);
        purgeRow.setOrientation(LinearLayout.HORIZONTAL);
        purgeRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout purgeText = new LinearLayout(context);
        purgeText.setOrientation(LinearLayout.VERTICAL);
        purgeText.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView pt1 = new TextView(context);
        pt1.setText("出院 14 天自动清理");
        pt1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        pt1.setTypeface(Typeface.DEFAULT_BOLD);
        pt1.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        theme.applyTabularNums(pt1);
        purgeText.addView(pt1);

        TextView pt2 = theme.makeMutedLabel("已出院患者满 14 天将自动清除全部文书与草稿，召回住院后恢复保留");
        pt2.setPadding(0, theme.dp(2), theme.dp(8), 0);
        purgeText.addView(pt2);
        purgeRow.addView(purgeText);

        Button btnScan = theme.makeCompactButton("立即扫描清理", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_PRIMARY);
        btnScan.setOnClickListener(v -> {
            DischargePurgePolicy.PurgeResult res = coordinator.getStore()
                    .refreshDischargeRetention(System.currentTimeMillis());
            coordinator.refreshAllTabs();
            tvPurgeResult.setVisibility(View.VISIBLE);
            tvPurgeResult.setText("扫描完成：已清理到期出院记录 " + res.deletedCount + " 条");
            coordinator.toast("扫描完成，清理 " + res.deletedCount + " 条到期出院记录");
        });
        purgeRow.addView(btnScan);
        card.addView(purgeRow);

        tvPurgeResult = theme.makeMutedLabel("");
        tvPurgeResult.setVisibility(View.GONE);
        tvPurgeResult.setPadding(0, theme.dp(6), 0, 0);
        theme.applyTabularNums(tvPurgeResult);
        card.addView(tvPurgeResult);

        // Divider
        View div2 = theme.makeDivider();
        ((LinearLayout.LayoutParams) div2.getLayoutParams()).topMargin = theme.dp(12);
        ((LinearLayout.LayoutParams) div2.getLayoutParams()).bottomMargin = theme.dp(12);
        card.addView(div2);

        // Local JSON Backup Export / Import
        TextView bkTitle = new TextView(context);
        bkTitle.setText("本地 JSON 备份（不含 API Key）");
        bkTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        bkTitle.setTypeface(Typeface.DEFAULT_BOLD);
        bkTitle.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        card.addView(bkTitle);

        LinearLayout bkBtns = new LinearLayout(context);
        bkBtns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = theme.dp(10);
        bkBtns.setLayoutParams(bLp);

        Button btnExport = theme.makeSecondaryButton("导出 JSON 备份");
        LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        eLp.rightMargin = theme.dp(8);
        btnExport.setLayoutParams(eLp);
        btnExport.setOnClickListener(v -> coordinator.launchBackupExport());

        Button btnImport = theme.makeSecondaryButton("从 JSON 导入");
        btnImport.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnImport.setOnClickListener(v -> coordinator.launchBackupImport());

        bkBtns.addView(btnExport);
        bkBtns.addView(btnImport);
        card.addView(bkBtns);
        return card;
    }

    private LinearLayout buildBleCard() {
        LinearLayout card = theme.makeCard();

        LinearLayout head = new LinearLayout(context);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = theme.makeSectionTitle("medpulse～HID 硬件打字机");
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(title);

        btnBleConnect = theme.makeCompactButton("连接设备", theme.accentColor(), Color.WHITE);
        btnBleConnect.setOnClickListener(v -> {
            if (coordinator.getBle().isConnected()) {
                coordinator.getBle().disconnect();
                coordinator.toast("已断开蓝牙打字机");
            } else {
                coordinator.getBle().startScanAndConnect(coordinator);
            }
        });
        head.addView(btnBleConnect);
        card.addView(head);

        TextView tvCompat = theme.makeMutedLabel("兼容 ESP32-S3 彩屏 / 无屏迷你版 / XIAO ESP32S3 / OLED 等 medpulse～HID 硬件打字机");
        tvCompat.setPadding(0, theme.dp(4), 0, theme.dp(2));
        card.addView(tvCompat);

        tvBleStatus = theme.makeMutedLabel("未连接 · 点击右上角扫描兼容开发板");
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
        tvUsbBadge = theme.makeBadge("USB 键盘: 待检测", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_SECONDARY);
        tvNumBadge = theme.makeBadge("NumLock: 待检测", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_SECONDARY);
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nLp.leftMargin = theme.dp(8);
        tvNumBadge.setLayoutParams(nLp);
        badges.addView(tvUsbBadge);
        badges.addView(tvNumBadge);
        card.addView(badges);

        // Speed selector
        LinearLayout spdRow = new LinearLayout(context);
        spdRow.setOrientation(LinearLayout.HORIZONTAL);
        spdRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.topMargin = theme.dp(12);
        spdRow.setLayoutParams(srLp);

        TextView sl = theme.makeSecondaryLabel("打字速度");
        LinearLayout.LayoutParams slLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slLp.rightMargin = theme.dp(10);
        sl.setLayoutParams(slLp);
        spdRow.addView(sl);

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

        // Dual encoding mode selector (GBK for HIS/Win10 vs Unicode for Word/Win11)
        TextView encLbl = theme.makeSecondaryLabel("输入编码模式");
        encLbl.setPadding(0, theme.dp(12), 0, theme.dp(6));
        card.addView(encLbl);

        LinearLayout encRow = new LinearLayout(context);
        encRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] encNames = {"GBK（医院 HIS / Win10）", "Unicode（Word / Win11）"};
        int[] encModes = {BleSessionManager.TYPING_MODE_GBK, BleSessionManager.TYPING_MODE_UNICODE};
        for (int i = 0; i < 2; i++) {
            final int mode = encModes[i];
            TextView pill = theme.makeFilterPill(encNames[i], mode == coordinator.getBle().getTypingMode());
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
                coordinator.toast("已切换输入编码：" + (mode == BleSessionManager.TYPING_MODE_UNICODE
                        ? "Unicode（Word / Win11）" : "GBK（医院 HIS / Win10）"));
            });
            encodingPills[i] = pill;
            encRow.addView(pill);
        }
        card.addView(encRow);

        // Custom LCD Name
        LinearLayout lcdRow = new LinearLayout(context);
        lcdRow.setOrientation(LinearLayout.HORIZONTAL);
        lcdRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lrLp.topMargin = theme.dp(12);
        lcdRow.setLayoutParams(lrLp);

        etLcdName = theme.makeInput("屏幕名称（大写英文/数字，最多 12 位）", coordinator.getBle().getLcdName());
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
                    + (dev.matchedByUuid ? "UUID 识别" : "名称识别")
                    + " · " + dev.rssi + " dBm";
            TextView tvMeta = theme.makeMutedLabel(meta);
            tvMeta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            theme.applyTabularNums(tvMeta);
            info.addView(tvMeta);
            row.addView(info);

            Button btnPick = theme.makeCompactButton("连接", theme.accentSoftBg(), theme.accentColor());
            btnPick.setOnClickListener(v -> coordinator.getBle().connectToDiscoveredDevice(dev));
            row.addView(btnPick);

            llBleDeviceList.addView(row);
        }
    }

    public void refresh() {
        renderAccentSwatches();
        renderAppIconPicker();

        // Sync API config fields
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
        boolean connected = snapshot.isConnected();
        boolean connecting = snapshot.state == BleSessionManager.ConnectionState.CONNECTING;
        btnBleConnect.setText(connected ? "断开连接" : (connecting ? "搜索中..." : "连接设备"));
        btnBleConnect.setBackground(theme.rounded(
                connected ? UiTheme.COLOR_SURFACE : theme.accentColor(), 8));
        btnBleConnect.setTextColor(connected ? UiTheme.COLOR_TEXT_PRIMARY : Color.WHITE);

        if (connected) {
            String connectedLabel = BleDeviceMatcher.formatDisplayName(snapshot.deviceName, snapshot.deviceAddress);
            tvBleStatus.setText("已连接 " + connectedLabel
                    + " · 单包 " + coordinator.getBle().getChunkPayloadSize() + " B");
        } else if (connecting) {
            tvBleStatus.setText("正在扫描附近 medpulse～HID 硬件打字机...");
        } else {
            tvBleStatus.setText("未连接 · 点击右上角扫描兼容开发板");
        }
        renderDiscoveredDevices(coordinator.getBle().getDiscoveredDevices());

        int usb = coordinator.getBle().getUsbStatus();
        int num = coordinator.getBle().getNumLockStatus();
        if (usb >= 0) {
            tvUsbBadge.setText("USB 键盘: " + (usb == 1 ? "就绪" : "未就绪"));
            tvUsbBadge.setBackground(theme.rounded(usb == 1 ? UiTheme.COLOR_GREEN_BG : UiTheme.COLOR_RED_BG, UiTheme.RADIUS_BADGE));
            tvUsbBadge.setTextColor(usb == 1 ? UiTheme.COLOR_GREEN_TEXT : UiTheme.COLOR_RED_TEXT);
        }
        if (num >= 0) {
            tvNumBadge.setText("NumLock: " + (num == 1 ? "开启" : "未开启"));
            tvNumBadge.setBackground(theme.rounded(num == 1 ? UiTheme.COLOR_GREEN_BG : UiTheme.COLOR_RED_BG, UiTheme.RADIUS_BADGE));
            tvNumBadge.setTextColor(num == 1 ? UiTheme.COLOR_GREEN_TEXT : UiTheme.COLOR_RED_TEXT);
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

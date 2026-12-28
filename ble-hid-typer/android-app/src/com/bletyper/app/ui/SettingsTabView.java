package com.bletyper.app.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import com.bletyper.app.AiMedicalClient;
import com.bletyper.app.ai.AiProtocol;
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

    // Theme accents
    private LinearLayout accentRow;

    // API config
    private Spinner spPresets;
    private TextView tvEndpointSummary;
    private EditText etBaseUrl;
    private EditText etChatModel;
    private EditText etAsrModel;
    private EditText etOcrModel;
    private EditText etApiKey;
    private Button btnTestConn;
    private Button btnSaveAi;
    private TextView tvTestResult;
    private int lastBoundPresetIndex = -1;

    // Privacy & Backup
    private Switch swMaskPrivacy;
    private TextView tvPurgeResult;

    // ESP32 BLE
    private Button btnBleConnect;
    private TextView tvBleStatus;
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

        TextView tvVersion = theme.makeMutedLabel("病历打字通 v0.4（v0.4.0） · 纯本地离线病历与蓝牙打字助手");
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
        card.addView(theme.makeSectionTitle("主题主色"));
        TextView sub = theme.makeMutedLabel("纯中性浅色画布搭配单主色，即时生效并本地持久化");
        sub.setPadding(0, theme.dp(4), 0, theme.dp(10));
        card.addView(sub);

        accentRow = new LinearLayout(context);
        accentRow.setOrientation(LinearLayout.HORIZONTAL);
        card.addView(accentRow);
        return card;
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
        card.addView(theme.makeSectionTitle("大模型 API 配置"));

        List<ApiProviderPreset> presets = ApiProviderPreset.presets();
        String[] presetLabels = new String[presets.size()];
        for (int i = 0; i < presets.size(); i++) {
            presetLabels[i] = presets.get(i).displayName;
        }

        spPresets = new Spinner(context);
        spPresets.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, presetLabels));
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        spLp.topMargin = theme.dp(8);
        spPresets.setLayoutParams(spLp);
        card.addView(spPresets);

        tvEndpointSummary = theme.makeMutedLabel("");
        tvEndpointSummary.setBackground(theme.subtleSurfaceDrawable(8));
        tvEndpointSummary.setPadding(theme.dp(10), theme.dp(8), theme.dp(10), theme.dp(8));
        tvEndpointSummary.setLineSpacing(theme.dp(3), 1.0f);
        LinearLayout.LayoutParams esLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        esLp.topMargin = theme.dp(8);
        tvEndpointSummary.setLayoutParams(esLp);
        card.addView(tvEndpointSummary);

        etBaseUrl = theme.makeInput("API Base URL", "");
        etChatModel = theme.makeInput("文书生成模型 (Chat)", "");
        etAsrModel = theme.makeInput("语音转写模型 (ASR)", "");
        etOcrModel = theme.makeInput("报告识别模型 (OCR)", "");
        card.addView(etBaseUrl);
        card.addView(etChatModel);
        card.addView(etAsrModel);
        card.addView(etOcrModel);

        LinearLayout keyRow = new LinearLayout(context);
        keyRow.setOrientation(LinearLayout.HORIZONTAL);
        keyRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams krLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        krLp.topMargin = theme.dp(8);
        keyRow.setLayoutParams(krLp);

        etApiKey = theme.makeInput("API Key（仅保存在手机本地，不进入备份）", "");
        etApiKey.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout.LayoutParams akLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        akLp.rightMargin = theme.dp(8);
        etApiKey.setLayoutParams(akLp);
        keyRow.addView(etApiKey);

        Button btnPaste = theme.makeCompactButton("粘贴", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_PRIMARY);
        btnPaste.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence txt = cm.getPrimaryClip().getItemAt(0).coerceToText(context);
                if (txt != null) {
                    etApiKey.setText(txt.toString().trim());
                    coordinator.toast("已粘贴 API Key");
                    return;
                }
            }
            coordinator.toast("剪贴板为空");
        });
        keyRow.addView(btnPaste);
        card.addView(keyRow);

        spPresets.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                ApiProviderPreset p = presets.get(pos);
                if (lastBoundPresetIndex >= 0 && pos != lastBoundPresetIndex) {
                    lastBoundPresetIndex = pos;
                    etBaseUrl.setText(p.baseUrl);
                    etChatModel.setText(p.chatModel);
                    etAsrModel.setText(p.asrModel);
                    etOcrModel.setText(p.ocrModel);
                } else {
                    lastBoundPresetIndex = pos;
                }
                updateEndpointSummary(p, etBaseUrl.getText().toString(), etChatModel.getText().toString(),
                        etAsrModel.getText().toString(), etOcrModel.getText().toString());
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brLp.topMargin = theme.dp(12);
        btnRow.setLayoutParams(brLp);

        btnTestConn = theme.makeSecondaryButton("一键测试连接");
        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tcLp.rightMargin = theme.dp(8);
        btnTestConn.setLayoutParams(tcLp);
        btnTestConn.setOnClickListener(v -> runConnectionTest());

        btnSaveAi = theme.makePrimaryButton("保存配置");
        btnSaveAi.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnSaveAi.setOnClickListener(v -> saveCurrentApiConfig());

        btnRow.addView(btnTestConn);
        btnRow.addView(btnSaveAi);
        card.addView(btnRow);

        tvTestResult = theme.makeMutedLabel("");
        tvTestResult.setVisibility(View.GONE);
        tvTestResult.setPadding(theme.dp(10), theme.dp(8), theme.dp(10), theme.dp(8));
        theme.applyTabularNums(tvTestResult);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trLp.topMargin = theme.dp(8);
        tvTestResult.setLayoutParams(trLp);
        card.addView(tvTestResult);

        return card;
    }

    private void updateEndpointSummary(ApiProviderPreset preset, String baseUrl, String chatModel,
                                       String asrModel, String ocrModel) {
        String effectiveBase = (baseUrl != null && !baseUrl.trim().isEmpty()) ? baseUrl.trim() : preset.baseUrl;
        String chatUrl = AiProtocol.resolveChatUrl(preset, effectiveBase);
        String asrUrl = AiProtocol.resolveAsrUrl(preset, effectiveBase);
        String ocrUrl = AiProtocol.resolveOcrUrl(preset, effectiveBase);
        String summary = "Chat: " + (chatModel.isEmpty() ? preset.chatModel : chatModel) + "  (" + chatUrl + ")\n"
                + "ASR: " + (asrModel.isEmpty() ? preset.asrModel : asrModel) + "  (" + asrUrl + ")\n"
                + "OCR: " + (ocrModel.isEmpty() ? preset.ocrModel : ocrModel) + "  (" + ocrUrl + ")";
        tvEndpointSummary.setText(summary);
    }

    private AppCoordinator.ApiConfig readConfigFromFields() {
        List<ApiProviderPreset> presets = ApiProviderPreset.presets();
        int idx = Math.max(0, Math.min(spPresets.getSelectedItemPosition(), presets.size() - 1));
        ApiProviderPreset p = presets.get(idx);
        return new AppCoordinator.ApiConfig(
                p,
                etBaseUrl.getText().toString().trim(),
                etChatModel.getText().toString().trim(),
                etAsrModel.getText().toString().trim(),
                etOcrModel.getText().toString().trim(),
                etApiKey.getText().toString().trim()
        );
    }

    private void saveCurrentApiConfig() {
        AppCoordinator.ApiConfig cfg = readConfigFromFields();
        coordinator.saveApiConfig(cfg);
        updateEndpointSummary(cfg.preset, cfg.baseUrl, cfg.chatModel, cfg.asrModel, cfg.ocrModel);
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
        tvTestResult.setText("正在探测 " + cfg.preset.displayName + " 接口连通性...");

        AiMedicalClient.testConnection(cfg.preset, cfg.baseUrl, cfg.chatModel, cfg.apiKey, result ->
                coordinator.runOnUi(() -> {
                    btnTestConn.setEnabled(true);
                    btnTestConn.setText("一键测试连接");
                    tvTestResult.setVisibility(View.VISIBLE);
                    if (result.success) {
                        tvTestResult.setBackground(theme.rounded(UiTheme.COLOR_GREEN_BG, 8));
                        tvTestResult.setTextColor(UiTheme.COLOR_GREEN_TEXT);
                        tvTestResult.setText(result.message);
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
        TextView title = theme.makeSectionTitle("ESP32-S3 蓝牙打字机");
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

        tvBleStatus = theme.makeMutedLabel("未连接 · 点击右上角搜索 BLE-Typer-S3");
        tvBleStatus.setPadding(0, theme.dp(6), 0, theme.dp(8));
        theme.applyTabularNums(tvBleStatus);
        card.addView(tvBleStatus);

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

    public void refresh() {
        renderAccentSwatches();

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
        lastBoundPresetIndex = idx;
        if (spPresets.getSelectedItemPosition() != idx) {
            spPresets.setSelection(idx, false);
        }
        if (!etBaseUrl.hasFocus()) etBaseUrl.setText(cfg.baseUrl);
        if (!etChatModel.hasFocus()) etChatModel.setText(cfg.chatModel);
        if (!etAsrModel.hasFocus()) etAsrModel.setText(cfg.asrModel);
        if (!etOcrModel.hasFocus()) etOcrModel.setText(cfg.ocrModel);
        if (!etApiKey.hasFocus()) etApiKey.setText(cfg.apiKey);
        updateEndpointSummary(cfg.preset, cfg.baseUrl, cfg.chatModel, cfg.asrModel, cfg.ocrModel);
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
            tvBleStatus.setText("已连接 " + (snapshot.deviceName.isEmpty() ? "BLE-Typer-S3" : snapshot.deviceName)
                    + " · 单包 " + coordinator.getBle().getChunkPayloadSize() + " B");
        } else if (connecting) {
            tvBleStatus.setText("正在扫描附近 BLE-Typer-S3 设备...");
        } else {
            tvBleStatus.setText("未连接 · 点击右上角扫描连接 BLE-Typer-S3");
        }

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

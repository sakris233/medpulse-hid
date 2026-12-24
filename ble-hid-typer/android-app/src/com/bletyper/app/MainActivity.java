package com.bletyper.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.speech.RecognizerIntent;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class MainActivity extends Activity {

    private static final String TARGET_NAME = "BLE-Typer-S3";
    private static final UUID SERVICE_UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID RX_CHAR_UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID TX_CHAR_UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID CCCD_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private static final byte CMD_BEGIN = 0x01;
    private static final byte CMD_CHUNK = 0x02;
    private static final byte CMD_COMMIT = 0x03;
    private static final byte CMD_STOP = 0x04;
    private static final byte CMD_STATUS = 0x05;
    private static final byte CMD_SET_NAME = 0x06;

    private static final int REQ_BLE_PERMS = 1001;
    private static final int REQ_SPEECH = 2001;
    private static final int REQ_CAMERA = 2002;
    private static final int REQ_GALLERY = 2003;
    private static final int REQ_TPL_CAMERA = 2004;
    private static final int REQ_TPL_GALLERY = 2005;

    private EditText pendingTplFmtInput;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private OfflineDataRepo repo;
    private PatientStore store;

    // BLE state
    private BluetoothAdapter btAdapter;
    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic rxChar;
    private BluetoothGattCharacteristic txChar;
    private volatile boolean connected = false;
    private volatile boolean scanning = false;
    private volatile boolean sending = false;
    private volatile boolean typing = false;
    private volatile boolean abortSend = false;
    private volatile int chunkPayloadSize = 18;
    private volatile CountDownLatch writeLatch;
    private int speedLevel = 2;

    // App state
    private int activePatientIdx = 0;
    private int activeTplIdx = 0;
    private String activeOcrType = "数值检验单";
    private String activeGenMode = "要点成文";
    private String editingDocId = null;
    private boolean delay3sEnabled = true;
    private boolean countdownActive = false;
    private boolean aiBusy = false;
    private boolean ocrBusy = false;
    private final List<String> voiceSnippets = new ArrayList<>();
    private final List<String> ocrSnippets = new ArrayList<>();

    // Topbar & Navigation
    private TextView tvTopTitle;
    private final View[] tabPages = new View[4];
    private final TextView[] navItems = new TextView[4];
    private LinearLayout stickySendBar;
    private LinearLayout folderBottomBar;

    // Tab 0: Workspace
    private TextView tvWorkBlePill;
    private TextView tvWorkPatientPill;
    private TextView tvWorkTplPill;
    private final List<TextView> ocrChips = new ArrayList<>();
    private TextView tvVoiceCountPill;
    private TextView tvOcrCountPill;
    private final List<TextView> genModeChips = new ArrayList<>();
    private EditText etWorkNotes;
    private Button btnAiGen;
    private EditText etWorkBody;
    private TextView tvSendMetaLeft;
    private TextView tvDelayToggle;
    private TextView tvSendBytes;
    private ProgressBar sendProgressBar;
    private Button btnBigSend;

    // Tab 1: Patient Folder
    private TextView tvPfName;
    private TextView tvPfMeta;
    private Button btnPfDischarge;
    private TextView tvPfStats;
    private TextView btnPfTimeline;
    private TextView btnPfAllDocs;
    private LinearLayout pfTimelineContainer;
    private LinearLayout pfAllDocsContainer;
    private boolean pfShowTimeline = true;

    // Tab 2: Drug DB
    private EditText etDrugSearch;
    private TextView tvDrugStat;
    private LinearLayout drugListContainer;

    // Tab 3: Settings (BLE + Custom Templates + AI/OCR)
    private Button btnSetConn;
    private TextView tvSetBleSub;
    private TextView tvUsbBadge;
    private TextView tvNumBadge;
    private final TextView[] spdPills = new TextView[3];
    private EditText etSetLcdName;
    private Button btnSetLcdName;
    private LinearLayout tplListContainer;
    private EditText etCfgBaseUrl;
    private EditText etCfgTextModel;
    private EditText etCfgVisionModel;
    private EditText etCfgApiKey;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("clinical_typer_v2", MODE_PRIVATE);
        repo = new OfflineDataRepo(this);
        store = new PatientStore(this);

        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        if (bm != null) btAdapter = bm.getAdapter();

        buildUi();
        // Restore auto-saved draft if any
        String savedNotes = store.getDraftNotes();
        String savedBody = store.getDraftBody();
        if (!savedNotes.isEmpty()) etWorkNotes.setText(savedNotes);
        if (!savedBody.isEmpty()) etWorkBody.setText(savedBody);

        switchTab(0);
        renderPatientFolder();
        renderTemplateList();
        syncAllUi();

        new Thread(() -> {
            repo.ensureKbLoaded();
            repo.ensureDrugIndexLoaded();
            mainHandler.post(() -> {
                tvDrugStat.setText("离线说明书库已就绪（共 " + repo.getDrugCount() + " 种药品 · 断网可用）");
                renderDrugList("");
            });
        }).start();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (store != null && etWorkNotes != null && etWorkBody != null) {
            store.saveDraft(etWorkNotes.getText().toString(), etWorkBody.getText().toString());
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopScan();
        disconnectBle();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rounded(int fillColor, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        d.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) d.setStroke(dp(strokeDp), strokeColor);
        return d;
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(Color.WHITE, 14, Color.parseColor("#E5E7EB"), 1));
        card.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        card.setLayoutParams(lp);
        return card;
    }

    private EditText makeInput(String hint, String value) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setText(value);
        et.setSingleLine(true);
        et.setTextSize(13);
        et.setTextColor(Color.parseColor("#111827"));
        et.setBackground(rounded(Color.parseColor("#F9FAFB"), 10, Color.parseColor("#D1D5DB"), 1));
        et.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        et.setLayoutParams(lp);
        return et;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#F6F8FB"));

        // Top Bar
        LinearLayout topbar = new LinearLayout(this);
        topbar.setOrientation(LinearLayout.HORIZONTAL);
        topbar.setGravity(Gravity.CENTER_VERTICAL);
        topbar.setBackgroundColor(Color.parseColor("#F6F8FB"));
        topbar.setPadding(dp(16), dp(12), dp(14), dp(8));

        tvTopTitle = new TextView(this);
        tvTopTitle.setText("病历打字通");
        tvTopTitle.setTextColor(Color.parseColor("#111827"));
        tvTopTitle.setTextSize(19);
        tvTopTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTopTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topbar.addView(tvTopTitle);

        TextView btnTopSettings = new TextView(this);
        btnTopSettings.setText("⚙️");
        btnTopSettings.setTextSize(20);
        btnTopSettings.setPadding(dp(8), dp(4), dp(4), dp(4));
        btnTopSettings.setOnClickListener(v -> switchTab(3));
        topbar.addView(btnTopSettings);
        root.addView(topbar);

        // Main Content Frame
        FrameLayout content = new FrameLayout(this);
        content.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        tabPages[0] = buildWorkspaceTab();
        tabPages[1] = buildFolderTab();
        tabPages[2] = buildDrugTab();
        tabPages[3] = buildSettingsTab();
        for (View p : tabPages) {
            content.addView(p, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        root.addView(content);

        // Sticky bottom send bar (Workspace only)
        stickySendBar = new LinearLayout(this);
        stickySendBar.setOrientation(LinearLayout.VERTICAL);
        stickySendBar.setBackgroundColor(Color.WHITE);
        stickySendBar.setPadding(dp(12), dp(8), dp(12), dp(8));

        LinearLayout metaRow = new LinearLayout(this);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);
        tvSendMetaLeft = new TextView(this);
        tvSendMetaLeft.setTextSize(11);
        tvSendMetaLeft.setTextColor(Color.parseColor("#6B7280"));
        tvSendMetaLeft.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        metaRow.addView(tvSendMetaLeft);

        tvDelayToggle = new TextView(this);
        tvDelayToggle.setText("⏱ 3秒倒计时:开");
        tvDelayToggle.setTextSize(11);
        tvDelayToggle.setTypeface(Typeface.DEFAULT_BOLD);
        tvDelayToggle.setTextColor(Color.parseColor("#2563EB"));
        tvDelayToggle.setPadding(dp(6), dp(2), dp(8), dp(2));
        tvDelayToggle.setOnClickListener(v -> {
            delay3sEnabled = !delay3sEnabled;
            tvDelayToggle.setText(delay3sEnabled ? "⏱ 3秒倒计时:开" : "⏱ 3秒倒计时:关");
            tvDelayToggle.setTextColor(Color.parseColor(delay3sEnabled ? "#2563EB" : "#9CA3AF"));
        });
        metaRow.addView(tvDelayToggle);

        tvSendBytes = new TextView(this);
        tvSendBytes.setTextSize(11);
        tvSendBytes.setTextColor(Color.parseColor("#6B7280"));
        metaRow.addView(tvSendBytes);
        stickySendBar.addView(metaRow);

        sendProgressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        sendProgressBar.setMax(100);
        sendProgressBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams spbLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        spbLp.topMargin = dp(4);
        sendProgressBar.setLayoutParams(spbLp);
        stickySendBar.addView(sendProgressBar);

        btnBigSend = new Button(this);
        btnBigSend.setAllCaps(false);
        btnBigSend.setTextSize(15);
        btnBigSend.setTypeface(Typeface.DEFAULT_BOLD);
        btnBigSend.setTextColor(Color.WHITE);
        btnBigSend.setPadding(dp(12), dp(11), dp(12), dp(11));
        LinearLayout.LayoutParams bbsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bbsLp.topMargin = dp(6);
        btnBigSend.setLayoutParams(bbsLp);
        btnBigSend.setOnClickListener(v -> onBigSendClicked());
        stickySendBar.addView(btnBigSend);
        root.addView(stickySendBar);

        // Folder Bottom Dual Actions (Folder tab only)
        folderBottomBar = new LinearLayout(this);
        folderBottomBar.setOrientation(LinearLayout.HORIZONTAL);
        folderBottomBar.setBackgroundColor(Color.WHITE);
        folderBottomBar.setPadding(dp(12), dp(8), dp(12), dp(8));
        folderBottomBar.setVisibility(View.GONE);

        Button btnDaily = new Button(this);
        btnDaily.setText("⚡ 当日病程");
        btnDaily.setAllCaps(false);
        btnDaily.setTextSize(14);
        btnDaily.setTypeface(Typeface.DEFAULT_BOLD);
        btnDaily.setTextColor(Color.WHITE);
        btnDaily.setBackground(rounded(Color.parseColor("#7C3AED"), 12, 0, 0));
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        dLp.rightMargin = dp(8);
        btnDaily.setLayoutParams(dLp);
        btnDaily.setOnClickListener(v -> startWriteWithTemplate("日常病程记录"));
        folderBottomBar.addView(btnDaily);

        Button btnNewDoc = new Button(this);
        btnNewDoc.setText("+ 写新病历");
        btnNewDoc.setAllCaps(false);
        btnNewDoc.setTextSize(14);
        btnNewDoc.setTypeface(Typeface.DEFAULT_BOLD);
        btnNewDoc.setTextColor(Color.WHITE);
        btnNewDoc.setBackground(rounded(Color.parseColor("#10B981"), 12, 0, 0));
        btnNewDoc.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnNewDoc.setOnClickListener(v -> startWriteWithTemplate("入院记录"));
        folderBottomBar.addView(btnNewDoc);
        root.addView(folderBottomBar);

        // Bottom 4-Tab Nav
        View div = new View(this);
        div.setBackgroundColor(Color.parseColor("#E5E7EB"));
        root.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(Color.WHITE);
        nav.setPadding(0, dp(7), 0, dp(7));
        String[] labels = {"🏠\n工作台", "📁\n病历夹", "💊\n药品库", "⚙️\n设置"};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView tv = new TextView(this);
            tv.setText(labels[i]);
            tv.setGravity(Gravity.CENTER);
            tv.setTextSize(11);
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tv.setOnClickListener(v -> switchTab(idx));
            navItems[i] = tv;
            nav.addView(tv);
        }
        root.addView(nav);

        setContentView(root);
    }

    private void switchTab(int idx) {
        for (int i = 0; i < 4; i++) {
            tabPages[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
            navItems[i].setTextColor(Color.parseColor(i == idx ? "#10B981" : "#6B7280"));
            navItems[i].setTypeface(i == idx ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
        stickySendBar.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
        folderBottomBar.setVisibility(idx == 1 ? View.VISIBLE : View.GONE);

        PatientStore.Patient p = currentPatient();
        if (idx == 0) tvTopTitle.setText("病历打字通");
        else if (idx == 1) tvTopTitle.setText(p.bed + " " + p.name + " · 病历夹");
        else if (idx == 2) tvTopTitle.setText("离线药品说明书库");
        else tvTopTitle.setText("设置 · 模板与蓝牙设备");
    }

    private PatientStore.Patient currentPatient() {
        if (activePatientIdx < 0 || activePatientIdx >= store.patients.size()) activePatientIdx = 0;
        return store.patients.get(activePatientIdx);
    }

    private PatientStore.CustomTemplate currentTemplate() {
        if (activeTplIdx < 0 || activeTplIdx >= store.templates.size()) activeTplIdx = 0;
        return store.templates.get(activeTplIdx);
    }

    // ==================== TAB 0: Workspace ====================
    private View buildWorkspaceTab() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), dp(2), dp(12), dp(14));
        sv.addView(col);

        // Top 3 status pills
        LinearLayout pills = new LinearLayout(this);
        pills.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pLp.bottomMargin = dp(8);
        pills.setLayoutParams(pLp);

        tvWorkBlePill = makeSmallPill("● 未连接", "#FEE2E2", "#DC2626");
        tvWorkBlePill.setOnClickListener(v -> switchTab(3));
        tvWorkPatientPill = makeSmallPill("👤 病人", "#EEF2F6", "#374151");
        tvWorkPatientPill.setOnClickListener(v -> showSwitchPatientDialog());
        tvWorkTplPill = makeSmallPill("📄 入院记录 ▾", "#E6F7F0", "#047857");
        tvWorkTplPill.setOnClickListener(v -> showTemplatePickerDialog());

        addWithMargin(pills, tvWorkBlePill, dp(6));
        addWithMargin(pills, tvWorkPatientPill, dp(6));
        pills.addView(tvWorkTplPill);
        col.addView(pills);

        // Voice + OCR + AI Card
        LinearLayout card = makeCard();
        LinearLayout dual = new LinearLayout(this);
        dual.setOrientation(LinearLayout.HORIZONTAL);

        // Voice tile
        LinearLayout voiceTile = new LinearLayout(this);
        voiceTile.setOrientation(LinearLayout.VERTICAL);
        voiceTile.setBackground(rounded(Color.parseColor("#E6FAF0"), 12, 0, 0));
        voiceTile.setPadding(dp(12), dp(10), dp(12), dp(10));
        TextView vt1 = new TextView(this);
        vt1.setText("🎙️ 语音口述");
        vt1.setTextSize(14);
        vt1.setTypeface(Typeface.DEFAULT_BOLD);
        vt1.setTextColor(Color.parseColor("#065F46"));
        TextView vt2 = new TextView(this);
        vt2.setText("点击开始语音转字");
        vt2.setTextSize(11);
        vt2.setTextColor(Color.parseColor("#047857"));
        voiceTile.addView(vt1);
        voiceTile.addView(vt2);
        voiceTile.setOnClickListener(v -> launchVoiceRecognition());
        LinearLayout.LayoutParams vtLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        vtLp.rightMargin = dp(8);
        voiceTile.setLayoutParams(vtLp);
        dual.addView(voiceTile);

        // OCR tile
        LinearLayout ocrTile = new LinearLayout(this);
        ocrTile.setOrientation(LinearLayout.VERTICAL);
        ocrTile.setBackground(rounded(Color.parseColor("#EEF2FF"), 12, 0, 0));
        ocrTile.setPadding(dp(12), dp(10), dp(12), dp(10));
        TextView ot1 = new TextView(this);
        ot1.setText("📷 拍检验单 OCR");
        ot1.setTextSize(14);
        ot1.setTypeface(Typeface.DEFAULT_BOLD);
        ot1.setTextColor(Color.parseColor("#1E3A8A"));
        TextView ot2 = new TextView(this);
        ot2.setText("拍照或相册识别");
        ot2.setTextSize(11);
        ot2.setTextColor(Color.parseColor("#3B82F6"));
        ocrTile.addView(ot1);
        ocrTile.addView(ot2);
        ocrTile.setOnClickListener(v -> showOcrSourceDialog());
        ocrTile.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        dual.addView(ocrTile);
        card.addView(dual);

        // 3 OCR type chips
        LinearLayout ocrRow = new LinearLayout(this);
        ocrRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams orLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        orLp.topMargin = dp(8);
        ocrRow.setLayoutParams(orLp);
        String[] ocrTypes = {"数值检验单", "图文检查报告", "外院病历/带药"};
        for (int i = 0; i < ocrTypes.length; i++) {
            final String t = ocrTypes[i];
            TextView tv = new TextView(this);
            tv.setText(t);
            tv.setTag(t);
            tv.setTextSize(11);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(dp(4), dp(6), dp(4), dp(6));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < 2) clp.rightMargin = dp(6);
            tv.setLayoutParams(clp);
            tv.setOnClickListener(v -> { activeOcrType = t; refreshOcrChips(); });
            ocrChips.add(tv);
            ocrRow.addView(tv);
        }
        card.addView(ocrRow);
        refreshOcrChips();

        // Voice / OCR collected counts
        LinearLayout cntRow = new LinearLayout(this);
        cntRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams cntLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cntLp.topMargin = dp(8);
        cntRow.setLayoutParams(cntLp);

        tvVoiceCountPill = makeCountPill("🎙️ 口述 0 ▾");
        tvVoiceCountPill.setOnClickListener(v -> showSnippetManager("已采集语音口述", voiceSnippets));
        LinearLayout.LayoutParams vcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        vcLp.rightMargin = dp(8);
        tvVoiceCountPill.setLayoutParams(vcLp);
        cntRow.addView(tvVoiceCountPill);

        tvOcrCountPill = makeCountPill("🧪 检验检查 0 ▾");
        tvOcrCountPill.setOnClickListener(v -> showSnippetManager("已识别检验检查", ocrSnippets));
        tvOcrCountPill.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        cntRow.addView(tvOcrCountPill);
        card.addView(cntRow);

        // 3 Generation Modes: 要点成文 / 润色纠错 / 模板填空
        LinearLayout seg = new LinearLayout(this);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setBackground(rounded(Color.WHITE, 20, Color.parseColor("#E5E7EB"), 1));
        seg.setPadding(dp(3), dp(3), dp(3), dp(3));
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        segLp.topMargin = dp(10);
        seg.setLayoutParams(segLp);

        String[] modes = {"要点成文", "润色纠错", "模板填空"};
        for (String m : modes) {
            TextView tv = new TextView(this);
            tv.setTag(m);
            tv.setGravity(Gravity.CENTER);
            tv.setTextSize(12);
            tv.setPadding(dp(4), dp(6), dp(4), dp(6));
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tv.setOnClickListener(v -> { activeGenMode = m; refreshGenModeChips(); syncAllUi(); });
            genModeChips.add(tv);
            seg.addView(tv);
        }
        card.addView(seg);
        refreshGenModeChips();

        // Supplementary notes + De-id
        LinearLayout noteHead = new LinearLayout(this);
        noteHead.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams nhLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nhLp.topMargin = dp(8);
        noteHead.setLayoutParams(nhLp);
        TextView nhLeft = new TextView(this);
        nhLeft.setText("补充要点（已有口述/检验单可直接生成）");
        nhLeft.setTextSize(11);
        nhLeft.setTextColor(Color.parseColor("#6B7280"));
        nhLeft.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        noteHead.addView(nhLeft);

        TextView btnDeid = new TextView(this);
        btnDeid.setText("🛡️ 一键脱敏");
        btnDeid.setTextSize(12);
        btnDeid.setTypeface(Typeface.DEFAULT_BOLD);
        btnDeid.setTextColor(Color.parseColor("#059669"));
        btnDeid.setOnClickListener(v -> {
            etWorkNotes.setText(AiMedicalClient.deidentify(etWorkNotes.getText().toString()));
            Toast.makeText(this, "本地隐私脱敏完成", Toast.LENGTH_SHORT).show();
        });
        noteHead.addView(btnDeid);
        card.addView(noteHead);

        etWorkNotes = new EditText(this);
        etWorkNotes.setHint("补充主诉、阳性体征或粘贴已有草稿...");
        etWorkNotes.setGravity(Gravity.TOP | Gravity.START);
        etWorkNotes.setMinLines(3);
        etWorkNotes.setTextSize(13);
        etWorkNotes.setBackground(rounded(Color.parseColor("#F9FAFB"), 10, Color.parseColor("#E5E7EB"), 1));
        etWorkNotes.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams wnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wnLp.topMargin = dp(4);
        etWorkNotes.setLayoutParams(wnLp);
        card.addView(etWorkNotes);

        btnAiGen = new Button(this);
        btnAiGen.setAllCaps(false);
        btnAiGen.setTextSize(14);
        btnAiGen.setTypeface(Typeface.DEFAULT_BOLD);
        btnAiGen.setTextColor(Color.WHITE);
        btnAiGen.setBackground(rounded(Color.parseColor("#2563EB"), 22, 0, 0));
        LinearLayout.LayoutParams agLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        agLp.topMargin = dp(9);
        btnAiGen.setLayoutParams(agLp);
        btnAiGen.setOnClickListener(v -> triggerAiGenerate());
        card.addView(btnAiGen);
        col.addView(card);

        // Medical Record Body Card
        LinearLayout bodyCard = makeCard();
        LinearLayout bHead = new LinearLayout(this);
        bHead.setOrientation(LinearLayout.HORIZONTAL);
        TextView bt = new TextView(this);
        bt.setText("病历正文");
        bt.setTextSize(14);
        bt.setTypeface(Typeface.DEFAULT_BOLD);
        bt.setTextColor(Color.parseColor("#111827"));
        bt.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bHead.addView(bt);

        TextView btnQuickExam = new TextView(this);
        btnQuickExam.setText("➕查体");
        btnQuickExam.setTextSize(12);
        btnQuickExam.setTextColor(Color.parseColor("#0284C7"));
        btnQuickExam.setPadding(0, 0, dp(8), 0);
        btnQuickExam.setOnClickListener(v -> {
            String exam = "【体格检查】T 36.5℃，P 76次/分，R 18次/分，BP 122/76mmHg。神志清楚，精神可，双肺呼吸音清，未闻及干湿性啰音。心率76次/分，律齐，各瓣膜听诊区未闻及病理性杂音。腹软，无压痛及反跳痛，双下肢无水肿。";
            String cur = etWorkBody.getText().toString();
            etWorkBody.setText((cur.isEmpty() ? "" : cur + "\n") + exam);
            syncAllUi();
            Toast.makeText(this, "已插入常规查体", Toast.LENGTH_SHORT).show();
        });
        bHead.addView(btnQuickExam);

        TextView btnSplitSend = new TextView(this);
        btnSplitSend.setText("📄分段");
        btnSplitSend.setTextSize(12);
        btnSplitSend.setTypeface(Typeface.DEFAULT_BOLD);
        btnSplitSend.setTextColor(Color.parseColor("#7C3AED"));
        btnSplitSend.setPadding(0, 0, dp(8), 0);
        btnSplitSend.setOnClickListener(v -> showSplitSectionSendDialog());
        bHead.addView(btnSplitSend);

        TextView btnArchive = new TextView(this);
        btnArchive.setText("📁归档");
        btnArchive.setTextSize(12);
        btnArchive.setTypeface(Typeface.DEFAULT_BOLD);
        btnArchive.setTextColor(Color.parseColor("#2563EB"));
        btnArchive.setPadding(0, 0, dp(8), 0);
        btnArchive.setOnClickListener(v -> archiveCurrentBody());
        bHead.addView(btnArchive);

        TextView btnPaste = new TextView(this);
        btnPaste.setText("粘贴");
        btnPaste.setTextSize(12);
        btnPaste.setTextColor(Color.parseColor("#059669"));
        btnPaste.setPadding(0, 0, dp(8), 0);
        btnPaste.setOnClickListener(v -> pasteClipboardToBody());
        bHead.addView(btnPaste);

        TextView btnClear = new TextView(this);
        btnClear.setText("清空");
        btnClear.setTextSize(12);
        btnClear.setTextColor(Color.parseColor("#EF4444"));
        btnClear.setOnClickListener(v -> { editingDocId = null; etWorkBody.setText(""); syncAllUi(); });
        bHead.addView(btnClear);
        bodyCard.addView(bHead);

        etWorkBody = new EditText(this);
        etWorkBody.setHint("在此书写，或由 AI 结合语音口述、检验单 OCR 与自定义模板生成...");
        etWorkBody.setGravity(Gravity.TOP | Gravity.START);
        etWorkBody.setMinLines(6);
        etWorkBody.setTextSize(13);
        etWorkBody.setBackground(rounded(Color.parseColor("#F9FAFB"), 10, Color.parseColor("#E5E7EB"), 1));
        etWorkBody.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams wbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wbLp.topMargin = dp(6);
        etWorkBody.setLayoutParams(wbLp);
        etWorkBody.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { syncAllUi(); }
        });
        bodyCard.addView(etWorkBody);
        col.addView(bodyCard);

        return sv;
    }

    private TextView makeSmallPill(String text, String bgHex, String fgHex) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(11);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(Color.parseColor(fgHex));
        tv.setBackground(rounded(Color.parseColor(bgHex), 16, 0, 0));
        tv.setPadding(dp(9), dp(5), dp(9), dp(5));
        return tv;
    }

    private TextView makeCountPill(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(12);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setTextColor(Color.parseColor("#374151"));
        tv.setBackground(rounded(Color.parseColor("#F3F4F6"), 16, 0, 0));
        tv.setPadding(dp(8), dp(6), dp(8), dp(6));
        return tv;
    }

    private void addWithMargin(LinearLayout parent, View child, int rightMarginPx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = rightMarginPx;
        child.setLayoutParams(lp);
        parent.addView(child);
    }

    private void refreshOcrChips() {
        for (TextView tv : ocrChips) {
            boolean act = activeOcrType.equals(tv.getTag());
            tv.setBackground(rounded(Color.parseColor(act ? "#E0E7FF" : "#F3F4F6"), 14, 0, 0));
            tv.setTextColor(Color.parseColor(act ? "#2563EB" : "#4B5563"));
            tv.setTypeface(act ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    private void refreshGenModeChips() {
        for (TextView tv : genModeChips) {
            String m = String.valueOf(tv.getTag());
            boolean act = activeGenMode.equals(m);
            tv.setText(act ? "✓ " + m : m);
            tv.setBackground(act ? rounded(Color.parseColor("#EFF6FF"), 16, 0, 0) : null);
            tv.setTextColor(Color.parseColor(act ? "#2563EB" : "#4B5563"));
            tv.setTypeface(act ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    // ---- Voice Recognition & Camera/Gallery OCR ----
    private void launchVoiceRecognition() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.CHINA.toLanguageTag());
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "请口述病史、查体或查房要点...");
        try {
            startActivityForResult(intent, REQ_SPEECH);
        } catch (Exception e) {
            Toast.makeText(this, "当前手机未安装系统语音识别服务，可直接用输入法键盘语音输入", Toast.LENGTH_LONG).show();
        }
    }

    private void showOcrSourceDialog() {
        if (ocrBusy) {
            Toast.makeText(this, "正在识别上一张图片，请稍候...", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] opts = {"📷 拍照识别（" + activeOcrType + "）", "🖼️ 从相册选图识别"};
        new AlertDialog.Builder(this)
                .setTitle("选择 OCR 图片来源")
                .setItems(opts, (d, which) -> {
                    if (which == 0) {
                        try {
                            startActivityForResult(new Intent(MediaStore.ACTION_IMAGE_CAPTURE), REQ_CAMERA);
                        } catch (Exception e) {
                            Toast.makeText(this, "无法打开相机：" + e.getMessage(), Toast.LENGTH_SHORT).show();
                        }
                    } else {
                        Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                        pick.setType("image/*");
                        startActivityForResult(Intent.createChooser(pick, "选择检验单/检查报告图片"), REQ_GALLERY);
                    }
                })
                .show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) return;

        if (requestCode == REQ_SPEECH) {
            ArrayList<String> results = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (results != null && !results.isEmpty()) {
                voiceSnippets.add(results.get(0));
                syncAllUi();
                Toast.makeText(this, "🎙️ 语音口述已记录 (#" + voiceSnippets.size() + ")", Toast.LENGTH_SHORT).show();
            }
        } else if (requestCode == REQ_CAMERA) {
            Bundle extras = data.getExtras();
            if (extras != null && extras.get("data") instanceof Bitmap) {
                runVisionOcr((Bitmap) extras.get("data"));
            }
        } else if (requestCode == REQ_GALLERY) {
            Uri uri = data.getData();
            if (uri != null) {
                try (InputStream is = getContentResolver().openInputStream(uri)) {
                    Bitmap bmp = BitmapFactory.decodeStream(is);
                    if (bmp != null) runVisionOcr(bmp);
                } catch (Exception e) {
                    Toast.makeText(this, "读取图片失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
            }
        } else if (requestCode == REQ_TPL_CAMERA) {
            Bundle extras = data.getExtras();
            if (extras != null && extras.get("data") instanceof Bitmap) {
                runTemplateImageExtract((Bitmap) extras.get("data"));
            }
        } else if (requestCode == REQ_TPL_GALLERY) {
            Uri uri = data.getData();
            if (uri != null) {
                try (InputStream is = getContentResolver().openInputStream(uri)) {
                    Bitmap bmp = BitmapFactory.decodeStream(is);
                    if (bmp != null) runTemplateImageExtract(bmp);
                } catch (Exception e) {
                    Toast.makeText(this, "读取图片失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
            }
        }
    }

    private void runTemplateImageExtract(Bitmap src) {
        int maxDim = 1280;
        int w = src.getWidth(), h = src.getHeight();
        Bitmap scaled = (w > maxDim || h > maxDim)
                ? Bitmap.createScaledBitmap(src, Math.round(w * Math.min((float) maxDim / w, (float) maxDim / h)),
                Math.round(h * Math.min((float) maxDim / w, (float) maxDim / h)), true)
                : src;
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos);
        String baseUrl = prefs.getString("ai_url", "https://open.bigmodel.cn/api/paas/v4");
        String visionModel = prefs.getString("ai_vision_model", "glm-4v-flash");
        String apiKey = prefs.getString("ai_key", "");
        Toast.makeText(this, "📷 正在通过视觉 AI 提取模板结构...", Toast.LENGTH_SHORT).show();
        AiMedicalClient.extractTemplateFromImage(baseUrl, visionModel, apiKey, baos.toByteArray(),
                new AiMedicalClient.OcrCallback() {
                    @Override public void onSuccess(String extractedText) {
                        mainHandler.post(() -> {
                            if (pendingTplFmtInput != null) pendingTplFmtInput.setText(extractedText);
                            Toast.makeText(MainActivity.this, "✨ 已自动提取模板段落", Toast.LENGTH_SHORT).show();
                        });
                    }
                    @Override public void onError(String message) {
                        mainHandler.post(() -> Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show());
                    }
                });
    }

    private void runVisionOcr(Bitmap src) {
        int maxDim = 1280;
        int w = src.getWidth(), h = src.getHeight();
        Bitmap scaled = src;
        if (w > maxDim || h > maxDim) {
            float ratio = Math.min((float) maxDim / w, (float) maxDim / h);
            scaled = Bitmap.createScaledBitmap(src, Math.round(w * ratio), Math.round(h * ratio), true);
        }
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos);
        byte[] jpeg = baos.toByteArray();

        String baseUrl = prefs.getString("ai_url", "https://open.bigmodel.cn/api/paas/v4");
        String visionModel = prefs.getString("ai_vision_model", "glm-4v-flash");
        String apiKey = prefs.getString("ai_key", "");

        ocrBusy = true;
        Toast.makeText(this, "📷 正在通过视觉 AI 识别" + activeOcrType + "...", Toast.LENGTH_SHORT).show();
        AiMedicalClient.recognizeImageOcr(baseUrl, visionModel, apiKey, activeOcrType, jpeg, new AiMedicalClient.OcrCallback() {
            @Override
            public void onSuccess(String extractedText) {
                mainHandler.post(() -> {
                    ocrBusy = false;
                    ocrSnippets.add(extractedText);
                    syncAllUi();
                    Toast.makeText(MainActivity.this, "✅ OCR 识别完成，已加入检验素材", Toast.LENGTH_SHORT).show();
                });
            }

            @Override
            public void onError(String message) {
                mainHandler.post(() -> {
                    ocrBusy = false;
                    Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void showSnippetManager(String title, List<String> list) {
        if (list.isEmpty()) {
            Toast.makeText(this, "暂无" + title, Toast.LENGTH_SHORT).show();
            return;
        }
        String[] items = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            String s = list.get(i);
            items[i] = (i + 1) + ". " + (s.length() > 45 ? s.substring(0, 45) + "..." : s);
        }
        new AlertDialog.Builder(this)
                .setTitle(title + "（点击单条可编辑/删除）")
                .setItems(items, (d, which) -> {
                    EditText et = new EditText(this);
                    et.setText(list.get(which));
                    et.setMinLines(3);
                    et.setPadding(dp(14), dp(10), dp(14), dp(10));
                    new AlertDialog.Builder(this)
                            .setTitle("编辑或删除第 " + (which + 1) + " 条")
                            .setView(et)
                            .setNeutralButton("取消", null)
                            .setNegativeButton("删除本条", (d2, w2) -> { list.remove(which); syncAllUi(); })
                            .setPositiveButton("保存修改", (d2, w2) -> {
                                list.set(which, et.getText().toString().trim());
                                syncAllUi();
                            }).show();
                })
                .setNegativeButton("全部清空", (d, w) -> { list.clear(); syncAllUi(); })
                .setPositiveButton("关闭", null)
                .show();
    }

    private void showTemplatePickerDialog() {
        String[] names = new String[store.templates.size()];
        for (int i = 0; i < store.templates.size(); i++) names[i] = store.templates.get(i).name;
        new AlertDialog.Builder(this)
                .setTitle("选择 AI 生成文书模板")
                .setSingleChoiceItems(names, activeTplIdx, (d, which) -> {
                    activeTplIdx = which;
                    renderTemplateList();
                    syncAllUi();
                    d.dismiss();
                })
                .setNeutralButton("去设置新建模板", (d, w) -> switchTab(3))
                .show();
    }

    private void triggerAiGenerate() {
        if (aiBusy) return;
        PatientStore.Patient p = currentPatient();
        PatientStore.CustomTemplate tpl = currentTemplate();

        StringBuilder combined = new StringBuilder();
        combined.append("患者信息：").append(p.displayLabel()).append("，诊断：").append(p.diag).append("\n");
        String historyCtx = store.buildHistoryContext(p, tpl.name);
        if (!historyCtx.isEmpty()) {
            combined.append("\n").append(historyCtx).append("\n");
        }
        if (!voiceSnippets.isEmpty()) {
            combined.append("\n【医生语音口述】\n");
            for (String s : voiceSnippets) combined.append("- ").append(s).append("\n");
        }
        if (!ocrSnippets.isEmpty()) {
            combined.append("\n【检验检查 OCR】\n");
            for (String s : ocrSnippets) combined.append("- ").append(s).append("\n");
        }
        String notes = etWorkNotes.getText().toString().trim();
        if (!notes.isEmpty()) {
            combined.append("\n【补充要点/草稿】\n").append(notes).append("\n");
        }
        if ("润色纠错".equals(activeGenMode) && etWorkBody.getText().length() > 0) {
            combined.append("\n【待润色正文】\n").append(etWorkBody.getText().toString()).append("\n");
        }
        if (voiceSnippets.isEmpty() && ocrSnippets.isEmpty() && notes.isEmpty() && etWorkBody.getText().length() == 0) {
            Toast.makeText(this, "请先语音口述、拍检验单或填写补充要点", Toast.LENGTH_SHORT).show();
            return;
        }

        String baseUrl = prefs.getString("ai_url", "https://open.bigmodel.cn/api/paas/v4");
        String model = prefs.getString("ai_model", "glm-4-flash");
        String apiKey = prefs.getString("ai_key", "");
        if (apiKey.isEmpty()) {
            switchTab(3);
            Toast.makeText(this, "请先在「设置」中填入大模型 API Key", Toast.LENGTH_LONG).show();
            return;
        }

        aiBusy = true;
        etWorkBody.setText("");
        btnAiGen.setEnabled(false);
        btnAiGen.setText("✨ AI 正在流式书写《" + tpl.name + "》...");

        AiMedicalClient.generateStream(baseUrl, model, apiKey, tpl.name, tpl.format, activeGenMode, combined.toString(),
                new AiMedicalClient.StreamCallback() {
                    @Override public void onDelta(String chunk) {
                        mainHandler.post(() -> etWorkBody.append(chunk));
                    }
                    @Override public void onComplete(String fullText) {
                        mainHandler.post(() -> {
                            aiBusy = false;
                            btnAiGen.setEnabled(true);
                            syncAllUi();
                            Toast.makeText(MainActivity.this, "✅ 病历生成完成", Toast.LENGTH_SHORT).show();
                        });
                    }
                    @Override public void onError(String message) {
                        mainHandler.post(() -> {
                            aiBusy = false;
                            btnAiGen.setEnabled(true);
                            syncAllUi();
                            Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                        });
                    }
                });
    }

    private void archiveCurrentBody() {
        String txt = etWorkBody.getText().toString().trim();
        if (txt.isEmpty()) {
            Toast.makeText(this, "病历正文为空，无法归档", Toast.LENGTH_SHORT).show();
            return;
        }
        PatientStore.Patient p = currentPatient();
        if (editingDocId != null) {
            for (PatientStore.DocRecord d : p.docs) {
                if (editingDocId.equals(d.id)) {
                    new AlertDialog.Builder(this)
                            .setTitle("保存方式")
                            .setMessage("当前正在编辑已归档的《" + d.type + "》，要覆盖原记录还是另存为新文书？")
                            .setNegativeButton("另存为新文书", (dlg, w) -> saveAsNewDoc(p, txt))
                            .setPositiveButton("覆盖原记录", (dlg, w) -> {
                                d.text = txt;
                                d.time = PatientStore.nowTimeLabel() + "(改)";
                                store.save();
                                renderPatientFolder();
                                Toast.makeText(this, "✅ 已覆盖更新原记录", Toast.LENGTH_SHORT).show();
                            }).show();
                    return;
                }
            }
        }
        saveAsNewDoc(p, txt);
    }

    private void saveAsNewDoc(PatientStore.Patient p, String txt) {
        PatientStore.DocRecord rec = new PatientStore.DocRecord(
                null, PatientStore.todayDateLabel(), PatientStore.nowTimeLabel(), currentTemplate().name, txt);
        p.docs.add(0, rec);
        editingDocId = rec.id;
        store.save();
        renderPatientFolder();
        Toast.makeText(this, "📁 已归档至 " + p.bed + " " + p.name + " 的病历夹", Toast.LENGTH_SHORT).show();
    }

    private void showSplitSectionSendDialog() {
        String txt = etWorkBody.getText().toString().trim();
        if (txt.isEmpty()) { Toast.makeText(this, "病历正文为空", Toast.LENGTH_SHORT).show(); return; }
        String[] rawParts = txt.split("(?=【[^】]+】)");
        List<String> titles = new ArrayList<>();
        List<String> bodies = new ArrayList<>();
        for (String part : rawParts) {
            String p = part.trim();
            if (p.isEmpty()) continue;
            if (p.startsWith("【") && p.indexOf('】') > 1) {
                int end = p.indexOf('】');
                titles.add(p.substring(0, end + 1));
                bodies.add(p.substring(end + 1).trim());
            } else {
                titles.add("段落 " + (titles.size() + 1));
                bodies.add(p);
            }
        }
        String[] display = new String[titles.size()];
        for (int i = 0; i < titles.size(); i++) {
            String b = bodies.get(i);
            display[i] = "➤ " + titles.get(i) + "  " + (b.length() > 26 ? b.substring(0, 26) + "..." : b);
        }
        new AlertDialog.Builder(this)
                .setTitle("📄 分段敲入医院 HIS（点击即发送本段）")
                .setItems(display, (d, which) -> sendTextWithGuardAndCountdown(bodies.get(which)))
                .setNegativeButton("关闭", null)
                .show();
    }

    private void pasteClipboardToBody() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
            CharSequence txt = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
            if (txt != null && txt.length() > 0) {
                etWorkBody.setText(txt);
                syncAllUi();
                return;
            }
        }
        Toast.makeText(this, "剪贴板为空", Toast.LENGTH_SHORT).show();
    }

    // ==================== TAB 1: Patient Folder ====================
    private View buildFolderTab() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), dp(4), dp(12), dp(14));
        sv.addView(col);

        // Patient Banner Card
        LinearLayout banner = makeCard();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvPfName = new TextView(this);
        tvPfName.setTextSize(18);
        tvPfName.setTypeface(Typeface.DEFAULT_BOLD);
        tvPfName.setTextColor(Color.parseColor("#111827"));
        tvPfMeta = new TextView(this);
        tvPfMeta.setTextSize(12);
        tvPfMeta.setTextColor(Color.parseColor("#6B7280"));
        info.addView(tvPfName);
        info.addView(tvPfMeta);
        row.addView(info);

        Button btnEdit = makeMiniBtn("编辑", "#E5E7EB", "#374151");
        btnEdit.setOnClickListener(v -> showEditPatientDialog(currentPatient()));
        addWithMargin(row, btnEdit, dp(5));

        Button btnSw = makeMiniBtn("切换", "#E5E7EB", "#374151");
        btnSw.setOnClickListener(v -> showSwitchPatientDialog(false));
        addWithMargin(row, btnSw, dp(5));

        Button btnAdd = makeMiniBtn("+ 新建", "#2563EB", "#FFFFFF");
        btnAdd.setOnClickListener(v -> showAddPatientDialog());
        row.addView(btnAdd);
        banner.addView(row);

        LinearLayout lifeRow = new LinearLayout(this);
        lifeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lrLp.topMargin = dp(8);
        lifeRow.setLayoutParams(lrLp);

        btnPfDischarge = makeMiniBtn("🚪 办理出院", "#FEF2F2", "#DC2626");
        LinearLayout.LayoutParams dLp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        dLp1.rightMargin = dp(8);
        btnPfDischarge.setLayoutParams(dLp1);
        btnPfDischarge.setOnClickListener(v -> toggleDischargeCurrentPatient());

        Button btnViewOut = makeMiniBtn("📦 已出院 / 召回", "#EFF6FF", "#2563EB");
        btnViewOut.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnViewOut.setOnClickListener(v -> showSwitchPatientDialog(true));
        lifeRow.addView(btnPfDischarge);
        lifeRow.addView(btnViewOut);
        banner.addView(lifeRow);
        col.addView(banner);

        // Segmented toggle: 病历日程 / 全部文书
        LinearLayout seg = new LinearLayout(this);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setBackground(rounded(Color.parseColor("#EEF2F6"), 12, 0, 0));
        seg.setPadding(dp(3), dp(3), dp(3), dp(3));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.bottomMargin = dp(8);
        seg.setLayoutParams(sLp);

        btnPfTimeline = new TextView(this);
        btnPfTimeline.setText("📅 病历日程");
        btnPfTimeline.setGravity(Gravity.CENTER);
        btnPfTimeline.setTextSize(13);
        btnPfTimeline.setPadding(0, dp(8), 0, dp(8));
        btnPfTimeline.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnPfTimeline.setOnClickListener(v -> { pfShowTimeline = true; renderPatientFolder(); });

        btnPfAllDocs = new TextView(this);
        btnPfAllDocs.setText("📄 全部文书");
        btnPfAllDocs.setGravity(Gravity.CENTER);
        btnPfAllDocs.setTextSize(13);
        btnPfAllDocs.setPadding(0, dp(8), 0, dp(8));
        btnPfAllDocs.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnPfAllDocs.setOnClickListener(v -> { pfShowTimeline = false; renderPatientFolder(); });
        seg.addView(btnPfTimeline);
        seg.addView(btnPfAllDocs);
        col.addView(seg);

        tvPfStats = new TextView(this);
        tvPfStats.setTextSize(12);
        tvPfStats.setTextColor(Color.parseColor("#6B7280"));
        tvPfStats.setPadding(dp(4), 0, 0, dp(8));
        col.addView(tvPfStats);

        pfTimelineContainer = new LinearLayout(this);
        pfTimelineContainer.setOrientation(LinearLayout.VERTICAL);
        col.addView(pfTimelineContainer);

        pfAllDocsContainer = new LinearLayout(this);
        pfAllDocsContainer.setOrientation(LinearLayout.VERTICAL);
        col.addView(pfAllDocsContainer);

        return sv;
    }

    private Button makeMiniBtn(String text, String bgHex, String fgHex) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(Color.parseColor(fgHex));
        b.setBackground(rounded(Color.parseColor(bgHex), 8, 0, 0));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(10), dp(6), dp(10), dp(6));
        return b;
    }

    private void renderPatientFolder() {
        PatientStore.Patient p = currentPatient();
        tvPfName.setText(p.displayLabel() + (p.discharged ? " [已出院]" : ""));
        tvPfMeta.setText("住院号：" + (p.admNo.isEmpty() ? "未填" : p.admNo) + " · 诊断：" + p.diag
                + (p.discharged ? " · 出院 " + p.dischargeDate : ""));
        if (btnPfDischarge != null) {
            btnPfDischarge.setText(p.discharged ? "↩️ 一键召回在院" : "🚪 办理出院");
            btnPfDischarge.setBackground(rounded(Color.parseColor(p.discharged ? "#ECFDF5" : "#FEF2F2"), 8, 0, 0));
            btnPfDischarge.setTextColor(Color.parseColor(p.discharged ? "#059669" : "#DC2626"));
        }

        btnPfTimeline.setBackground(pfShowTimeline ? rounded(Color.parseColor("#2563EB"), 10, 0, 0) : null);
        btnPfTimeline.setTextColor(Color.parseColor(pfShowTimeline ? "#FFFFFF" : "#4B5563"));
        btnPfAllDocs.setBackground(!pfShowTimeline ? rounded(Color.parseColor("#2563EB"), 10, 0, 0) : null);
        btnPfAllDocs.setTextColor(Color.parseColor(!pfShowTimeline ? "#FFFFFF" : "#4B5563"));

        pfTimelineContainer.setVisibility(pfShowTimeline ? View.VISIBLE : View.GONE);
        pfAllDocsContainer.setVisibility(!pfShowTimeline ? View.VISIBLE : View.GONE);

        Map<String, List<PatientStore.DocRecord>> byDate = new LinkedHashMap<>();
        byDate.put(PatientStore.todayDateLabel() + " · 今天", new ArrayList<>());
        for (PatientStore.DocRecord d : p.docs) {
            String key = d.date.equals(PatientStore.todayDateLabel()) ? d.date + " · 今天" : d.date;
            if (!byDate.containsKey(key)) byDate.put(key, new ArrayList<>());
            byDate.get(key).add(d);
        }
        tvPfStats.setText("病历历程 · " + byDate.size() + " 个日期 / 共 " + p.docs.size() + " 份文书");

        pfTimelineContainer.removeAllViews();
        for (Map.Entry<String, List<PatientStore.DocRecord>> entry : byDate.entrySet()) {
            LinearLayout card = makeCard();
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView tvDate = new TextView(this);
            tvDate.setText(entry.getKey() + (entry.getValue().isEmpty() ? "" : " (" + entry.getValue().size() + ")"));
            tvDate.setTextSize(14);
            tvDate.setTypeface(Typeface.DEFAULT_BOLD);
            tvDate.setTextColor(Color.parseColor("#111827"));
            tvDate.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            head.addView(tvDate);

            Button bNew = makeMiniBtn("+ 新建", "#EFF6FF", "#2563EB");
            bNew.setOnClickListener(v -> startWriteWithTemplate("日常病程记录"));
            head.addView(bNew);
            card.addView(head);

            if (entry.getValue().isEmpty()) {
                TextView empty = new TextView(this);
                empty.setText("暂无文书 · 点右上「+ 新建」添加");
                empty.setTextSize(12);
                empty.setTextColor(Color.parseColor("#9CA3AF"));
                empty.setPadding(0, dp(6), 0, 0);
                card.addView(empty);
            } else {
                for (PatientStore.DocRecord doc : entry.getValue()) {
                    card.addView(makeDocRowView(doc));
                }
            }
            pfTimelineContainer.addView(card);
        }

        pfAllDocsContainer.removeAllViews();
        for (PatientStore.DocRecord doc : p.docs) {
            LinearLayout card = makeCard();
            card.addView(makeDocRowView(doc));
            pfAllDocsContainer.addView(card);
        }
    }

    private View makeDocRowView(PatientStore.DocRecord doc) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setBackground(rounded(Color.parseColor("#F9FAFB"), 8, Color.parseColor("#E5E7EB"), 1));
        item.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        item.setLayoutParams(lp);

        TextView t1 = new TextView(this);
        t1.setText("📄 " + doc.type + "  · " + doc.date + " " + doc.time);
        t1.setTextSize(13);
        t1.setTypeface(Typeface.DEFAULT_BOLD);
        t1.setTextColor(Color.parseColor("#1E293B"));
        item.addView(t1);

        TextView t2 = new TextView(this);
        t2.setText(doc.text.length() > 70 ? doc.text.substring(0, 70) + "..." : doc.text);
        t2.setTextSize(12);
        t2.setTextColor(Color.parseColor("#6B7280"));
        t2.setPadding(0, dp(3), 0, 0);
        item.addView(t2);

        item.setOnClickListener(v -> showDetailDialog(doc.type + " (" + doc.date + ")", doc.text,
                "删除文书", () -> {
                    currentPatient().docs.remove(doc);
                    store.save();
                    renderPatientFolder();
                },
                "载入工作台编辑/打字", () -> {
                    editingDocId = doc.id;
                    etWorkBody.setText(doc.text);
                    switchTab(0);
                    syncAllUi();
                    Toast.makeText(this, "已载入原记录，修改后归档可选择覆盖原记录", Toast.LENGTH_SHORT).show();
                }));
        return item;
    }

    private void startWriteWithTemplate(String tplName) {
        for (int i = 0; i < store.templates.size(); i++) {
            if (store.templates.get(i).name.equals(tplName)) { activeTplIdx = i; break; }
        }
        switchTab(0);
        syncAllUi();
    }

    private void toggleDischargeCurrentPatient() {
        PatientStore.Patient p = currentPatient();
        if (p.discharged) {
            p.discharged = false;
            p.dischargeDate = "";
            store.save();
            renderPatientFolder();
            syncAllUi();
            Toast.makeText(this, "↩️ 已召回至在院管床：" + p.bed + " " + p.name, Toast.LENGTH_SHORT).show();
        } else {
            new AlertDialog.Builder(this)
                    .setTitle("确认办理出院")
                    .setMessage("将 " + p.bed + " " + p.name + " 移入「已出院」列表？（历史病历完整保留，随时可一键召回）")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("确认出院", (d, w) -> {
                        p.discharged = true;
                        p.dischargeDate = PatientStore.todayIsoDate();
                        for (int i = 0; i < store.patients.size(); i++) {
                            if (!store.patients.get(i).discharged) { activePatientIdx = i; break; }
                        }
                        store.save();
                        renderPatientFolder();
                        syncAllUi();
                        Toast.makeText(this, "🚪 已办理出院", Toast.LENGTH_SHORT).show();
                    }).show();
        }
    }

    private void showEditPatientDialog(PatientStore.Patient p) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(8), dp(18), dp(8));
        EditText etBed = makeInput("床号（转床可修改）", p.bed);
        EditText etName = makeInput("姓名", p.name);
        EditText etSex = makeInput("性别（男/女）", p.sex);
        EditText etAge = makeInput("年龄（如 45岁）", p.age);
        EditText etAdm = makeInput("住院号", p.admNo);
        EditText etDiag = makeInput("主要诊断", p.diag);
        box.addView(etBed); box.addView(etName); box.addView(etSex); box.addView(etAge); box.addView(etAdm); box.addView(etDiag);

        new AlertDialog.Builder(this)
                .setTitle("编辑患者信息")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (d, w) -> {
                    p.bed = etBed.getText().toString().trim();
                    p.name = etName.getText().toString().trim();
                    p.sex = etSex.getText().toString().trim();
                    p.age = etAge.getText().toString().trim();
                    p.admNo = etAdm.getText().toString().trim();
                    p.diag = etDiag.getText().toString().trim();
                    store.save();
                    renderPatientFolder();
                    syncAllUi();
                }).show();
    }

    private void showSwitchPatientDialog() {
        showSwitchPatientDialog(false);
    }

    private void showSwitchPatientDialog(boolean initialDischarged) {
        final boolean[] showOut = {initialDischarged};
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(8), dp(14), dp(8));

        LinearLayout seg = new LinearLayout(this);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setBackground(rounded(Color.parseColor("#EEF2F6"), 10, 0, 0));
        seg.setPadding(dp(3), dp(3), dp(3), dp(3));

        TextView tabIn = new TextView(this);
        tabIn.setGravity(Gravity.CENTER);
        tabIn.setTextSize(12);
        tabIn.setPadding(0, dp(7), 0, dp(7));
        tabIn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tabOut = new TextView(this);
        tabOut.setGravity(Gravity.CENTER);
        tabOut.setTextSize(12);
        tabOut.setPadding(0, dp(7), 0, dp(7));
        tabOut.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        seg.addView(tabIn); seg.addView(tabOut);
        root.addView(seg);

        EditText etSearch = makeInput("搜索床号 / 姓名 / 诊断...", "");
        root.addView(etSearch);

        ScrollView sv = new ScrollView(this);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(310));
        svLp.topMargin = dp(8);
        sv.setLayoutParams(svLp);
        LinearLayout listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        sv.addView(listBox);
        root.addView(sv);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("👥 管床患者管理（在院 / 已出院召回）")
                .setView(root)
                .setNegativeButton("返回", null)
                .setPositiveButton("+ 新建管床病人", (d, w) -> showAddPatientDialog())
                .create();

        Runnable[] renderHolder = new Runnable[1];
        renderHolder[0] = () -> {
            int inCnt = store.getByStatus(false).size();
            int outCnt = store.getByStatus(true).size();
            tabIn.setText("🏥 在院管床 (" + inCnt + ")");
            tabOut.setText("📦 已出院 (" + outCnt + ")");
            tabIn.setBackground(!showOut[0] ? rounded(Color.parseColor("#2563EB"), 8, 0, 0) : null);
            tabIn.setTextColor(Color.parseColor(!showOut[0] ? "#FFFFFF" : "#4B5563"));
            tabOut.setBackground(showOut[0] ? rounded(Color.parseColor("#2563EB"), 8, 0, 0) : null);
            tabOut.setTextColor(Color.parseColor(showOut[0] ? "#FFFFFF" : "#4B5563"));

            String kw = etSearch.getText().toString().trim().toLowerCase(Locale.ROOT);
            listBox.removeAllViews();
            int shown = 0;
            for (int i = 0; i < store.patients.size(); i++) {
                final int idx = i;
                PatientStore.Patient p = store.patients.get(i);
                if (p.discharged != showOut[0]) continue;
                String hay = (p.bed + " " + p.name + " " + p.diag + " " + p.admNo).toLowerCase(Locale.ROOT);
                if (!kw.isEmpty() && !hay.contains(kw)) continue;
                shown++;

                boolean active = (i == activePatientIdx);
                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackground(rounded(Color.parseColor(active ? "#EFF6FF" : "#F9FAFB"), 10,
                        Color.parseColor(active ? "#2563EB" : "#E5E7EB"), 1));
                card.setPadding(dp(12), dp(10), dp(12), dp(10));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.bottomMargin = dp(8);
                card.setLayoutParams(clp);

                LinearLayout topR = new LinearLayout(this);
                topR.setOrientation(LinearLayout.HORIZONTAL);
                topR.setGravity(Gravity.CENTER_VERTICAL);
                TextView t1 = new TextView(this);
                t1.setText((active ? "✓ " : "") + p.displayLabel() + " (" + p.docs.size() + "份)");
                t1.setTextSize(14);
                t1.setTypeface(Typeface.DEFAULT_BOLD);
                t1.setTextColor(Color.parseColor(active ? "#1D4ED8" : "#111827"));
                t1.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                topR.addView(t1);

                Button actBtn = makeMiniBtn(p.discharged ? "↩️ 召回" : "出院",
                        p.discharged ? "#10B981" : "#FEF2F2", p.discharged ? "#FFFFFF" : "#DC2626");
                actBtn.setOnClickListener(v -> {
                    if (p.discharged) {
                        p.discharged = false;
                        p.dischargeDate = "";
                        activePatientIdx = idx;
                        store.save();
                        renderPatientFolder();
                        syncAllUi();
                        dialog.dismiss();
                        Toast.makeText(this, "↩️ 已召回至在院：" + p.bed + " " + p.name, Toast.LENGTH_SHORT).show();
                    } else {
                        p.discharged = true;
                        p.dischargeDate = PatientStore.todayIsoDate();
                        for (int k = 0; k < store.patients.size(); k++) {
                            if (!store.patients.get(k).discharged) { activePatientIdx = k; break; }
                        }
                        store.save();
                        renderPatientFolder();
                        syncAllUi();
                        renderHolder[0].run();
                        Toast.makeText(this, "🚪 已办理出院", Toast.LENGTH_SHORT).show();
                    }
                });
                topR.addView(actBtn);
                card.addView(topR);

                TextView t2 = new TextView(this);
                t2.setText("诊断：" + p.diag + (p.discharged ? " · 出院 " + p.dischargeDate : ""));
                t2.setTextSize(12);
                t2.setTextColor(Color.parseColor("#6B7280"));
                t2.setPadding(0, dp(4), 0, 0);
                card.addView(t2);

                card.setOnClickListener(v -> {
                    activePatientIdx = idx;
                    renderPatientFolder();
                    syncAllUi();
                    if (tabPages[1].getVisibility() == View.VISIBLE) {
                        tvTopTitle.setText(p.bed + " " + p.name + " · 病历夹");
                    }
                    dialog.dismiss();
                });
                listBox.addView(card);
            }
            if (shown == 0) {
                TextView empty = new TextView(this);
                empty.setText(showOut[0] ? "暂无已出院患者" : "暂无在院管床患者");
                empty.setGravity(Gravity.CENTER);
                empty.setTextColor(Color.parseColor("#9CA3AF"));
                empty.setPadding(0, dp(28), 0, dp(28));
                listBox.addView(empty);
            }
        };

        tabIn.setOnClickListener(v -> { showOut[0] = false; renderHolder[0].run(); });
        tabOut.setOnClickListener(v -> { showOut[0] = true; renderHolder[0].run(); });
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { renderHolder[0].run(); }
        });
        renderHolder[0].run();
        dialog.show();
    }

    private void showAddPatientDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(8), dp(18), dp(8));
        EditText etBed = makeInput("床号（如 18床）", "");
        EditText etName = makeInput("姓名（可填代号）", "");
        EditText etAdm = makeInput("住院号（选填）", "");
        EditText etDiag = makeInput("主要诊断", "");
        box.addView(etBed); box.addView(etName); box.addView(etAdm); box.addView(etDiag);

        new AlertDialog.Builder(this)
                .setTitle("新增管床病人")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (d, w) -> {
                    PatientStore.Patient p = new PatientStore.Patient();
                    p.id = "p_" + System.currentTimeMillis();
                    p.bed = etBed.getText().toString().trim();
                    p.name = etName.getText().toString().trim();
                    p.admNo = etAdm.getText().toString().trim();
                    p.diag = etDiag.getText().toString().trim();
                    if (p.bed.isEmpty()) p.bed = "新床";
                    if (p.name.isEmpty()) p.name = "患者";
                    if (p.diag.isEmpty()) p.diag = "待诊";
                    store.patients.add(0, p);
                    activePatientIdx = 0;
                    store.save();
                    renderPatientFolder();
                    syncAllUi();
                })
                .show();
    }

    // ==================== TAB 2: Offline Drug DB ====================
    private View buildDrugTab() {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setPadding(dp(12), dp(4), dp(12), dp(12));

        LinearLayout searchCard = makeCard();
        etDrugSearch = makeInput("离线搜索 19,900 种药品（中文名 / 拼音 / 适应证）...", "");
        etDrugSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { renderDrugList(s.toString()); }
        });
        searchCard.addView(etDrugSearch);

        tvDrugStat = new TextView(this);
        tvDrugStat.setText("正在加载离线药品索引...");
        tvDrugStat.setTextSize(11);
        tvDrugStat.setTextColor(Color.parseColor("#6B7280"));
        tvDrugStat.setPadding(0, dp(6), 0, 0);
        searchCard.addView(tvDrugStat);
        outer.addView(searchCard);

        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        drugListContainer = new LinearLayout(this);
        drugListContainer.setOrientation(LinearLayout.VERTICAL);
        sv.addView(drugListContainer);
        outer.addView(sv);
        return outer;
    }

    private void renderDrugList(String query) {
        drugListContainer.removeAllViews();
        for (OfflineDataRepo.DrugSummary dr : repo.searchDrugs(query, 35)) {
            LinearLayout card = makeCard();
            TextView t1 = new TextView(this);
            t1.setText(dr.name + (dr.type.isEmpty() ? "" : "  [" + dr.type + "]"));
            t1.setTextSize(14);
            t1.setTypeface(Typeface.DEFAULT_BOLD);
            t1.setTextColor(Color.parseColor("#111827"));
            card.addView(t1);

            TextView t2 = new TextView(this);
            t2.setText(dr.brief.isEmpty() ? "点击查看完整说明书" : dr.brief);
            t2.setTextSize(12);
            t2.setTextColor(Color.parseColor("#6B7280"));
            t2.setPadding(0, dp(4), 0, 0);
            card.addView(t2);

            card.setOnClickListener(v -> new Thread(() -> {
                OfflineDataRepo.DrugDetail detail = repo.loadDrugDetail(dr);
                mainHandler.post(() -> showDetailDialog(
                        detail.name + (detail.type.isEmpty() ? "" : "（" + detail.type + "）"),
                        detail.fullText,
                        "复制用法", () -> {
                            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("drug", detail.dosageText));
                            Toast.makeText(this, "已复制用法用量", Toast.LENGTH_SHORT).show();
                        },
                        "送入工作台正文", () -> {
                            String cur = etWorkBody.getText().toString();
                            etWorkBody.setText((cur.isEmpty() ? "" : cur + "\n") + detail.dosageText);
                            switchTab(0);
                            syncAllUi();
                        }));
            }).start());
            drugListContainer.addView(card);
        }
    }

    // ==================== TAB 3: Settings (BLE + Custom Templates + AI/OCR) ====================
    private View buildSettingsTab() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), dp(4), dp(12), dp(20));
        sv.addView(col);

        // 1. BLE Device Management
        LinearLayout bleCard = makeCard();
        LinearLayout bleHead = new LinearLayout(this);
        bleHead.setOrientation(LinearLayout.HORIZONTAL);
        bleHead.setGravity(Gravity.CENTER_VERTICAL);
        TextView bt = new TextView(this);
        bt.setText("⌨️ 蓝牙打字机设备（ESP32-S3）");
        bt.setTextSize(14);
        bt.setTypeface(Typeface.DEFAULT_BOLD);
        bt.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bleHead.addView(bt);

        btnSetConn = makeMiniBtn("连接设备", "#10B981", "#FFFFFF");
        btnSetConn.setOnClickListener(v -> {
            if (connected) { disconnectBle(); syncAllUi(); }
            else startConnectFlow();
        });
        bleHead.addView(btnSetConn);
        bleCard.addView(bleHead);

        tvSetBleSub = new TextView(this);
        tvSetBleSub.setTextSize(12);
        tvSetBleSub.setTextColor(Color.parseColor("#6B7280"));
        tvSetBleSub.setPadding(0, dp(4), 0, dp(6));
        bleCard.addView(tvSetBleSub);

        LinearLayout badges = new LinearLayout(this);
        badges.setOrientation(LinearLayout.HORIZONTAL);
        tvUsbBadge = makeSmallPill("USB键盘: 待检测", "#ECFDF5", "#059669");
        tvNumBadge = makeSmallPill("NumLock: 待检测", "#ECFDF5", "#059669");
        addWithMargin(badges, tvUsbBadge, dp(8));
        badges.addView(tvNumBadge);
        bleCard.addView(badges);

        LinearLayout spdRow = new LinearLayout(this);
        spdRow.setOrientation(LinearLayout.HORIZONTAL);
        spdRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.topMargin = dp(10);
        spdRow.setLayoutParams(srLp);
        TextView sl = new TextView(this);
        sl.setText("打字速度：");
        sl.setTextSize(12);
        sl.setTextColor(Color.parseColor("#4B5563"));
        spdRow.addView(sl);
        String[] spdNames = {"极速", "标准(推荐)", "稳妥"};
        for (int i = 0; i < 3; i++) {
            final int lvl = i + 1;
            TextView p = makeSmallPill(spdNames[i], "#F3F4F6", "#4B5563");
            p.setOnClickListener(v -> { speedLevel = lvl; syncAllUi(); });
            spdPills[i] = p;
            addWithMargin(spdRow, p, dp(6));
        }
        bleCard.addView(spdRow);

        LinearLayout nameRow = new LinearLayout(this);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams nrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nrLp.topMargin = dp(8);
        nameRow.setLayoutParams(nrLp);

        etSetLcdName = makeInput("屏幕英文/数字名字 (最多12位)", "DEEPSEEK");
        etSetLcdName.setFilters(new InputFilter[]{
                new InputFilter.LengthFilter(12),
                (src, st, en, dst, ds, de) -> {
                    StringBuilder sb = new StringBuilder();
                    for (int i = st; i < en; i++) {
                        char c = Character.toUpperCase(src.charAt(i));
                        if ((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == ' ' || c == '-' || c == '_' || c == '.')
                            sb.append(c);
                    }
                    return sb.toString();
                }
        });
        LinearLayout.LayoutParams niLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        niLp.rightMargin = dp(8);
        etSetLcdName.setLayoutParams(niLp);
        nameRow.addView(etSetLcdName);

        btnSetLcdName = makeMiniBtn("改屏幕名", "#2563EB", "#FFFFFF");
        btnSetLcdName.setOnClickListener(v -> sendCustomName());
        nameRow.addView(btnSetLcdName);
        bleCard.addView(nameRow);
        col.addView(bleCard);

        // 2. Custom Templates & Built-in KB
        LinearLayout tplCard = makeCard();
        LinearLayout tplHead = new LinearLayout(this);
        tplHead.setOrientation(LinearLayout.HORIZONTAL);
        tplHead.setGravity(Gravity.CENTER_VERTICAL);
        TextView tt = new TextView(this);
        tt.setText("📝 自定义病历模板（AI 按此格式生成）");
        tt.setTextSize(13);
        tt.setTypeface(Typeface.DEFAULT_BOLD);
        tt.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tplHead.addView(tt);

        Button btnAddTpl = makeMiniBtn("+ 新建模板", "#2563EB", "#FFFFFF");
        btnAddTpl.setOnClickListener(v -> showAddTemplateDialog());
        tplHead.addView(btnAddTpl);
        tplCard.addView(tplHead);

        tplListContainer = new LinearLayout(this);
        tplListContainer.setOrientation(LinearLayout.VERTICAL);
        tplListContainer.setPadding(0, dp(6), 0, dp(6));
        tplCard.addView(tplListContainer);

        LinearLayout refBtns = new LinearLayout(this);
        refBtns.setOrientation(LinearLayout.HORIZONTAL);
        Button bFw = makeMiniBtn("📚 浏览内置范文", "#F3F4F6", "#374151");
        LinearLayout.LayoutParams fwLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        fwLp.rightMargin = dp(8);
        bFw.setLayoutParams(fwLp);
        bFw.setOnClickListener(v -> showBuiltinFanwenBrowser());

        Button bDis = makeMiniBtn("🩺 1,113 病种速查", "#F3F4F6", "#374151");
        bDis.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bDis.setOnClickListener(v -> showBuiltinDiseaseSearch());
        refBtns.addView(bFw);
        refBtns.addView(bDis);
        tplCard.addView(refBtns);
        col.addView(tplCard);

        // 3. AI & Vision OCR API Config
        LinearLayout aiCard = makeCard();
        LinearLayout aiHead = new LinearLayout(this);
        aiHead.setOrientation(LinearLayout.HORIZONTAL);
        aiHead.setGravity(Gravity.CENTER_VERTICAL);
        TextView at = new TextView(this);
        at.setText("🤖 AI 病历与视觉 OCR 接口设置");
        at.setTextSize(14);
        at.setTypeface(Typeface.DEFAULT_BOLD);
        at.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        aiHead.addView(at);

        TextView btnKeyPortal = new TextView(this);
        btnKeyPortal.setText("🌐 获取 Key ↗");
        btnKeyPortal.setTextSize(12);
        btnKeyPortal.setTypeface(Typeface.DEFAULT_BOLD);
        btnKeyPortal.setTextColor(Color.parseColor("#2563EB"));
        aiHead.addView(btnKeyPortal);
        aiCard.addView(aiHead);

        Spinner sp = new Spinner(this);
        String[] pNames = {
                "智谱 BigModel（免费首选 · glm-4-flash + 4v OCR）",
                "火山引擎 · 豆包（每模型 50 万免费额度）",
                "阿里云百炼 · 通义千问（新人 100 万免费）",
                "DeepSeek 官方（高性价比病历书写）",
                "自定义 OpenAI 兼容接口"
        };
        String[] pUrls = {
                "https://open.bigmodel.cn/api/paas/v4",
                "https://ark.cn-beijing.volces.com/api/v3",
                "https://dashscope.aliyuncs.com/compatible-mode/v1",
                "https://api.deepseek.com/v1",
                ""
        };
        String[] pText = {
                "glm-4-flash",
                "doubao-seed-1-6-lite",
                "qwen-plus",
                "deepseek-chat",
                ""
        };
        String[] pVis = {
                "glm-4v-flash",
                "doubao-seed-1-6-vision",
                "qwen-vl-plus",
                "deepseek-chat",
                ""
        };
        String[] pPortals = {
                "https://open.bigmodel.cn/usercenter/apikeys",
                "https://console.volcengine.com/ark/region:ark+cn-beijing/apiKey",
                "https://bailian.console.aliyun.com/?apiKey=1",
                "https://platform.deepseek.com/api_keys",
                ""
        };
        String[] pHints = {
                "文本 + 视觉 OCR 双免费，一把 Key 全包！控制台：open.bigmodel.cn",
                "火山方舟每款模型送 50 万免费 Token；模型栏可填官方模型 ID 或你的接入点 ep-xxx。",
                "阿里云百炼新人送 100 万 Token 免费额度，一把 Key 同时支持文本与 Qwen-VL 识图。",
                "DeepSeek 病历推理质量极高，按量极低价（夜间闲时半价）。",
                "支持任意 OpenAI 兼容接口（如硅基流动、OneAPI 等）。"
        };

        sp.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, pNames));
        int savedIdx = prefs.getInt("ai_provider_idx", 0);
        if (savedIdx < 0 || savedIdx >= pNames.length) savedIdx = 0;
        sp.setSelection(savedIdx);
        aiCard.addView(sp);

        TextView tvApiHint = new TextView(this);
        tvApiHint.setText(pHints[savedIdx]);
        tvApiHint.setTextSize(11);
        tvApiHint.setTextColor(Color.parseColor("#1D4ED8"));
        tvApiHint.setBackground(rounded(Color.parseColor("#EFF6FF"), 8, 0, 0));
        tvApiHint.setPadding(dp(9), dp(7), dp(9), dp(7));
        LinearLayout.LayoutParams ahLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ahLp.topMargin = dp(4);
        tvApiHint.setLayoutParams(ahLp);
        aiCard.addView(tvApiHint);

        etCfgBaseUrl = makeInput("API Base URL", prefs.getString("ai_url", pUrls[0]));
        etCfgTextModel = makeInput("病历生成模型名（如 glm-4-flash / ep-xxx）", prefs.getString("ai_model", pText[0]));
        etCfgVisionModel = makeInput("拍检验单 OCR 视觉模型名", prefs.getString("ai_vision_model", pVis[0]));
        aiCard.addView(etCfgBaseUrl);
        aiCard.addView(etCfgTextModel);
        aiCard.addView(etCfgVisionModel);

        LinearLayout keyRow = new LinearLayout(this);
        keyRow.setOrientation(LinearLayout.HORIZONTAL);
        keyRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams krLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        krLp.topMargin = dp(6);
        keyRow.setLayoutParams(krLp);

        etCfgApiKey = makeInput("粘贴 API Key（仅保存在手机本地）", prefs.getString("ai_key", ""));
        etCfgApiKey.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout.LayoutParams akLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        akLp.rightMargin = dp(6);
        etCfgApiKey.setLayoutParams(akLp);
        keyRow.addView(etCfgApiKey);

        Button btnPasteKey = makeMiniBtn("📋 粘贴", "#E5E7EB", "#374151");
        btnPasteKey.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence txt = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
                if (txt != null) {
                    etCfgApiKey.setText(txt.toString().trim());
                    Toast.makeText(this, "已粘贴 API Key", Toast.LENGTH_SHORT).show();
                    return;
                }
            }
            Toast.makeText(this, "剪贴板为空", Toast.LENGTH_SHORT).show();
        });
        keyRow.addView(btnPasteKey);
        aiCard.addView(keyRow);

        btnKeyPortal.setOnClickListener(v -> {
            int pos = sp.getSelectedItemPosition();
            String portal = (pos >= 0 && pos < pPortals.length) ? pPortals[pos] : "";
            if (portal.isEmpty()) {
                Toast.makeText(this, "自定义接口请前往对应服务商控制台获取 Key", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(portal)));
            } catch (Exception e) {
                Toast.makeText(this, "网址：" + portal, Toast.LENGTH_LONG).show();
            }
        });

        final boolean[] first = {true};
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                tvApiHint.setText(pHints[pos]);
                if (first[0]) { first[0] = false; return; }
                if (!pUrls[pos].isEmpty()) etCfgBaseUrl.setText(pUrls[pos]);
                if (!pText[pos].isEmpty()) etCfgTextModel.setText(pText[pos]);
                if (!pVis[pos].isEmpty()) etCfgVisionModel.setText(pVis[pos]);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        Button btnSaveAi = new Button(this);
        btnSaveAi.setText("保存 AI 与 OCR 配置");
        btnSaveAi.setAllCaps(false);
        btnSaveAi.setTextColor(Color.WHITE);
        btnSaveAi.setBackground(rounded(Color.parseColor("#0F172A"), 10, 0, 0));
        LinearLayout.LayoutParams saLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        saLp.topMargin = dp(8);
        btnSaveAi.setLayoutParams(saLp);
        btnSaveAi.setOnClickListener(v -> {
            prefs.edit()
                    .putInt("ai_provider_idx", sp.getSelectedItemPosition())
                    .putString("ai_url", etCfgBaseUrl.getText().toString().trim())
                    .putString("ai_model", etCfgTextModel.getText().toString().trim())
                    .putString("ai_vision_model", etCfgVisionModel.getText().toString().trim())
                    .putString("ai_key", etCfgApiKey.getText().toString().trim())
                    .apply();
            Toast.makeText(this, "接口配置已保存（" + etCfgTextModel.getText().toString().trim() + "）", Toast.LENGTH_SHORT).show();
        });
        aiCard.addView(btnSaveAi);
        col.addView(aiCard);

        return sv;
    }

    private void renderTemplateList() {
        tplListContainer.removeAllViews();
        for (int i = 0; i < store.templates.size(); i++) {
            final int idx = i;
            PatientStore.CustomTemplate t = store.templates.get(i);
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            boolean active = (i == activeTplIdx);
            item.setBackground(rounded(Color.parseColor(active ? "#EFF6FF" : "#F9FAFB"), 8,
                    Color.parseColor(active ? "#3B82F6" : "#E5E7EB"), 1));
            item.setPadding(dp(10), dp(8), dp(10), dp(8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(5);
            item.setLayoutParams(lp);

            TextView t1 = new TextView(this);
            t1.setText((active ? "✓ " : "") + t.name);
            t1.setTextSize(13);
            t1.setTypeface(Typeface.DEFAULT_BOLD);
            t1.setTextColor(Color.parseColor(active ? "#1D4ED8" : "#111827"));
            item.addView(t1);

            TextView t2 = new TextView(this);
            t2.setText(t.format.replace("\n", " · "));
            t2.setTextSize(11);
            t2.setTextColor(Color.parseColor("#6B7280"));
            item.addView(t2);

            item.setOnClickListener(v -> {
                activeTplIdx = idx;
                renderTemplateList();
                syncAllUi();
                Toast.makeText(this, "已选用模板：" + t.name, Toast.LENGTH_SHORT).show();
            });
            tplListContainer.addView(item);
        }
    }

    private void showAddTemplateDialog() {
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        sv.addView(box);

        // AI / Photo template extraction helper block
        LinearLayout aiBox = new LinearLayout(this);
        aiBox.setOrientation(LinearLayout.VERTICAL);
        aiBox.setBackground(rounded(Color.parseColor("#EFF6FF"), 10, Color.parseColor("#BFDBFE"), 1));
        aiBox.setPadding(dp(10), dp(10), dp(10), dp(10));

        TextView aiTitle = new TextView(this);
        aiTitle.setText("✨ AI 识别文字 / 拍照辅助提取模板");
        aiTitle.setTextSize(13);
        aiTitle.setTypeface(Typeface.DEFAULT_BOLD);
        aiTitle.setTextColor(Color.parseColor("#1D4ED8"));
        aiBox.addView(aiTitle);

        EditText etSample = new EditText(this);
        etSample.setHint("粘贴一份旧病历或空白表文字，点击下方按钮自动提取标题...");
        etSample.setMinLines(3);
        etSample.setTextSize(12);
        etSample.setBackground(rounded(Color.WHITE, 8, Color.parseColor("#CBD5E1"), 1));
        etSample.setPadding(dp(8), dp(6), dp(8), dp(6));
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        spLp.topMargin = dp(6);
        etSample.setLayoutParams(spLp);
        aiBox.addView(etSample);

        LinearLayout aiBtns = new LinearLayout(this);
        aiBtns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        abLp.topMargin = dp(6);
        aiBtns.setLayoutParams(abLp);

        Button btnPhotoTpl = makeMiniBtn("📷 拍照/选图提取", "#FFFFFF", "#2563EB");
        LinearLayout.LayoutParams ptLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ptLp.rightMargin = dp(6);
        btnPhotoTpl.setLayoutParams(ptLp);

        Button btnTextTpl = makeMiniBtn("✨ AI 提取文字结构", "#2563EB", "#FFFFFF");
        btnTextTpl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        aiBtns.addView(btnPhotoTpl);
        aiBtns.addView(btnTextTpl);
        aiBox.addView(aiBtns);
        box.addView(aiBox);

        EditText etName = makeInput("模板名称（如 手术记录 / 会诊记录）", "");
        EditText etFmt = new EditText(this);
        etFmt.setHint("模板段落标题（每行一项），如：\n【会诊目的】\n【病史摘要】\n【会诊意见】");
        etFmt.setMinLines(5);
        etFmt.setTextSize(13);
        etFmt.setBackground(rounded(Color.parseColor("#F9FAFB"), 8, Color.parseColor("#D1D5DB"), 1));
        etFmt.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = dp(8);
        etFmt.setLayoutParams(fLp);
        box.addView(etName);
        box.addView(etFmt);

        pendingTplFmtInput = etFmt;

        btnPhotoTpl.setOnClickListener(v -> {
            String[] opts = {"📷 拍照识别空白病历表", "🖼️ 从相册选图识别"};
            new AlertDialog.Builder(this)
                    .setTitle("选择模板图片来源")
                    .setItems(opts, (d, which) -> {
                        if (which == 0) {
                            try { startActivityForResult(new Intent(MediaStore.ACTION_IMAGE_CAPTURE), REQ_TPL_CAMERA); }
                            catch (Exception e) { Toast.makeText(this, "无法打开相机", Toast.LENGTH_SHORT).show(); }
                        } else {
                            Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                            pick.setType("image/*");
                            startActivityForResult(Intent.createChooser(pick, "选择模板图片"), REQ_TPL_GALLERY);
                        }
                    }).show();
        });

        btnTextTpl.setOnClickListener(v -> {
            String sample = etSample.getText().toString().trim();
            if (sample.isEmpty()) { Toast.makeText(this, "请先粘贴范文文字", Toast.LENGTH_SHORT).show(); return; }
            String baseUrl = prefs.getString("ai_url", "https://open.bigmodel.cn/api/paas/v4");
            String model = prefs.getString("ai_model", "glm-4-flash");
            String apiKey = prefs.getString("ai_key", "");
            Toast.makeText(this, "✨ AI 正在提取模板结构...", Toast.LENGTH_SHORT).show();
            AiMedicalClient.extractTemplateFromText(baseUrl, model, apiKey, sample, new AiMedicalClient.OcrCallback() {
                @Override public void onSuccess(String extractedText) {
                    mainHandler.post(() -> {
                        etFmt.setText(extractedText);
                        Toast.makeText(MainActivity.this, "已提取模板段落，可微调后保存", Toast.LENGTH_SHORT).show();
                    });
                }
                @Override public void onError(String message) {
                    mainHandler.post(() -> Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show());
                }
            });
        });

        new AlertDialog.Builder(this)
                .setTitle("新建自定义病历模板")
                .setView(sv)
                .setNegativeButton("取消", (d, w) -> pendingTplFmtInput = null)
                .setPositiveButton("保存并选用", (d, w) -> {
                    pendingTplFmtInput = null;
                    String n = etName.getText().toString().trim();
                    String f = etFmt.getText().toString().trim();
                    if (n.isEmpty() || f.isEmpty()) return;
                    store.templates.add(new PatientStore.CustomTemplate(n, f));
                    activeTplIdx = store.templates.size() - 1;
                    store.save();
                    renderTemplateList();
                    syncAllUi();
                })
                .show();
    }

    private void showBuiltinFanwenBrowser() {
        List<String> cats = repo.getTemplateCategories();
        if (cats.isEmpty()) { Toast.makeText(this, "范文加载中...", Toast.LENGTH_SHORT).show(); return; }
        String[] arr = cats.toArray(new String[0]);
        new AlertDialog.Builder(this)
                .setTitle("选择内置病历范文分类")
                .setItems(arr, (d, which) -> {
                    List<OfflineDataRepo.TemplateItem> list = repo.getTemplates(arr[which]);
                    if (list.isEmpty()) return;
                    OfflineDataRepo.TemplateItem first = list.get(0);
                    showDetailDialog(first.title, first.text, "关闭", () -> {}, "载入工作台", () -> {
                        etWorkBody.setText(first.text);
                        switchTab(0);
                        syncAllUi();
                    });
                }).show();
    }

    private void showBuiltinDiseaseSearch() {
        EditText et = makeInput("输入西医/中医病名关键词（如 肺炎、冠心病）", "");
        new AlertDialog.Builder(this)
                .setTitle("搜索 1,113 种中西医临床参考")
                .setView(et)
                .setNegativeButton("取消", null)
                .setPositiveButton("搜索", (d, w) -> {
                    List<OfflineDataRepo.DiseaseItem> res = repo.searchDiseases(et.getText().toString(), 20);
                    if (res.isEmpty()) { Toast.makeText(this, "未找到匹配病种", Toast.LENGTH_SHORT).show(); return; }
                    String[] names = new String[res.size()];
                    for (int i = 0; i < res.size(); i++) names[i] = res.get(i).westernName + " [" + res.get(i).department + "]";
                    new AlertDialog.Builder(this)
                            .setTitle("匹配结果")
                            .setItems(names, (d2, idx) -> {
                                OfflineDataRepo.DiseaseItem item = res.get(idx);
                                showDetailDialog(item.westernName, item.detailText, "关闭", () -> {}, "带入工作台要点", () -> {
                                    etWorkNotes.append("\n" + item.detailText);
                                    switchTab(0);
                                });
                            }).show();
                }).show();
    }

    private void showDetailDialog(String title, String body, String btn1, Runnable r1, String btn2, Runnable r2) {
        ScrollView sv = new ScrollView(this);
        TextView tv = new TextView(this);
        tv.setText(body);
        tv.setTextSize(13);
        tv.setTextColor(Color.parseColor("#1F2937"));
        tv.setPadding(dp(18), dp(12), dp(18), dp(12));
        tv.setTextIsSelectable(true);
        sv.addView(tv);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(sv)
                .setNegativeButton(btn1, (d, w) -> r1.run())
                .setPositiveButton(btn2, (d, w) -> r2.run())
                .show();
    }

    // ==================== Sync UI & BLE ====================
    private void syncAllUi() {
        mainHandler.post(() -> {
            PatientStore.Patient p = currentPatient();
            PatientStore.CustomTemplate tpl = currentTemplate();

            tvWorkPatientPill.setText("👤 " + p.bed + " " + p.name);
            tvWorkTplPill.setText("📄 " + tpl.name + " ▾");
            if (!aiBusy) btnAiGen.setText("✨ AI " + activeGenMode + "《" + tpl.name + "》");
            tvVoiceCountPill.setText("🎙️ 口述 " + voiceSnippets.size() + " ▾");
            tvOcrCountPill.setText("🧪 检验检查 " + ocrSnippets.size() + " ▾");

            int bytes = etWorkBody.getText().toString().getBytes(StandardCharsets.UTF_8).length;
            tvSendBytes.setText(bytes + " / 32768 B");
            String[] sn = {"", "极速", "标准", "稳妥"};
            tvSendMetaLeft.setText("⌨️ 模式：GBK 中文 · " + sn[speedLevel] + "速度");

            for (int i = 0; i < 3; i++) {
                boolean act = (i + 1) == speedLevel;
                spdPills[i].setBackground(rounded(Color.parseColor(act ? "#DBEAFE" : "#F3F4F6"), 14, 0, 0));
                spdPills[i].setTextColor(Color.parseColor(act ? "#1D4ED8" : "#4B5563"));
            }

            tvWorkBlePill.setText(connected ? "● BLE-Typer-S3 已连" : (scanning ? "● 正在搜索..." : "● 设备未连接·去绑定"));
            tvWorkBlePill.setBackground(rounded(Color.parseColor(connected ? "#DCFCE7" : "#FEE2E2"), 16, 0, 0));
            tvWorkBlePill.setTextColor(Color.parseColor(connected ? "#15803D" : "#DC2626"));

            btnSetConn.setText(connected ? "断开设备" : (scanning ? "搜索中..." : "连接设备"));
            btnSetConn.setBackground(rounded(Color.parseColor(connected ? "#E5E7EB" : "#10B981"), 8, 0, 0));
            btnSetConn.setTextColor(Color.parseColor(connected ? "#374151" : "#FFFFFF"));
            tvSetBleSub.setText(connected ? "已连接 BLE-Typer-S3 · 单包 " + chunkPayloadSize + "B" : "未连接 · 点击右上角搜索 BLE-Typer-S3");

            btnSetLcdName.setEnabled(connected && !sending && !typing);

            if (sending || typing) {
                btnBigSend.setText("⏹ 正在打字中 · 点击紧急停止");
                btnBigSend.setBackground(rounded(Color.parseColor("#EF4444"), 24, 0, 0));
                sendProgressBar.setVisibility(View.VISIBLE);
            } else if (!connected) {
                btnBigSend.setText("➤ 设备未连接 · 去绑定");
                btnBigSend.setBackground(rounded(Color.parseColor("#10B981"), 24, 0, 0));
                sendProgressBar.setVisibility(View.GONE);
            } else {
                btnBigSend.setText("➤ 一键蓝牙发送到电脑打字");
                btnBigSend.setBackground(rounded(Color.parseColor("#10B981"), 24, 0, 0));
                sendProgressBar.setVisibility(View.GONE);
            }
        });
    }

    private void onBigSendClicked() {
        if (sending || typing || countdownActive) {
            countdownActive = false;
            sendStopCommand();
            return;
        }
        if (!connected) { switchTab(3); Toast.makeText(this, "请先在「设置」中连接蓝牙打字机", Toast.LENGTH_SHORT).show(); return; }
        sendTextWithGuardAndCountdown(etWorkBody.getText().toString());
    }

    private void sendTextWithGuardAndCountdown(String content) {
        if (!connected) { switchTab(3); Toast.makeText(this, "请先在「设置」中连接蓝牙打字机", Toast.LENGTH_SHORT).show(); return; }
        if (content == null || content.trim().isEmpty()) { Toast.makeText(this, "待发送内容为空", Toast.LENGTH_SHORT).show(); return; }
        if (content.contains("待补充") || content.contains("XXX")) {
            new AlertDialog.Builder(this)
                    .setTitle("⚠️ 质控防呆提醒")
                    .setMessage("检测到文本中仍包含「待补充」或「XXX」占位符，确定直接敲入电脑病历框吗？")
                    .setNegativeButton("先去修改", null)
                    .setPositiveButton("仍然发送", (d, w) -> dispatchWithOptionalCountdown(content))
                    .show();
        } else {
            dispatchWithOptionalCountdown(content);
        }
    }

    private void dispatchWithOptionalCountdown(String content) {
        if (!delay3sEnabled) {
            startSendText(content);
            return;
        }
        countdownActive = true;
        Toast.makeText(this, "⏱️ 3 秒后开始打字，请将鼠标点进电脑输入框...", Toast.LENGTH_SHORT).show();
        mainHandler.post(() -> {
            btnBigSend.setText("⏱️ 3 秒后开始 · 点击取消");
            btnBigSend.setBackground(rounded(Color.parseColor("#F59E0B"), 24, 0, 0));
        });
        mainHandler.postDelayed(() -> {
            if (!countdownActive) return;
            btnBigSend.setText("⏱️ 2 秒后开始 · 点击取消");
        }, 1000);
        mainHandler.postDelayed(() -> {
            if (!countdownActive) return;
            btnBigSend.setText("⏱️ 1 秒后开始 · 点击取消");
        }, 2000);
        mainHandler.postDelayed(() -> {
            if (!countdownActive) return;
            countdownActive = false;
            startSendText(content);
        }, 3000);
    }

    private boolean ensurePermissions() {
        List<String> needed = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED)
                needed.add(Manifest.permission.BLUETOOTH_SCAN);
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)
                needed.add(Manifest.permission.BLUETOOTH_CONNECT);
        } else if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (!needed.isEmpty()) {
            requestPermissions(needed.toArray(new String[0]), REQ_BLE_PERMS);
            return false;
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQ_BLE_PERMS) {
            boolean ok = true;
            for (int r : grantResults) if (r != PackageManager.PERMISSION_GRANTED) ok = false;
            if (ok) startConnectFlow();
            else Toast.makeText(this, "需要蓝牙权限才能连接开发板", Toast.LENGTH_LONG).show();
        }
    }

    private void startConnectFlow() {
        if (scanning || connected) return;
        if (btAdapter == null || !btAdapter.isEnabled()) {
            Toast.makeText(this, "请先开启手机蓝牙", Toast.LENGTH_LONG).show();
            return;
        }
        if (!ensurePermissions()) return;
        scanner = btAdapter.getBluetoothLeScanner();
        if (scanner == null) return;
        scanning = true;
        syncAllUi();
        scanner.startScan(scanCallback);
        mainHandler.postDelayed(() -> {
            if (scanning) {
                stopScan();
                Toast.makeText(this, "未找到 BLE-Typer-S3，请确认开发板已通电", Toast.LENGTH_SHORT).show();
                syncAllUi();
            }
        }, 10000);
    }

    private void stopScan() {
        if (scanning && scanner != null) {
            try { scanner.stopScan(scanCallback); } catch (SecurityException ignored) {}
        }
        scanning = false;
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            BluetoothDevice dev = result.getDevice();
            String name = null;
            try { name = dev.getName(); } catch (SecurityException ignored) {}
            if (name == null && result.getScanRecord() != null) name = result.getScanRecord().getDeviceName();
            if (name != null && name.contains(TARGET_NAME)) {
                stopScan();
                connectToDevice(dev);
            }
        }
    };

    private void connectToDevice(BluetoothDevice device) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                gatt = device.connectGatt(this, false, gattCallback, BluetoothDevice.TRANSPORT_LE);
            else gatt = device.connectGatt(this, false, gattCallback);
        } catch (SecurityException ignored) {}
    }

    private void disconnectBle() {
        connected = false; sending = false; typing = false;
        rxChar = null; txChar = null;
        if (gatt != null) {
            try { gatt.disconnect(); gatt.close(); } catch (SecurityException ignored) {}
            gatt = null;
        }
    }

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                try { g.requestMtu(240); } catch (SecurityException ignored) {}
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                disconnectBle();
                syncAllUi();
            }
        }
        @Override public void onMtuChanged(BluetoothGatt g, int mtu, int status) {
            chunkPayloadSize = Math.max(18, Math.min(180, mtu - 5));
            try { g.discoverServices(); } catch (SecurityException ignored) {}
        }
        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS) return;
            BluetoothGattService srv = g.getService(SERVICE_UUID);
            if (srv == null) return;
            rxChar = srv.getCharacteristic(RX_CHAR_UUID);
            txChar = srv.getCharacteristic(TX_CHAR_UUID);
            if (rxChar == null || txChar == null) return;
            try {
                g.setCharacteristicNotification(txChar, true);
                BluetoothGattDescriptor cccd = txChar.getDescriptor(CCCD_UUID);
                if (cccd != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                        g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    else { cccd.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE); g.writeDescriptor(cccd); }
                }
            } catch (SecurityException ignored) {}
            connected = true;
            syncAllUi();
            mainHandler.postDelayed(() -> new Thread(() -> writePacketSync(new byte[]{CMD_STATUS})).start(), 250);
        }
        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            CountDownLatch l = writeLatch; if (l != null) l.countDown();
        }
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            byte[] v = c.getValue(); if (v != null) handleNotifyBytes(v);
        }
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
            if (value != null) handleNotifyBytes(value);
        }
    };

    private boolean writePacketSync(byte[] data) {
        if (!connected || gatt == null || rxChar == null) return false;
        writeLatch = new CountDownLatch(1);
        boolean ok;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ok = gatt.writeCharacteristic(rxChar, data, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
                        == android.bluetooth.BluetoothStatusCodes.SUCCESS;
            } else {
                rxChar.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
                rxChar.setValue(data);
                ok = gatt.writeCharacteristic(rxChar);
            }
        } catch (SecurityException e) { return false; }
        if (!ok) return false;
        try { writeLatch.await(1500, TimeUnit.MILLISECONDS); } catch (InterruptedException ignored) {}
        return true;
    }

    private void sendCustomName() {
        String name = etSetLcdName.getText().toString().trim();
        if (name.isEmpty()) return;
        byte[] nb = name.getBytes(StandardCharsets.US_ASCII);
        byte[] pkt = new byte[nb.length + 1];
        pkt[0] = CMD_SET_NAME;
        System.arraycopy(nb, 0, pkt, 1, nb.length);
        new Thread(() -> {
            boolean ok = writePacketSync(pkt);
            mainHandler.post(() -> Toast.makeText(this, ok ? "已更新屏幕名字：" + name : "保存失败", Toast.LENGTH_SHORT).show());
        }).start();
    }

    private void startSendText(String content) {
        if (content == null || content.isEmpty()) { Toast.makeText(this, "病历正文为空", Toast.LENGTH_SHORT).show(); return; }
        byte[] utf8 = content.getBytes(StandardCharsets.UTF_8);
        if (utf8.length > 32 * 1024) { Toast.makeText(this, "文本超过 32KB 上限", Toast.LENGTH_SHORT).show(); return; }

        abortSend = false; sending = true; typing = false;
        mainHandler.post(() -> sendProgressBar.setProgress(0));
        syncAllUi();

        new Thread(() -> {
            try {
                if (!writePacketSync(new byte[]{CMD_BEGIN, (byte) speedLevel})) throw new RuntimeException("起始帧失败");
                int step = chunkPayloadSize;
                for (int offset = 0; offset < utf8.length; offset += step) {
                    if (abortSend) {
                        writePacketSync(new byte[]{CMD_STOP});
                        sending = false; syncAllUi(); return;
                    }
                    int len = Math.min(step, utf8.length - offset);
                    byte[] pkt = new byte[len + 1];
                    pkt[0] = CMD_CHUNK;
                    System.arraycopy(utf8, offset, pkt, 1, len);
                    if (!writePacketSync(pkt)) throw new RuntimeException("分包写入失败");
                    int pct = Math.min(99, (int) (((long) (offset + len) * 100) / utf8.length));
                    mainHandler.post(() -> sendProgressBar.setProgress(pct));
                }
                if (!writePacketSync(new byte[]{CMD_COMMIT})) throw new RuntimeException("提交失败");
                sending = false; typing = true;
                syncAllUi();
            } catch (Exception e) {
                sending = false; typing = false;
                mainHandler.post(() -> Toast.makeText(this, "发送失败：" + e.getMessage(), Toast.LENGTH_LONG).show());
                syncAllUi();
            }
        }).start();
    }

    private void sendStopCommand() {
        abortSend = true;
        new Thread(() -> writePacketSync(new byte[]{CMD_STOP})).start();
        sending = false; typing = false;
        syncAllUi();
    }

    private void handleNotifyBytes(byte[] bytes) {
        try {
            JSONObject obj = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
            String state = obj.optString("s", "");
            int usb = obj.optInt("usb", 1);
            int num = obj.optInt("num", 1);
            int done = obj.optInt("done", 0);
            int total = obj.optInt("total", 0);
            String name = obj.optString("name", "");
            String msg = obj.optString("msg", "");

            mainHandler.post(() -> {
                tvUsbBadge.setText("USB键盘: " + (usb == 1 ? "正常" : "未就绪"));
                tvUsbBadge.setBackground(rounded(Color.parseColor(usb == 1 ? "#ECFDF5" : "#FEF2F2"), 14, 0, 0));
                tvUsbBadge.setTextColor(Color.parseColor(usb == 1 ? "#059669" : "#DC2626"));

                tvNumBadge.setText("NumLock: " + (num == 1 ? "已开启" : "未开启"));
                tvNumBadge.setBackground(rounded(Color.parseColor(num == 1 ? "#ECFDF5" : "#FEF2F2"), 14, 0, 0));
                tvNumBadge.setTextColor(Color.parseColor(num == 1 ? "#059669" : "#DC2626"));

                if (!name.isEmpty() && !etSetLcdName.hasFocus()) etSetLcdName.setText(name);

                if ("typing".equals(state)) {
                    typing = true;
                    sendProgressBar.setProgress(total > 0 ? (done * 100 / total) : 0);
                } else if ("done".equals(state)) {
                    typing = false;
                    sendProgressBar.setProgress(100);
                    Toast.makeText(this, "✅ 病历输入完成（共 " + done + " 字）", Toast.LENGTH_SHORT).show();
                } else if ("stopped".equals(state)) {
                    typing = false;
                    Toast.makeText(this, "已停止（已完成 " + done + "/" + total + " 字）", Toast.LENGTH_SHORT).show();
                } else if ("error".equals(state)) {
                    typing = false;
                    Toast.makeText(this, msg.isEmpty() ? "打字出错" : msg, Toast.LENGTH_LONG).show();
                }
                syncAllUi();
            });
        } catch (Exception ignored) {}
    }
}

package com.bletyper.app.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import com.bletyper.app.AiMedicalClient;
import com.bletyper.app.PatientStore;
import com.bletyper.app.ai.DiarizedSegment;
import com.bletyper.app.ai.MedicalPromptBuilder;
import com.bletyper.app.ai.PatientInfoExtractor;
import com.bletyper.app.model.ClinicalDocCatalog;
import com.bletyper.app.model.ClinicalDocCatalog.ClinicalDocumentSpec;
import com.bletyper.app.model.PatientRecord;
import com.bletyper.app.model.YellowMarkEngine;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Dedicated one-stop New Admission sub-flow (v0.7).
 * Includes Voice auto-fill (passing admission_record inquiry checklist to RecorderModal),
 * basic info, optional Clinical QC Tags (caseType, severityLevel, operationGrade, surgeryAtMs,
 * historyConfirmSigned, invasive/transfusion/rescue timestamps), HD OCR, and bilingual support.
 */
public final class AdmissionModal {

    private final Context context;
    private final AppCoordinator coordinator;
    private final UiTheme theme;

    private Dialog dialog;
    private View formStage;
    private View doneStage;

    // Form fields
    private EditText etBed;
    private EditText etName;
    private EditText etAge;
    private EditText etAdmNo;
    private EditText etDiagnosis;
    private Spinner spGender;
    private Spinner spTemplate;
    private Spinner spCaseType;
    private Spinner spSeverity;
    private Spinner spOpGrade;
    private Button btnSurgeryToday;
    private CheckBox cbHistorySigned;
    private Button btnLogInvasive;
    private Button btnLogTransfusion;
    private Button btnLogRescue;
    private TextView tvVoiceSummary;
    private TextView tvExtractStatus;
    private Button btnReExtract;
    private TextView tvOcrSummary;
    private CheckBox cbIncludeFirstCourse;
    private Button btnSubmit;

    // Completion screen views
    private TextView tvDoneTitle;
    private TextView tvDoneMeta;
    private TextView tvDoneYellowCount;

    private final List<DiarizedSegment> capturedSegments = new ArrayList<>();
    private final List<String> capturedOcrTexts = new ArrayList<>();
    private long surgeryAtMs = 0L;
    private long lastInvasiveOpAtMs = 0L;
    private long lastTransfusionAtMs = 0L;
    private long lastRescueAtMs = 0L;
    private String createdPatientId = null;
    private boolean submitting = false;
    private boolean extractingInfo = false;

    public AdmissionModal(Context context, AppCoordinator coordinator) {
        this.context = context;
        this.coordinator = coordinator;
        this.theme = coordinator.getUiTheme();
    }

    public void show() {
        dialog = new Dialog(context, android.R.style.Theme_Material_Light_NoActionBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(buildRoot());
        dialog.show();
    }

    private String lang() {
        return coordinator.getAppLanguage();
    }

    private View buildRoot() {
        String lang = lang();
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiTheme.COLOR_CANVAS);

        LinearLayout topbar = new LinearLayout(context);
        topbar.setOrientation(LinearLayout.HORIZONTAL);
        topbar.setGravity(Gravity.CENTER_VERTICAL);
        topbar.setBackgroundColor(UiTheme.COLOR_CARD);
        topbar.setPadding(theme.dp(16), theme.dp(14), theme.dp(16), theme.dp(14));

        TextView tvTitle = theme.makeSectionTitle(UiI18n.pick(lang, "新入院一站式建档", "New Inpatient Admission"));
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tvTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topbar.addView(tvTitle);

        TextView btnClose = new TextView(context);
        btnClose.setText(UiI18n.t(lang, "close"));
        btnClose.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btnClose.setTypeface(Typeface.DEFAULT_BOLD);
        btnClose.setTextColor(UiTheme.COLOR_TEXT_SECONDARY);
        btnClose.setOnClickListener(v -> {
            if (!submitting && dialog != null && dialog.isShowing()) dialog.dismiss();
        });
        topbar.addView(btnClose);
        root.addView(topbar);
        root.addView(theme.makeDivider());

        formStage = buildFormStage();
        doneStage = buildDoneStage();
        doneStage.setVisibility(View.GONE);

        root.addView(formStage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(doneStage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return root;
    }

    private View buildFormStage() {
        String lang = lang();
        LinearLayout outer = new LinearLayout(context);
        outer.setOrientation(LinearLayout.VERTICAL);

        ScrollView sv = new ScrollView(context);
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(16));
        sv.addView(col);

        // 1. Topmost Prominent Voice Auto-Fill Card
        LinearLayout recCard = new LinearLayout(context);
        recCard.setOrientation(LinearLayout.VERTICAL);
        recCard.setBackground(theme.rounded(
                UiTheme.COLOR_VOICE_BG, UiTheme.RADIUS_CARD, UiTheme.COLOR_VOICE_BORDER, 1));
        recCard.setPadding(theme.dp(16), theme.dp(14), theme.dp(16), theme.dp(14));
        LinearLayout.LayoutParams rcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rcLp.bottomMargin = theme.dp(12);
        recCard.setLayoutParams(rcLp);

        LinearLayout recHead = new LinearLayout(context);
        recHead.setOrientation(LinearLayout.HORIZONTAL);
        recHead.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout micBadge = new LinearLayout(context);
        micBadge.setGravity(Gravity.CENTER);
        micBadge.setBackground(theme.rounded(Color.WHITE, UiTheme.RADIUS_CONTROL, UiTheme.COLOR_VOICE_BORDER, 1));
        LinearLayout.LayoutParams mbLp = new LinearLayout.LayoutParams(theme.dp(36), theme.dp(36));
        mbLp.rightMargin = theme.dp(10);
        micBadge.setLayoutParams(mbLp);
        ImageView ivMic = UiIcons.makeIconView(context, UiIcons.Icon.MIC, 19, UiTheme.COLOR_VOICE_ICON);
        micBadge.addView(ivMic, new LinearLayout.LayoutParams(theme.dp(19), theme.dp(19)));
        recHead.addView(micBadge);

        LinearLayout recTextCol = new LinearLayout(context);
        recTextCol.setOrientation(LinearLayout.VERTICAL);
        recTextCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvRecTitle = new TextView(context);
        tvRecTitle.setText(UiI18n.pick(lang, "问诊录音（语音自动识别填表）", "Admission Voice Dictation (Auto-Fill)"));
        tvRecTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tvRecTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvRecTitle.setTextColor(UiTheme.COLOR_VOICE_TITLE);
        recTextCol.addView(tvRecTitle);

        tvVoiceSummary = new TextView(context);
        tvVoiceSummary.setText(UiI18n.pick(lang,
                "先开口说一遍患者信息与病情，自动填入下方表单",
                "Dictate patient info and HPI to auto-fill fields below"));
        tvVoiceSummary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvVoiceSummary.setTextColor(UiTheme.COLOR_VOICE_SUB);
        tvVoiceSummary.setPadding(0, theme.dp(2), 0, 0);
        recTextCol.addView(tvVoiceSummary);
        recHead.addView(recTextCol);
        recCard.addView(recHead);

        LinearLayout recBtnRow = new LinearLayout(context);
        recBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        recBtnRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rbrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rbrLp.topMargin = theme.dp(12);
        recBtnRow.setLayoutParams(rbrLp);

        Button btnRec = theme.makeCompactButton(
                UiI18n.pick(lang, "开始语音录入", "Start Voice Input"),
                UiTheme.COLOR_VOICE_ICON, Color.WHITE);
        btnRec.setPadding(theme.dp(14), theme.dp(9), theme.dp(14), theme.dp(9));
        btnRec.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnRec.setOnClickListener(v -> {
            String bedStr = etBed.getText().toString().trim();
            String nameStr = etName.getText().toString().trim();
            String label = (!bedStr.isEmpty() || !nameStr.isEmpty())
                    ? (bedStr + " " + nameStr + " · " + UiI18n.pick(lang, "新入院问诊", "Admission"))
                    : UiI18n.pick(lang, "新入院问诊录音", "Admission Voice Recording");
            coordinator.openRecorderModal(label.trim(), "admission_record", (segments, formattedText) -> {
                if (!isDialogAlive()) return;
                capturedSegments.addAll(segments);
                updateCapturedSummaries();
                extractAndFillFromCapturedTranscript();
            });
        });
        recBtnRow.addView(btnRec);

        btnReExtract = theme.makeCompactButton(
                UiI18n.pick(lang, "从当前录音重新提取", "Re-Extract"),
                Color.WHITE, UiTheme.COLOR_VOICE_TITLE);
        btnReExtract.setBackground(theme.rounded(Color.WHITE, 8, UiTheme.COLOR_VOICE_BORDER, 1));
        btnReExtract.setPadding(theme.dp(12), theme.dp(9), theme.dp(12), theme.dp(9));
        LinearLayout.LayoutParams reLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        reLp.leftMargin = theme.dp(8);
        btnReExtract.setLayoutParams(reLp);
        btnReExtract.setVisibility(View.GONE);
        btnReExtract.setOnClickListener(v -> extractAndFillFromCapturedTranscript());
        recBtnRow.addView(btnReExtract);
        recCard.addView(recBtnRow);

        tvExtractStatus = new TextView(context);
        tvExtractStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvExtractStatus.setTypeface(Typeface.DEFAULT_BOLD);
        tvExtractStatus.setTextColor(UiTheme.COLOR_VOICE_TITLE);
        tvExtractStatus.setBackground(theme.rounded(Color.WHITE, 8, UiTheme.COLOR_VOICE_BORDER, 1));
        tvExtractStatus.setPadding(theme.dp(10), theme.dp(7), theme.dp(10), theme.dp(7));
        theme.applyTabularNums(tvExtractStatus);
        LinearLayout.LayoutParams esLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        esLp.topMargin = theme.dp(10);
        tvExtractStatus.setLayoutParams(esLp);
        tvExtractStatus.setVisibility(View.GONE);
        recCard.addView(tvExtractStatus);

        col.addView(recCard);

        // 2. Basic Patient Info Card
        LinearLayout infoCard = theme.makeCard();
        infoCard.addView(theme.makeSectionTitle(UiI18n.pick(lang, "基础住院信息", "Basic Patient Information")));

        LinearLayout row1 = new LinearLayout(context);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r1Lp.topMargin = theme.dp(8);
        row1.setLayoutParams(r1Lp);

        etBed = theme.makeInput(UiI18n.pick(lang, "床号（如 18床）", "Bed No. (e.g. 18)"), "");
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        bLp.rightMargin = theme.dp(8);
        etBed.setLayoutParams(bLp);

        etName = theme.makeInput(UiI18n.pick(lang, "患者姓名", "Patient Name"), "");
        etName.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f));
        row1.addView(etBed);
        row1.addView(etName);
        infoCard.addView(row1);

        LinearLayout row2 = new LinearLayout(context);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2Lp.topMargin = theme.dp(8);
        row2.setLayoutParams(r2Lp);

        String[] genderOpts = {
                UiI18n.pick(lang, "男", "Male"),
                UiI18n.pick(lang, "女", "Female"),
                UiI18n.pick(lang, "未指定", "Unspecified")
        };
        spGender = new Spinner(context);
        spGender.setAdapter(makeSpinnerAdapter(genderOpts));
        spGender.setBackground(theme.inputDrawable());
        spGender.setSelection(0, false);
        LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f);
        gLp.rightMargin = theme.dp(8);
        spGender.setLayoutParams(gLp);

        etAge = theme.makeInput(UiI18n.pick(lang, "年龄", "Age"), "");
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f);
        aLp.rightMargin = theme.dp(8);
        etAge.setLayoutParams(aLp);

        etAdmNo = theme.makeInput(UiI18n.pick(lang, "住院号", "Admission ID"), "");
        etAdmNo.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f));
        row2.addView(spGender);
        row2.addView(etAge);
        row2.addView(etAdmNo);
        infoCard.addView(row2);

        etDiagnosis = theme.makeInput(UiI18n.pick(lang,
                "初步诊断（如 急性心肌炎 / 社区获得性肺炎）",
                "Preliminary Diagnosis (e.g. Acute Myocarditis / CAP)"), "");
        infoCard.addView(etDiagnosis);

        TextView tplLbl = theme.makeMutedLabel(UiI18n.pick(lang, "选用病历模板", "Clinical Template"));
        tplLbl.setPadding(0, theme.dp(10), 0, theme.dp(4));
        infoCard.addView(tplLbl);

        spTemplate = new Spinner(context);
        List<PatientStore.CustomTemplate> tpls = coordinator.getStore().templates;
        String[] tplNames = new String[Math.max(1, tpls.size())];
        if (tpls.isEmpty()) {
            tplNames[0] = UiI18n.pick(lang, "入院记录", "Admission Note");
        } else {
            for (int i = 0; i < tpls.size(); i++) {
                tplNames[i] = UiI18n.docTitleById(tpls.get(i).name, lang) + " · " + tpls.get(i).department;
            }
        }
        spTemplate.setAdapter(makeSpinnerAdapter(tplNames));
        spTemplate.setBackground(theme.inputDrawable());
        infoCard.addView(spTemplate);
        col.addView(infoCard);

        // 3. Compact Optional Clinical QC Tags Card
        col.addView(buildQcTagsCard(lang));

        // 4. Embedded Lab & Imaging Report OCR Card
        LinearLayout ocrCard = new LinearLayout(context);
        ocrCard.setOrientation(LinearLayout.VERTICAL);
        ocrCard.setBackground(theme.rounded(
                UiTheme.COLOR_OCR_BG, UiTheme.RADIUS_CARD, UiTheme.COLOR_OCR_BORDER, 1));
        ocrCard.setPadding(theme.dp(16), theme.dp(14), theme.dp(16), theme.dp(14));
        LinearLayout.LayoutParams ocLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ocLp.bottomMargin = theme.dp(12);
        ocrCard.setLayoutParams(ocLp);

        LinearLayout ocrHead = new LinearLayout(context);
        ocrHead.setOrientation(LinearLayout.HORIZONTAL);
        ocrHead.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout camBadge = new LinearLayout(context);
        camBadge.setGravity(Gravity.CENTER);
        camBadge.setBackground(theme.rounded(Color.WHITE, UiTheme.RADIUS_CONTROL, UiTheme.COLOR_OCR_BORDER, 1));
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(theme.dp(36), theme.dp(36));
        cbLp.rightMargin = theme.dp(10);
        camBadge.setLayoutParams(cbLp);
        ImageView ivCam = UiIcons.makeIconView(context, UiIcons.Icon.CAMERA, 19, UiTheme.COLOR_OCR_ICON);
        camBadge.addView(ivCam, new LinearLayout.LayoutParams(theme.dp(19), theme.dp(19)));
        ocrHead.addView(camBadge);

        LinearLayout ocrTextCol = new LinearLayout(context);
        ocrTextCol.setOrientation(LinearLayout.VERTICAL);
        ocrTextCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvOcrTitle = new TextView(context);
        tvOcrTitle.setText(UiI18n.pick(lang, "高清拍报告（检验 / 影像报告单）", "HD Report OCR (Labs / Imaging)"));
        tvOcrTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvOcrTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvOcrTitle.setTextColor(UiTheme.COLOR_OCR_TITLE);
        ocrTextCol.addView(tvOcrTitle);

        tvOcrSummary = new TextView(context);
        tvOcrSummary.setText(UiI18n.pick(lang,
                "尚未采集报告图片，支持高清拍照与相册识别",
                "No report scanned yet; supports HD camera and gallery OCR"));
        tvOcrSummary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvOcrSummary.setTextColor(UiTheme.COLOR_OCR_SUB);
        tvOcrSummary.setPadding(0, theme.dp(2), 0, 0);
        ocrTextCol.addView(tvOcrSummary);
        ocrHead.addView(ocrTextCol);
        ocrCard.addView(ocrHead);

        LinearLayout ocrBtns = new LinearLayout(context);
        ocrBtns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams obLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        obLp.topMargin = theme.dp(12);
        ocrBtns.setLayoutParams(obLp);

        Button btnLab = makeOcrActionButton(UiI18n.pick(lang, "拍检验单", "Scan Labs"));
        LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lLp.rightMargin = theme.dp(6);
        btnLab.setLayoutParams(lLp);
        btnLab.setOnClickListener(v -> coordinator.launchCameraOcr("数值检验单", makeOcrCb()));

        Button btnImg = makeOcrActionButton(UiI18n.pick(lang, "拍影像报告", "Scan Imaging"));
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        iLp.rightMargin = theme.dp(6);
        btnImg.setLayoutParams(iLp);
        btnImg.setOnClickListener(v -> coordinator.launchCameraOcr("图文检查报告", makeOcrCb()));

        Button btnGal = makeOcrActionButton(UiI18n.pick(lang, "相册选图", "Gallery"));
        btnGal.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnGal.setOnClickListener(v -> coordinator.launchGalleryOcr("数值检验单", makeOcrCb()));

        ocrBtns.addView(btnLab);
        ocrBtns.addView(btnImg);
        ocrBtns.addView(btnGal);
        ocrCard.addView(ocrBtns);
        col.addView(ocrCard);

        // 5. First Course Option
        LinearLayout optCard = theme.makeCard();
        cbIncludeFirstCourse = new CheckBox(context);
        cbIncludeFirstCourse.setText(UiI18n.pick(lang,
                "顺带生成首次病程记录（默认仅生成入院记录）",
                "Also draft Initial Progress Note (default: Admission Note only)"));
        cbIncludeFirstCourse.setChecked(false);
        cbIncludeFirstCourse.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        cbIncludeFirstCourse.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        optCard.addView(cbIncludeFirstCourse);
        col.addView(optCard);

        outer.addView(sv);

        LinearLayout foot = new LinearLayout(context);
        foot.setOrientation(LinearLayout.VERTICAL);
        foot.setBackgroundColor(UiTheme.COLOR_CARD);
        foot.addView(theme.makeDivider());

        LinearLayout innerFoot = new LinearLayout(context);
        innerFoot.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(12));
        btnSubmit = theme.makePrimaryButton(UiI18n.pick(lang, "建档并生成入院记录", "Admit & Draft Admission Note"));
        btnSubmit.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        btnSubmit.setOnClickListener(v -> submitAdmission());
        innerFoot.addView(btnSubmit);
        foot.addView(innerFoot);

        outer.addView(foot);
        return outer;
    }

    private LinearLayout buildQcTagsCard(String lang) {
        LinearLayout card = theme.makeCard();
        card.addView(theme.makeSectionTitle(UiI18n.pick(lang,
                "临床质控属性（可选）", "Clinical QC Tags (Optional)")));
        TextView sub = theme.makeMutedLabel(UiI18n.pick(lang,
                "用于 2025 通用临床病历规范时限提醒自动计算",
                "Drives automated deadline alerts under the 2025 Clinical Documentation Standard"));
        sub.setPadding(0, theme.dp(2), 0, theme.dp(10));
        card.addView(sub);

        // Row 1: Case Type + Severity Level
        LinearLayout row1 = new LinearLayout(context);
        row1.setOrientation(LinearLayout.HORIZONTAL);

        String[] caseTypeOpts = {
                UiI18n.pick(lang, "病例分型: 未填", "Case Type: Unset"),
                "A", "B", "C", "D"
        };
        spCaseType = new Spinner(context);
        spCaseType.setAdapter(makeSpinnerAdapter(caseTypeOpts));
        spCaseType.setBackground(theme.inputDrawable());
        LinearLayout.LayoutParams ctLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ctLp.rightMargin = theme.dp(8);
        spCaseType.setLayoutParams(ctLp);
        row1.addView(spCaseType);

        String[] sevOpts = {
                UiI18n.pick(lang, "一般稳定", "Stable"),
                UiI18n.pick(lang, "病重", "Serious"),
                UiI18n.pick(lang, "病危", "Critical")
        };
        spSeverity = new Spinner(context);
        spSeverity.setAdapter(makeSpinnerAdapter(sevOpts));
        spSeverity.setBackground(theme.inputDrawable());
        spSeverity.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row1.addView(spSeverity);
        card.addView(row1);

        // Row 2: Operation Grade + Today Surgery quick toggle
        LinearLayout row2 = new LinearLayout(context);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2Lp.topMargin = theme.dp(8);
        row2.setLayoutParams(r2Lp);

        String[] opOpts = {
                UiI18n.opGradeLabel(0, lang), UiI18n.opGradeLabel(1, lang), UiI18n.opGradeLabel(2, lang),
                UiI18n.opGradeLabel(3, lang), UiI18n.opGradeLabel(4, lang)
        };
        spOpGrade = new Spinner(context);
        spOpGrade.setAdapter(makeSpinnerAdapter(opOpts));
        spOpGrade.setBackground(theme.inputDrawable());
        LinearLayout.LayoutParams opLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f);
        opLp.rightMargin = theme.dp(8);
        spOpGrade.setLayoutParams(opLp);
        row2.addView(spOpGrade);

        btnSurgeryToday = theme.makeCompactButton(
                UiI18n.pick(lang, "标记今日手术", "Surgery Today"),
                UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_PRIMARY);
        btnSurgeryToday.setOnClickListener(v -> {
            if (surgeryAtMs > 0L) {
                surgeryAtMs = 0L;
            } else {
                surgeryAtMs = System.currentTimeMillis();
            }
            refreshQcEventButtons();
        });
        row2.addView(btnSurgeryToday);
        card.addView(row2);

        // History narrator signed checkbox
        cbHistorySigned = new CheckBox(context);
        cbHistorySigned.setText(UiI18n.pick(lang, "病史陈述者已签字", "History Narrator Signed"));
        cbHistorySigned.setChecked(false);
        cbHistorySigned.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        cbHistorySigned.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbLp.topMargin = theme.dp(8);
        cbHistorySigned.setLayoutParams(cbLp);
        card.addView(cbHistorySigned);

        // Quick current-time event buttons: Invasive / Transfusion / Rescue
        TextView evLbl = theme.makeMutedLabel(UiI18n.pick(lang,
                "记录有创操作 / 输血 / 抢救当前时间（再次点击清除）",
                "Log current time for Invasive Proc / Transfusion / Resuscitation (tap again to clear)"));
        evLbl.setPadding(0, theme.dp(6), 0, theme.dp(6));
        card.addView(evLbl);

        LinearLayout evRow = new LinearLayout(context);
        evRow.setOrientation(LinearLayout.HORIZONTAL);

        btnLogInvasive = theme.makeCompactButton("", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_PRIMARY);
        btnLogInvasive.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnLogInvasive.setOnClickListener(v -> {
            lastInvasiveOpAtMs = lastInvasiveOpAtMs > 0L ? 0L : System.currentTimeMillis();
            refreshQcEventButtons();
        });
        evRow.addView(btnLogInvasive);

        btnLogTransfusion = theme.makeCompactButton("", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_PRIMARY);
        LinearLayout.LayoutParams tfLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tfLp.leftMargin = theme.dp(6);
        btnLogTransfusion.setLayoutParams(tfLp);
        btnLogTransfusion.setOnClickListener(v -> {
            lastTransfusionAtMs = lastTransfusionAtMs > 0L ? 0L : System.currentTimeMillis();
            refreshQcEventButtons();
        });
        evRow.addView(btnLogTransfusion);

        btnLogRescue = theme.makeCompactButton("", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_PRIMARY);
        LinearLayout.LayoutParams rsLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rsLp.leftMargin = theme.dp(6);
        btnLogRescue.setLayoutParams(rsLp);
        btnLogRescue.setOnClickListener(v -> {
            lastRescueAtMs = lastRescueAtMs > 0L ? 0L : System.currentTimeMillis();
            refreshQcEventButtons();
        });
        evRow.addView(btnLogRescue);

        card.addView(evRow);
        refreshQcEventButtons();
        return card;
    }

    private void refreshQcEventButtons() {
        String lang = lang();
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.US);
        if (btnSurgeryToday != null) {
            if (surgeryAtMs > 0L) {
                btnSurgeryToday.setText(UiI18n.pick(lang, "手术 " + fmt.format(new Date(surgeryAtMs)) + " ×",
                        "Surg " + fmt.format(new Date(surgeryAtMs)) + " ×"));
                btnSurgeryToday.setBackground(theme.rounded(UiTheme.COLOR_AMBER_BG, 8));
                btnSurgeryToday.setTextColor(UiTheme.COLOR_AMBER_TEXT);
            } else {
                btnSurgeryToday.setText(UiI18n.pick(lang, "标记今日手术", "Surgery Today"));
                btnSurgeryToday.setBackground(theme.rounded(UiTheme.COLOR_SURFACE, 8));
                btnSurgeryToday.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
            }
        }
        styleEventButton(btnLogInvasive, UiI18n.pick(lang, "有创操作", "Invasive"), lastInvasiveOpAtMs, fmt);
        styleEventButton(btnLogTransfusion, UiI18n.pick(lang, "输血", "Transfusion"), lastTransfusionAtMs, fmt);
        styleEventButton(btnLogRescue, UiI18n.pick(lang, "抢救", "Rescue"), lastRescueAtMs, fmt);
    }

    private void styleEventButton(Button btn, String label, long ts, SimpleDateFormat fmt) {
        if (btn == null) return;
        if (ts > 0L) {
            btn.setText(label + " " + fmt.format(new Date(ts)));
            btn.setBackground(theme.rounded(theme.accentSoftBg(), 8));
            btn.setTextColor(theme.accentColor());
        } else {
            btn.setText(label);
            btn.setBackground(theme.rounded(UiTheme.COLOR_SURFACE, 8));
            btn.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        }
    }

    private View buildDoneStage() {
        String lang = lang();
        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(theme.dp(20), theme.dp(40), theme.dp(20), theme.dp(24));

        LinearLayout iconCircle = new LinearLayout(context);
        iconCircle.setGravity(Gravity.CENTER);
        iconCircle.setBackground(theme.rounded(UiTheme.COLOR_GREEN_BG, 999));
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(theme.dp(56), theme.dp(56));
        icLp.bottomMargin = theme.dp(16);
        iconCircle.setLayoutParams(icLp);
        iconCircle.addView(UiIcons.makeIconView(context, UiIcons.Icon.CHECK, 28, UiTheme.COLOR_GREEN_TEXT),
                new LinearLayout.LayoutParams(theme.dp(28), theme.dp(28)));
        col.addView(iconCircle);

        tvDoneTitle = theme.makeSectionTitle(UiI18n.pick(lang, "建档完成", "Admission Complete"));
        tvDoneTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        col.addView(tvDoneTitle);

        tvDoneMeta = theme.makeSecondaryLabel("");
        tvDoneMeta.setGravity(Gravity.CENTER);
        tvDoneMeta.setPadding(0, theme.dp(6), 0, theme.dp(16));
        theme.applyTabularNums(tvDoneMeta);
        col.addView(tvDoneMeta);

        LinearLayout callout = new LinearLayout(context);
        callout.setOrientation(LinearLayout.VERTICAL);
        callout.setBackground(theme.rounded(UiTheme.COLOR_AMBER_BG, UiTheme.RADIUS_CARD, UiTheme.COLOR_AMBER_BORDER, 1));
        callout.setPadding(theme.dp(16), theme.dp(14), theme.dp(16), theme.dp(14));
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = theme.dp(24);
        callout.setLayoutParams(cLp);

        tvDoneYellowCount = new TextView(context);
        tvDoneYellowCount.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvDoneYellowCount.setTypeface(Typeface.DEFAULT_BOLD);
        tvDoneYellowCount.setTextColor(UiTheme.COLOR_AMBER_TEXT);
        theme.applyTabularNums(tvDoneYellowCount);
        callout.addView(tvDoneYellowCount);

        TextView tvRule = new TextView(context);
        tvRule.setText(UiI18n.pick(lang,
                "标黄 = AI 按模板推断或未提及项，核对后点确认转正常黑字",
                "Yellow highlight = unverified item; tap to verify or edit into plain text"));
        tvRule.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvRule.setTextColor(UiTheme.COLOR_AMBER_TEXT);
        tvRule.setPadding(0, theme.dp(6), 0, 0);
        callout.addView(tvRule);
        col.addView(callout);

        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button btnNext = theme.makeSecondaryButton(UiI18n.pick(lang, "继续登记下一位", "Admit Next"));
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nLp.rightMargin = theme.dp(10);
        btnNext.setLayoutParams(nLp);
        btnNext.setOnClickListener(v -> resetFormForNext());

        Button btnView = theme.makePrimaryButton(UiI18n.pick(lang, "查看患者与文书", "Open Clinical Note"));
        btnView.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnView.setOnClickListener(v -> {
            if (createdPatientId != null) {
                coordinator.setActivePatientById(createdPatientId);
            }
            if (dialog != null && dialog.isShowing()) dialog.dismiss();
            coordinator.switchTab(AppCoordinator.TAB_DOC);
            coordinator.refreshAllTabs();
        });

        btnRow.addView(btnNext);
        btnRow.addView(btnView);
        col.addView(btnRow);
        return col;
    }

    private boolean isDialogAlive() {
        return dialog != null && dialog.isShowing();
    }

    private AppCoordinator.PhotoOcrCallback makeOcrCb() {
        return new AppCoordinator.PhotoOcrCallback() {
            @Override
            public void onOcrSuccess(String extractedText) {
                if (!isDialogAlive()) return;
                capturedOcrTexts.add(extractedText);
                updateCapturedSummaries();
                coordinator.toast(UiI18n.pick(lang(), "报告识别完成，已加入建档素材", "OCR extract added"));
            }

            @Override
            public void onOcrError(String message) {
                if (!isDialogAlive()) return;
                coordinator.toast(message);
            }
        };
    }

    private ArrayAdapter<String> makeSpinnerAdapter(String[] items) {
        return new ArrayAdapter<String>(context, android.R.layout.simple_spinner_item, items) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (convertView instanceof TextView) ? (TextView) convertView : new TextView(context);
                String val = getItem(position);
                tv.setText((val != null ? val : "") + " ▾");
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                tv.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
                tv.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
                tv.setSingleLine(true);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                tv.setMinHeight(theme.dp(40));
                tv.setPadding(theme.dp(10), theme.dp(10), theme.dp(10), theme.dp(10));
                return tv;
            }

            @Override
            public View getDropDownView(int position, View convertView, ViewGroup parent) {
                TextView tv = (convertView instanceof TextView) ? (TextView) convertView : new TextView(context);
                String val = getItem(position);
                tv.setText(val != null ? val : "");
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                tv.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
                tv.setBackgroundColor(UiTheme.COLOR_CARD);
                tv.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
                tv.setSingleLine(true);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                tv.setMinHeight(theme.dp(44));
                tv.setPadding(theme.dp(14), theme.dp(10), theme.dp(14), theme.dp(10));
                return tv;
            }
        };
    }

    private Button makeOcrActionButton(String label) {
        Button b = theme.makeCompactButton(label, Color.WHITE, UiTheme.COLOR_OCR_TITLE);
        b.setBackground(theme.rounded(Color.WHITE, 8, UiTheme.COLOR_OCR_BORDER, 1));
        b.setPadding(theme.dp(8), theme.dp(8), theme.dp(8), theme.dp(8));
        return b;
    }

    private void updateCapturedSummaries() {
        String lang = lang();
        if (capturedSegments.isEmpty()) {
            tvVoiceSummary.setText(UiI18n.pick(lang,
                    "先开口说一遍患者信息与病情，自动填入下方表单",
                    "Dictate patient info and HPI to auto-fill fields below"));
            if (btnReExtract != null) btnReExtract.setVisibility(View.GONE);
        } else {
            String first = capturedSegments.get(0).text;
            if (first.length() > 30) first = first.substring(0, 30) + "...";
            tvVoiceSummary.setText(UiI18n.pick(lang,
                    "已采集 " + capturedSegments.size() + " 段对话：" + first,
                    capturedSegments.size() + " segments captured: " + first));
            if (btnReExtract != null) btnReExtract.setVisibility(View.VISIBLE);
        }

        if (capturedOcrTexts.isEmpty()) {
            tvOcrSummary.setText(UiI18n.pick(lang,
                    "尚未采集报告图片，支持高清拍照与相册识别",
                    "No report scanned yet; supports HD camera and gallery OCR"));
        } else {
            tvOcrSummary.setText(UiI18n.pick(lang,
                    "已识别 " + capturedOcrTexts.size() + " 份检验/影像报告",
                    capturedOcrTexts.size() + " report(s) scanned"));
        }
    }

    private void extractAndFillFromCapturedTranscript() {
        if (extractingInfo || capturedSegments.isEmpty()) return;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < capturedSegments.size(); i++) {
            String t = capturedSegments.get(i).text;
            if (t == null || t.trim().isEmpty()) continue;
            if (sb.length() > 0) sb.append("，");
            sb.append(t.trim());
        }
        String rawTranscript = sb.toString();
        if (rawTranscript.isEmpty()) return;

        extractingInfo = true;
        if (btnReExtract != null) btnReExtract.setEnabled(false);
        tvExtractStatus.setVisibility(View.VISIBLE);
        tvExtractStatus.setText(UiI18n.pick(lang(),
                "正在从录音自动提取基础信息...",
                "Extracting patient details from transcript..."));

        AppCoordinator.ApiConfig api = coordinator.getApiConfig();
        AiMedicalClient.extractPatientInfo(
                api.preset, api.baseUrl, api.chatModel, api.apiKey, rawTranscript,
                new AiMedicalClient.PatientInfoCallback() {
                    @Override
                    public void onSuccess(PatientInfoExtractor.ExtractedPatientInfo info) {
                        coordinator.runOnUi(() -> {
                            extractingInfo = false;
                            if (!isDialogAlive()) return;
                            if (btnReExtract != null) btnReExtract.setEnabled(true);
                            applyExtractedInfo(info);
                        });
                    }

                    @Override
                    public void onError(String message) {
                        coordinator.runOnUi(() -> {
                            extractingInfo = false;
                            if (!isDialogAlive()) return;
                            if (btnReExtract != null) btnReExtract.setEnabled(true);
                            tvExtractStatus.setVisibility(View.VISIBLE);
                            tvExtractStatus.setText(UiI18n.pick(lang(),
                                    "未从录音中识别出完整基础信息，请手动填写或重新提取",
                                    "Incomplete voice extraction; fill manually or retry."));
                        });
                    }
                });
    }

    private void applyExtractedInfo(PatientInfoExtractor.ExtractedPatientInfo info) {
        if (info == null) return;
        String lang = lang();
        int filledCount = 0;
        if (!info.bedNo.isEmpty()) { etBed.setText(info.bedNo); filledCount++; }
        if (!info.name.isEmpty()) { etName.setText(info.name); filledCount++; }
        if ("男".equals(info.gender)) { spGender.setSelection(0, false); filledCount++; }
        else if ("女".equals(info.gender)) { spGender.setSelection(1, false); filledCount++; }
        if (!info.age.isEmpty()) { etAge.setText(info.age); filledCount++; }
        if (!info.admNo.isEmpty()) { etAdmNo.setText(info.admNo); filledCount++; }
        if (!info.diagnosis.isEmpty()) { etDiagnosis.setText(info.diagnosis); filledCount++; }

        tvExtractStatus.setVisibility(View.VISIBLE);
        if (filledCount > 0) {
            String status = UiI18n.pick(lang,
                    "已从录音自动填入 " + filledCount + " 项基础信息，可核对微调",
                    "Auto-filled " + filledCount + " field(s) from voice; review below");
            tvExtractStatus.setText(status);
            coordinator.toast(status);
        } else {
            tvExtractStatus.setText(UiI18n.pick(lang,
                    "已完成录音转写，未识别出明确基础信息，请手动填写",
                    "Transcript ready; enter patient fields manually"));
        }
    }

    private void submitAdmission() {
        if (submitting) return;
        String lang = lang();
        String bed = etBed.getText().toString().trim();
        String name = etName.getText().toString().trim();
        if (bed.isEmpty()) bed = UiI18n.pick(lang, "新床", "Bed-New");
        if (name.isEmpty()) {
            coordinator.toast(UiI18n.pick(lang, "请填写患者姓名", "Enter patient name"));
            return;
        }
        int sexIdx = spGender.getSelectedItemPosition();
        String sex = sexIdx == 0 ? UiI18n.pick(lang, "男", "M")
                : (sexIdx == 1 ? UiI18n.pick(lang, "女", "F") : "");
        String age = etAge.getText().toString().trim();
        String admNo = etAdmNo.getText().toString().trim();
        String diag = etDiagnosis.getText().toString().trim();
        if (diag.isEmpty()) diag = UiI18n.pick(lang, "待明确诊断", "Diagnosis Pending");

        long now = System.currentTimeMillis();
        PatientStore.Patient p = new PatientStore.Patient();
        p.id = "p_" + now;
        p.bed = bed;
        p.name = name;
        p.sex = sex;
        p.age = age;
        p.admNo = admNo;
        p.diag = diag;
        p.createdAtMs = now;
        p.admissionAtMs = now;

        // Clinical QC Tags
        int ctPos = spCaseType != null ? spCaseType.getSelectedItemPosition() : 0;
        p.caseType = ctPos == 1 ? "A" : ctPos == 2 ? "B" : ctPos == 3 ? "C" : ctPos == 4 ? "D" : "";
        int sevPos = spSeverity != null ? spSeverity.getSelectedItemPosition() : 0;
        p.severityLevel = sevPos == 2 ? PatientRecord.SEVERITY_CRITICAL
                : (sevPos == 1 ? PatientRecord.SEVERITY_SERIOUS : PatientRecord.SEVERITY_STABLE);
        p.operationGrade = spOpGrade != null ? Math.max(0, Math.min(4, spOpGrade.getSelectedItemPosition())) : 0;
        p.surgeryAtMs = surgeryAtMs;
        p.lastInvasiveOpAtMs = lastInvasiveOpAtMs;
        p.lastTransfusionAtMs = lastTransfusionAtMs;
        p.lastRescueAtMs = lastRescueAtMs;
        p.historyConfirmSigned = cbHistorySigned != null && cbHistorySigned.isChecked();

        coordinator.getStore().patients.add(0, p);
        coordinator.getStore().save();
        createdPatientId = p.id;
        coordinator.setActivePatientById(p.id);

        coordinator.getSession().clearPatientDraft();
        coordinator.getSession().setActivePatientId(p.id);
        coordinator.getSession().addPendingTranscriptSegments(capturedSegments);
        for (String o : capturedOcrTexts) coordinator.getSession().addPendingOcrText(o);

        boolean includeFirstCourse = cbIncludeFirstCourse.isChecked();
        AppCoordinator.ApiConfig api = coordinator.getApiConfig();
        if (api.apiKey.trim().isEmpty()) {
            String fallbackDraft = buildLocalDraftWithYellowMarks(p, includeFirstCourse, lang);
            saveGeneratedAdmissionDocs(p, fallbackDraft, includeFirstCourse);
            showCompletionPage(p, fallbackDraft, includeFirstCourse, true);
            return;
        }

        StringBuilder notes = new StringBuilder();
        notes.append(UiI18n.pick(lang, "患者信息：", "Patient: ")).append(p.displayLabel());
        if (!p.admNo.isEmpty()) notes.append(UiI18n.pick(lang, "，住院号：", ", ID: ")).append(p.admNo);
        notes.append(UiI18n.pick(lang, "，初步诊断：", ", Preliminary Dx: ")).append(p.diag).append("\n");
        if (!capturedSegments.isEmpty()) {
            notes.append(UiI18n.pick(lang, "\n【问诊录音转写】\n", "\n[Voice Transcript]\n"))
                    .append(DiarizedSegment.formatTranscript(capturedSegments)).append("\n");
        }
        if (!capturedOcrTexts.isEmpty()) {
            notes.append(UiI18n.pick(lang, "\n【检验影像报告 OCR】\n", "\n[Report OCR]\n"));
            for (String s : capturedOcrTexts) notes.append("- ").append(s).append("\n");
        }

        submitting = true;
        if (dialog != null) dialog.setCancelable(false);
        btnSubmit.setEnabled(false);
        btnSubmit.setText(UiI18n.pick(lang,
                includeFirstCourse ? "正在生成入院记录与首次病程..." : "正在生成入院记录...",
                includeFirstCourse ? "Drafting Admission & Initial Notes..." : "Drafting Admission Note..."));

        AiMedicalClient.StreamCallback streamCb = new AiMedicalClient.StreamCallback() {
            @Override
            public void onDelta(String chunk) {}

            @Override
            public void onComplete(String fullText) {
                coordinator.runOnUi(() -> {
                    submitting = false;
                    if (dialog != null) dialog.setCancelable(true);
                    saveGeneratedAdmissionDocs(p, fullText, includeFirstCourse);
                    if (!isDialogAlive()) return;
                    btnSubmit.setEnabled(true);
                    btnSubmit.setText(UiI18n.pick(lang, "建档并生成入院记录", "Admit & Draft Admission Note"));
                    showCompletionPage(p, fullText, includeFirstCourse, false);
                });
            }

            @Override
            public void onError(String message) {
                coordinator.runOnUi(() -> {
                    submitting = false;
                    if (dialog != null) dialog.setCancelable(true);
                    String fallback = buildLocalDraftWithYellowMarks(p, includeFirstCourse, lang);
                    saveGeneratedAdmissionDocs(p, fallback, includeFirstCourse);
                    coordinator.toast(UiI18n.pick(lang,
                            "接口生成失败（" + message + "），已保留本地建档与草稿",
                            "AI draft failed (" + message + "); local draft saved."));
                    if (!isDialogAlive()) return;
                    btnSubmit.setEnabled(true);
                    btnSubmit.setText(UiI18n.pick(lang, "建档并生成入院记录", "Admit & Draft Admission Note"));
                    showCompletionPage(p, fallback, includeFirstCourse, true);
                });
            }
        };

        if (!includeFirstCourse) {
            CatalogStreamClient.generateCatalogRecordStream(
                    api.preset, api.baseUrl, api.chatModel, api.apiKey,
                    "admission_record", lang, notes.toString(), null,
                    coordinator.getStore().getMaskPhoneAndId(), now, streamCb);
        } else if (isEnglish(lang)) {
            generateEnglishAdmissionCoWrite(
                    api, notes.toString(), coordinator.getStore().getMaskPhoneAndId(), now, streamCb);
        } else {
            MedicalPromptBuilder.GenerationMode mode = MedicalPromptBuilder.GenerationMode.ADMISSION_WITH_FIRST_COURSE;
            AiMedicalClient.generateRecordStream(
                    api.preset, api.baseUrl, api.chatModel, api.apiKey,
                    UiI18n.pick(lang, "入院记录", "Admission Note"),
                    "【主诉】\n【现病史】\n【既往史】\n【体格检查】\n【辅助检查】\n【初步诊断】\n【诊疗计划】",
                    mode, true, notes.toString(), null,
                    coordinator.getStore().getMaskPhoneAndId(), now, streamCb);
        }
    }

    private static boolean isEnglish(String lang) {
        return lang != null && lang.trim().toLowerCase(Locale.ROOT).startsWith("en");
    }

    /**
     * English admission co-write runs through the bilingual catalog prompt/client twice so both
     * canonical documents use their own English skeleton, factuality rules and {{VERIFY:...}}.
     */
    private void generateEnglishAdmissionCoWrite(
            AppCoordinator.ApiConfig api,
            String notes,
            boolean maskPhoneAndId,
            long recordTimeMillis,
            AiMedicalClient.StreamCallback outerCallback) {
        CatalogStreamClient.generateCatalogRecordStream(
                api.preset, api.baseUrl, api.chatModel, api.apiKey,
                "admission_record", "en", notes, null, maskPhoneAndId, recordTimeMillis,
                new AiMedicalClient.StreamCallback() {
                    @Override
                    public void onDelta(String chunk) {}

                    @Override
                    public void onComplete(String admissionText) {
                        String admissionDraft = admissionText != null ? admissionText.trim() : "";
                        CatalogStreamClient.generateCatalogRecordStream(
                                api.preset, api.baseUrl, api.chatModel, api.apiKey,
                                "first_course", "en", notes, admissionDraft, maskPhoneAndId, recordTimeMillis,
                                new AiMedicalClient.StreamCallback() {
                                    @Override
                                    public void onDelta(String chunk) {}

                                    @Override
                                    public void onComplete(String firstCourseText) {
                                        String firstCourseDraft = firstCourseText != null
                                                ? firstCourseText.trim() : "";
                                        String combined;
                                        if (admissionDraft.isEmpty()) {
                                            combined = firstCourseDraft;
                                        } else if (firstCourseDraft.isEmpty()) {
                                            combined = admissionDraft;
                                        } else {
                                            combined = admissionDraft + "\n\n" + firstCourseDraft;
                                        }
                                        outerCallback.onComplete(combined);
                                    }

                                    @Override
                                    public void onError(String message) {
                                        outerCallback.onError(message);
                                    }
                                });
                    }

                    @Override
                    public void onError(String message) {
                        outerCallback.onError(message);
                    }
                });
    }

    private void saveGeneratedAdmissionDocs(PatientStore.Patient p, String text, boolean includeFirstCourse) {
        long recordTimeMs = p.admissionAtMs > 0L ? p.admissionAtMs : System.currentTimeMillis();
        String docType = includeFirstCourse ? "admission_record + first_course" : "admission_record";
        PatientStore.DocRecord doc = coordinator.getStore().archiveDocument(
                p, docType, text, recordTimeMs, false);
        p.draftText = "";
        AppCoordinator.clearCanonicalDraftKeys(p, "admission_record");
        if (includeFirstCourse) {
            AppCoordinator.clearCanonicalDraftKeys(p, "first_course");
        }
        coordinator.getStore().save();
        coordinator.bindDocInWorkbench(doc);
        coordinator.refreshAllTabs();
    }

    private void showCompletionPage(PatientStore.Patient p, String generatedText,
                                    boolean includeFirstCourse, boolean isLocalDraft) {
        String lang = lang();
        int pending = YellowMarkEngine.countPending(generatedText);
        tvDoneTitle.setText(UiI18n.pick(lang, "建档完成", "Admission Complete"));
        String docDesc = includeFirstCourse
                ? UiI18n.pick(lang, "入院记录 + 首次病程记录", "Admission Note + Initial Progress")
                : UiI18n.pick(lang, "入院记录", "Admission Note");
        tvDoneMeta.setText(p.displayLabel() + " · " + docDesc
                + (isLocalDraft ? UiI18n.pick(lang, "（本地模板草稿）", " (Local Draft)") : ""));
        tvDoneYellowCount.setText(UiI18n.pick(lang,
                "本次文书含 " + pending + " 处标黄待核内容",
                pending + " unverified highlight(s) in this draft"));
        formStage.setVisibility(View.GONE);
        doneStage.setVisibility(View.VISIBLE);
    }

    private void resetFormForNext() {
        etBed.setText("");
        etName.setText("");
        spGender.setSelection(0, false);
        etAge.setText("");
        etAdmNo.setText("");
        etDiagnosis.setText("");
        if (spCaseType != null) spCaseType.setSelection(0, false);
        if (spSeverity != null) spSeverity.setSelection(0, false);
        if (spOpGrade != null) spOpGrade.setSelection(0, false);
        if (cbHistorySigned != null) cbHistorySigned.setChecked(false);
        surgeryAtMs = 0L;
        lastInvasiveOpAtMs = 0L;
        lastTransfusionAtMs = 0L;
        lastRescueAtMs = 0L;
        refreshQcEventButtons();
        cbIncludeFirstCourse.setChecked(false);
        capturedSegments.clear();
        capturedOcrTexts.clear();
        createdPatientId = null;
        extractingInfo = false;
        if (tvExtractStatus != null) {
            tvExtractStatus.setText("");
            tvExtractStatus.setVisibility(View.GONE);
        }
        updateCapturedSummaries();
        doneStage.setVisibility(View.GONE);
        formStage.setVisibility(View.VISIBLE);
    }

    private String buildLocalDraftWithYellowMarks(PatientStore.Patient p, boolean includeFirstCourse, String lang) {
        if (UiI18n.isEn(lang)) {
            StringBuilder sb = new StringBuilder();
            appendEnglishCatalogSkeletonDraft(sb, "admission_record", p);
            if (includeFirstCourse) {
                sb.append("\n\n");
                appendEnglishCatalogSkeletonDraft(sb, "first_course", p);
            }
            return sb.toString();
        }
        StringBuilder sb = new StringBuilder();
        sb.append("【主诉】").append("{{待核:因").append(p.diag).append("入院，待补充具体病程时间}}\n");
        sb.append("【现病史】");
        if (!capturedSegments.isEmpty()) {
            sb.append(DiarizedSegment.formatTranscript(capturedSegments)).append("\n");
        } else {
            sb.append("{{待核:患者近期症状起病过程及院外诊治经过}}\n");
        }
        sb.append("【既往史】{{待核:否认高血压、糖尿病病史，否认药物及食物过敏史}}\n");
        sb.append("【体格检查】{{待核:T 36.5℃，P 78次/分，R 18次/分，BP 120/76mmHg，双肺呼吸音清，心律齐}}\n");
        sb.append("【辅助检查】");
        if (!capturedOcrTexts.isEmpty()) {
            for (String s : capturedOcrTexts) sb.append(s).append("；");
            sb.append("\n");
        } else {
            sb.append("{{待核:完善血常规、生化及心电图等检查}}\n");
        }
        sb.append("【初步诊断】").append(p.diag).append("\n");
        sb.append("【诊疗计划】{{待核:完善相关检查，予对症支持治疗并监测生命体征}}");
        if (includeFirstCourse) {
            sb.append("\n\n【首次病程记录】\n");
            sb.append("【病例特点】").append(p.displayLabel()).append("，初步诊断").append(p.diag).append("。\n");
            sb.append("【拟诊讨论】{{待核:结合主诉及查体拟诊").append(p.diag).append("，待辅助检查回报进一步明确}}");
        }
        return sb.toString();
    }

    private void appendEnglishCatalogSkeletonDraft(
            StringBuilder sb, String docTypeId, PatientStore.Patient p) {
        ClinicalDocumentSpec spec = ClinicalDocCatalog.getById(docTypeId);
        String skeleton = spec != null ? spec.skeletonEn : "";
        String[] headings = skeleton.split("\\n");
        String caseType = PatientRecord.normalizeCaseType(p.caseType);
        for (int i = 0; i < headings.length; i++) {
            String heading = headings[i].trim();
            if (heading.isEmpty()) continue;
            if (i > 0) sb.append('\n');
            sb.append(heading).append(' ');
            String lower = heading.toLowerCase(Locale.ROOT);
            if (lower.contains("chief complaint")) {
                sb.append("{{VERIFY:Admitted for ").append(p.diag).append("; confirm exact duration}}");
            } else if (lower.contains("present illness")) {
                if (!capturedSegments.isEmpty()) {
                    sb.append(DiarizedSegment.formatTranscript(capturedSegments));
                } else {
                    sb.append("{{VERIFY:Summarize onset, course, and outside studies with exact institution name}}");
                }
            } else if (lower.contains("past medical")) {
                sb.append("{{VERIFY:Confirm chronic illnesses, medications, surgeries, transfusions, and allergies}}");
            } else if (lower.contains("personal history")) {
                sb.append("{{VERIFY:Confirm smoking, alcohol, occupation, and exposure history}}");
            } else if (lower.contains("marital")) {
                sb.append("{{VERIFY:Confirm marital, reproductive, and menstrual history as applicable}}");
            } else if (lower.contains("family history")) {
                sb.append("{{VERIFY:Confirm relevant family medical history}}");
            } else if (lower.contains("physical examination")) {
                sb.append("{{VERIFY:Confirm admission vital signs and general physical examination}}");
            } else if (lower.contains("specialist examination")) {
                sb.append("{{VERIFY:Confirm focused specialist examination findings}}");
            } else if (lower.contains("auxiliary examination")) {
                if (!capturedOcrTexts.isEmpty()) {
                    for (int j = 0; j < capturedOcrTexts.size(); j++) {
                        if (j > 0) sb.append("; ");
                        sb.append(capturedOcrTexts.get(j));
                    }
                } else {
                    sb.append("{{VERIFY:Confirm available laboratory, ECG, and imaging results}}");
                }
            } else if (lower.contains("preliminary diagnosis")) {
                sb.append(p.diag);
            } else if (lower.contains("case summary")) {
                sb.append(p.bed).append(' ').append(p.name)
                        .append(", preliminary diagnosis: ").append(p.diag).append('.');
            } else if (lower.contains("diagnostic basis")) {
                sb.append("{{VERIFY:Document history, exam, and test evidence supporting ").append(p.diag).append("}}");
            } else if (lower.contains("differential diagnosis")) {
                sb.append("{{VERIFY:Document key differential diagnoses and supporting/opposing points}}");
            } else if (lower.contains("case classification")) {
                sb.append(caseType.isEmpty() ? "{{VERIFY:Confirm A/B/C/D case classification}}" : ("Type " + caseType));
            } else if (lower.contains("treatment plan")) {
                sb.append("{{VERIFY:Complete admission workup, monitoring, and targeted treatment plan}}");
            } else {
                sb.append("{{VERIFY:Confirm clinical details}}");
            }
        }
    }
}

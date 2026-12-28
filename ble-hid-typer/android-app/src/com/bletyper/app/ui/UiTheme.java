package com.bletyper.app.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.bletyper.app.model.ThemePalette;

/**
 * Neutral light clinical design system (de-ai-ui / chris-skills).
 * 8dp grid, 90/8/2 neutral palette + 4 switchable single accents, concentric corner radii,
 * tabular numerals, zero gradients and zero box-in-box clutter.
 */
public final class UiTheme {

    // Neutral surfaces (90/8/2)
    public static final int COLOR_CANVAS = ThemePalette.parseColorArgb(ThemePalette.CANVAS);         // #F5F5F7
    public static final int COLOR_CARD = ThemePalette.parseColorArgb(ThemePalette.CARD);             // #FFFFFF
    public static final int COLOR_SURFACE = Color.parseColor("#EFEFF1");                             // secondary/hover surface
    public static final int COLOR_TEXT_PRIMARY = ThemePalette.parseColorArgb(ThemePalette.TEXT_PRIMARY);   // #111827
    public static final int COLOR_TEXT_SECONDARY = ThemePalette.parseColorArgb(ThemePalette.TEXT_SECONDARY); // #4B5563
    public static final int COLOR_TEXT_MUTED = Color.parseColor("#8E95A2");
    public static final int COLOR_BORDER_SUBTLE = ThemePalette.parseColorArgb(ThemePalette.BORDER_SUBTLE); // rgba(15,23,42,0.07)
    public static final int COLOR_BORDER_INPUT = Color.parseColor("#D8DCE3");

    // Low-saturation semantic colors
    public static final int COLOR_AMBER_BG = Color.parseColor("#FEF3C7");
    public static final int COLOR_AMBER_TEXT = Color.parseColor("#92400E");
    public static final int COLOR_AMBER_BORDER = Color.parseColor("#F5DF9A");

    public static final int COLOR_GREEN_BG = Color.parseColor("#ECFDF5");
    public static final int COLOR_GREEN_TEXT = Color.parseColor("#047857");
    public static final int COLOR_GREEN_DOT = Color.parseColor("#10B981");

    public static final int COLOR_RED_BG = Color.parseColor("#FEF2F2");
    public static final int COLOR_RED_TEXT = Color.parseColor("#B91C1C");
    public static final int COLOR_RED_SOLID = Color.parseColor("#DC2626");

    // High-recognition flat capture tile palettes (ward bright-light readability, zero gradients)
    public static final int COLOR_VOICE_BG = Color.parseColor("#E0EDFF");
    public static final int COLOR_VOICE_BORDER = Color.parseColor("#93C5FD");
    public static final int COLOR_VOICE_ICON_BG = Color.parseColor("#DBEAFE");
    public static final int COLOR_VOICE_ICON = Color.parseColor("#1D4ED8");
    public static final int COLOR_VOICE_TITLE = Color.parseColor("#1E3A8A");
    public static final int COLOR_VOICE_SUB = Color.parseColor("#1E40AF");

    public static final int COLOR_OCR_BG = Color.parseColor("#CCFBF1");
    public static final int COLOR_OCR_BORDER = Color.parseColor("#5EEAD4");
    public static final int COLOR_OCR_ICON_BG = Color.parseColor("#99F6E4");
    public static final int COLOR_OCR_ICON = Color.parseColor("#0F766E");
    public static final int COLOR_OCR_TITLE = Color.parseColor("#134E4A");
    public static final int COLOR_OCR_SUB = Color.parseColor("#0F766E");

    // Concentric radii (dp)
    public static final int RADIUS_CARD = 14;
    public static final int RADIUS_CONTROL = 10;
    public static final int RADIUS_BUTTON = 10;
    public static final int RADIUS_BADGE = 6;
    public static final int RADIUS_PILL = 999;

    private final Context context;
    private ThemePalette.Accent accent;

    public UiTheme(Context context, ThemePalette.Accent initialAccent) {
        this.context = context;
        this.accent = initialAccent != null ? initialAccent : ThemePalette.Accent.CLINICAL_BLUE;
    }

    public ThemePalette.Accent getAccent() {
        return accent;
    }

    public void setAccent(ThemePalette.Accent newAccent) {
        this.accent = newAccent != null ? newAccent : ThemePalette.Accent.CLINICAL_BLUE;
    }

    public int accentColor() {
        return accent.argb();
    }

    public int accentSoftBg() {
        int c = accentColor();
        return Color.argb(26, Color.red(c), Color.green(c), Color.blue(c));
    }

    public int accentBorderColor() {
        int c = accentColor();
        return Color.argb(72, Color.red(c), Color.green(c), Color.blue(c));
    }

    public static String accentDisplayName(ThemePalette.Accent a) {
        if (a == null) return "临床蓝";
        switch (a) {
            case TEAL:
                return "松石青";
            case INDIGO:
                return "静谧靛";
            case GRAPHITE:
                return "石墨灰";
            case CLINICAL_BLUE:
            default:
                return "临床蓝";
        }
    }

    public int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    public float dpF(float value) {
        return value * context.getResources().getDisplayMetrics().density;
    }

    public GradientDrawable rounded(int fillColor, int radiusDp) {
        return rounded(fillColor, radiusDp, 0, 0);
    }

    public GradientDrawable rounded(int fillColor, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        d.setCornerRadius(radiusDp >= 500 ? dp(999) : dp(radiusDp));
        if (strokeDp > 0 && strokeColor != 0) {
            d.setStroke(Math.max(1, dp(strokeDp)), strokeColor);
        }
        return d;
    }

    public GradientDrawable cardDrawable() {
        GradientDrawable d = new GradientDrawable();
        d.setColor(COLOR_CARD);
        d.setCornerRadius(dp(RADIUS_CARD));
        d.setStroke(Math.max(1, Math.round(dpF(1f))), COLOR_BORDER_SUBTLE);
        return d;
    }

    public GradientDrawable subtleSurfaceDrawable(int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(COLOR_SURFACE);
        d.setCornerRadius(radiusDp >= 500 ? dp(999) : dp(radiusDp));
        return d;
    }

    public GradientDrawable inputDrawable() {
        GradientDrawable d = new GradientDrawable();
        d.setColor(COLOR_SURFACE);
        d.setCornerRadius(dp(RADIUS_CONTROL));
        d.setStroke(Math.max(1, Math.round(dpF(1f))), COLOR_BORDER_SUBTLE);
        return d;
    }

    public void applyTabularNums(TextView tv) {
        if (tv != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            tv.setFontFeatureSettings("tnum");
        }
    }

    public LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(cardDrawable());
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        card.setLayoutParams(lp);
        return card;
    }

    public TextView makeSectionTitle(String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(COLOR_TEXT_PRIMARY);
        return tv;
    }

    public TextView makeMutedLabel(String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTextColor(COLOR_TEXT_MUTED);
        return tv;
    }

    public TextView makeSecondaryLabel(String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setTextColor(COLOR_TEXT_SECONDARY);
        return tv;
    }

    public TextView makeBadge(String text, int bgColor, int fgColor) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(fgColor);
        tv.setBackground(rounded(bgColor, RADIUS_BADGE));
        tv.setPadding(dp(8), dp(4), dp(8), dp(4));
        applyTabularNums(tv);
        return tv;
    }

    public TextView makeFilterPill(String text, boolean active) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(14), dp(6), dp(14), dp(6));
        styleFilterPill(tv, active);
        applyTabularNums(tv);
        return tv;
    }

    public void styleFilterPill(TextView tv, boolean active) {
        if (active) {
            tv.setBackground(rounded(accentColor(), RADIUS_PILL));
            tv.setTextColor(Color.WHITE);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
        } else {
            tv.setBackground(rounded(COLOR_CARD, RADIUS_PILL, COLOR_BORDER_SUBTLE, 1));
            tv.setTextColor(COLOR_TEXT_SECONDARY);
            tv.setTypeface(Typeface.DEFAULT);
        }
    }

    public EditText makeInput(String hint, String value) {
        EditText et = new EditText(context);
        et.setHint(hint);
        et.setHintTextColor(COLOR_TEXT_MUTED);
        et.setText(value != null ? value : "");
        et.setSingleLine(true);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        et.setTextColor(COLOR_TEXT_PRIMARY);
        et.setBackground(inputDrawable());
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        et.setLayoutParams(lp);
        return et;
    }

    public EditText makeMultilineInput(String hint, String value, int minLines) {
        EditText et = new EditText(context);
        et.setHint(hint);
        et.setHintTextColor(COLOR_TEXT_MUTED);
        et.setText(value != null ? value : "");
        et.setGravity(Gravity.TOP | Gravity.START);
        et.setMinLines(minLines);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        et.setTextColor(COLOR_TEXT_PRIMARY);
        et.setLineSpacing(dp(3), 1.0f);
        et.setBackground(inputDrawable());
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        et.setLayoutParams(lp);
        return et;
    }

    public Button makePrimaryButton(String text) {
        Button b = new Button(context);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(Color.WHITE);
        b.setBackground(rounded(accentColor(), RADIUS_BUTTON));
        b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));
        b.setPadding(dp(16), dp(10), dp(16), dp(10));
        b.setStateListAnimator(null);
        return b;
    }

    public Button makeSecondaryButton(String text) {
        Button b = new Button(context);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(COLOR_TEXT_PRIMARY);
        b.setBackground(rounded(COLOR_SURFACE, RADIUS_BUTTON));
        b.setMinHeight(dp(40));
        b.setMinimumHeight(dp(40));
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        b.setStateListAnimator(null);
        return b;
    }

    public Button makeCompactButton(String text, int bgColor, int fgColor) {
        Button b = new Button(context);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(fgColor);
        b.setBackground(rounded(bgColor, 8));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(12), dp(7), dp(12), dp(7));
        b.setStateListAnimator(null);
        return b;
    }

    public View makeDivider() {
        View v = new View(context);
        v.setBackgroundColor(COLOR_BORDER_SUBTLE);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
        return v;
    }
}

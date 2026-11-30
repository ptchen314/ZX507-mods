package dev.walkman.zx507.modes;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.TextView;

/** The mode screens' look: black and gold, the colours the kit's setup app uses. */
final class Style {
    static final int BLACK = 0xFF000000;
    static final int SURFACE = 0xFF141312;
    static final int LINE = 0xFF2C2A27;
    static final int TEXT = 0xFFF2EEE6;
    static final int MUTED = 0xFF8D887F;
    static final int GOLD = 0xFFC0A565;
    static final int WARN = 0xFFE0705A;

    static final Typeface LIGHT = Typeface.create("sans-serif-light", Typeface.NORMAL);
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private Style() {}

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }

    static TextView text(Context c, float sp, int color, Typeface face) {
        TextView t = new TextView(c);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(face);
        t.setIncludeFontPadding(false);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    /** A small label in spaced capitals, the way the screens name things. */
    static TextView label(Context c, CharSequence s) {
        TextView t = text(c, 11, MUTED, MEDIUM);
        t.setLetterSpacing(0.18f);
        t.setAllCaps(true);
        t.setText(s);
        return t;
    }

    /** An outlined gold button. */
    static TextView button(Context c, CharSequence s) {
        TextView t = text(c, 15, GOLD, MEDIUM);
        t.setGravity(Gravity.CENTER);
        t.setLetterSpacing(0.06f);
        t.setText(s);
        t.setMinHeight(dp(c, 48));
        t.setPadding(dp(c, 24), 0, dp(c, 24), 0);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(c, 24));
        g.setStroke(dp(c, 1.5f), GOLD);
        g.setColor(BLACK);
        t.setBackground(g);
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    /** A small outlined badge, for the codec name. */
    static TextView badge(Context c) {
        TextView t = text(c, 13, GOLD, MEDIUM);
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(c, 8), dp(c, 3), dp(c, 8), dp(c, 3));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(c, 4));
        g.setStroke(dp(c, 1), GOLD);
        t.setBackground(g);
        return t;
    }

    /** 44100 -> "44.1", 96000 -> "96", 352800 -> "352.8". */
    static String khz(int hz) {
        if (hz % 1000 == 0) {
            return Integer.toString(hz / 1000);
        }
        return String.format(java.util.Locale.ROOT, "%.1f", hz / 1000.0);
    }
}

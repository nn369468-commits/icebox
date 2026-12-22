package com.abdullah.icebox;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;

/** Small drawing helpers so the screens stay readable in code. */
final class Ui {

    static final int BG_TOP = 0xC41B3F73;
    static final int BG_BOTTOM = 0xE00A1626;
    static final int TEXT = 0xFFFFFFFF;
    static final int TEXT_DIM = 0xB3FFFFFF;
    static final int ACCENT = 0xFF35D07F;
    static final int ACCENT_BLUE = 0xFF4EA8FF;

    private Ui() {
    }

    static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    static GradientDrawable rounded(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        return g;
    }

    static GradientDrawable stroked(int color, float radiusPx, int strokeWidth, int strokeColor) {
        GradientDrawable g = rounded(color, radiusPx);
        g.setStroke(strokeWidth, strokeColor);
        return g;
    }

    static GradientDrawable background() {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{BG_TOP, BG_BOTTOM});
        g.setShape(GradientDrawable.RECTANGLE);
        return g;
    }

    static GradientDrawable circle(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    static TextView text(Context c, String s, float sizeSp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        return t;
    }

    static void pad(View v, Context c, float l, float t, float r, float b) {
        v.setPadding(dp(c, l), dp(c, t), dp(c, r), dp(c, b));
    }
}

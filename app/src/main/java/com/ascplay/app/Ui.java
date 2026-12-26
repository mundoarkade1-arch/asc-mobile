package com.ascplay.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Aparência única do app para o que é montado em Java (janelas e avisos).
 * As cores são as mesmas de res/values/asc_colors.xml: mudou lá, mude aqui
 * (tests/check.sh confere).
 */
final class Ui {

    static final int BG = 0xFF0B1220;
    static final int SURFACE = 0xFF152136;
    static final int SURFACE_HIGH = 0xFF1F2F4A;
    static final int BORDER = 0xFF2B3E5F;
    static final int ACCENT = 0xFF2569E8;
    static final int ACCENT_LIGHT = 0xFF5AAAFF;
    static final int LIVE = 0xFFC62828;
    static final int SERIES = 0xFF6A48C9;
    static final int TEXT = 0xFFFFFFFF;
    static final int TEXT2 = 0xFFBED2F5;
    static final int MUTED = 0xFF8FA6CC;
    static final int ERROR = 0xFFFF6B78;
    static final int OK = 0xFF4ADE80;

    private Ui() {
    }

    static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** Fundo de janela: superfície lisa, borda fina e canto de painel. */
    static GradientDrawable panel(Context c) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(SURFACE);
        bg.setCornerRadius(c.getResources().getDimension(R.dimen.radius_panel));
        bg.setStroke(dp(c, 1), BORDER);
        return bg;
    }

    static LinearLayout card(Context c) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(c, 20), dp(c, 20), dp(c, 20), dp(c, 20));
        card.setBackground(panel(c));
        return card;
    }

    static TextView text(Context c, String s, int sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    static TextView title(Context c, String s) {
        TextView t = text(c, s, 20, TEXT);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        return t;
    }

    static EditText field(Context c, String hint, int maxLen) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(MUTED);
        e.setTextColor(TEXT);
        e.setTextSize(16);
        e.setSingleLine(true);
        e.setMinHeight(dp(c, 52));
        e.setPadding(dp(c, 16), 0, dp(c, 16), 0);
        e.setBackgroundResource(R.drawable.bg_field);
        return e;
    }

    static Button button(Context c, String label, boolean primary) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setTextColor(TEXT);
        b.setTextSize(16);
        b.setGravity(Gravity.CENTER);
        b.setBackgroundResource(primary ? R.drawable.bg_button : R.drawable.bg_glass_pill);
        return b;
    }

    static LinearLayout.LayoutParams row(Context c, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, topDp);
        return lp;
    }

    static LinearLayout.LayoutParams buttonRow(Context c, int topDp) {
        LinearLayout.LayoutParams lp = row(c, topDp);
        lp.height = dp(c, 48);
        return lp;
    }

    /** Janela transparente, com folga de 16dp dos lados (até 420dp de largura). */
    static void window(Context c, Window w) {
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        int max = c.getResources().getDisplayMetrics().widthPixels - dp(c, 32);
        w.setLayout(Math.min(max, dp(c, 420)), ViewGroup.LayoutParams.WRAP_CONTENT);
    }
}

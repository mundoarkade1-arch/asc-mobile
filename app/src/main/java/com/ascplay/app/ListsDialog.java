package com.ascplay.app;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Janela azul (mesmo visual da janela de atualização) usada em "Minhas listas".
 * Mostra só título, texto e botões. Nunca mostra servidor, senha ou link.
 */
public final class ListsDialog {

    public interface OnPick {
        void onPick(int index);
    }

    private ListsDialog() {
    }

    /**
     * @param labels     texto de cada botão
     * @param highlight  qual botão fica azul forte (-1 = nenhum)
     * @param closeLabel texto do botão de fechar (ou null para não ter)
     * @param onClose    chamado ao fechar/cancelar (pode ser null)
     */
    public static Dialog show(final Activity activity, String title, String message,
                              CharSequence[] labels, int highlight, String closeLabel,
                              final OnPick onPick, final Runnable onClose) {
        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(activity, 22), dp(activity, 24), dp(activity, 22), dp(activity, 20));
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xF22A4A7C, 0xF20B1B32});
        bg.setCornerRadius(dp(activity, 26));
        bg.setStroke(dp(activity, 1), 0x9996B9EB);
        card.setBackground(bg);

        TextView t = new TextView(activity);
        t.setText(title);
        t.setTextColor(Color.WHITE);
        t.setTextSize(20);
        t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setGravity(Gravity.CENTER);
        card.addView(t, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (message != null && !message.isEmpty()) {
            TextView m = new TextView(activity);
            m.setText(message);
            m.setTextColor(0xFFBED2F5);
            m.setTextSize(15);
            m.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mlp.topMargin = dp(activity, 10);
            card.addView(m, mlp);
        }

        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        Button first = null;
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            Button b = new Button(activity);
            b.setText(labels[i]);
            b.setAllCaps(false);
            b.setTextColor(Color.WHITE);
            b.setTextSize(16);
            b.setSingleLine(true);
            b.setEllipsize(android.text.TextUtils.TruncateAt.END);
            b.setBackgroundResource(i == highlight ? R.drawable.bg_button : R.drawable.bg_glass_pill);
            b.setOnClickListener(v -> {
                dialog.dismiss();
                if (onPick != null) {
                    onPick.onPick(index);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 52));
            lp.topMargin = dp(activity, 10);
            list.addView(b, lp);
            if (first == null) {
                first = b;
            }
        }
        ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(list);
        int maxH = (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.55f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        card.addView(new MaxHeightFrame(activity, scroll, maxH), slp);

        if (closeLabel != null) {
            Button close = new Button(activity);
            close.setText(closeLabel);
            close.setAllCaps(false);
            close.setTextColor(0xFFBED2F5);
            close.setTextSize(15);
            close.setBackgroundColor(Color.TRANSPARENT);
            close.setOnClickListener(v -> dialog.cancel());
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 48));
            clp.topMargin = dp(activity, 8);
            card.addView(close, clp);
        }

        dialog.setContentView(card);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int maxW = activity.getResources().getDisplayMetrics().widthPixels - dp(activity, 40);
            w.setLayout(Math.min(maxW, dp(activity, 420)), WindowManager.LayoutParams.WRAP_CONTENT);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.72f;
            if (Build.VERSION.SDK_INT >= 31) {
                w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                lp.setBlurBehindRadius(28);
            }
            w.setAttributes(lp);
        }
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        dialog.setOnCancelListener(d -> {
            if (onClose != null) {
                onClose.run();
            }
        });
        if (!activity.isFinishing() && !activity.isDestroyed()) {
            dialog.show();
            if (first != null) {
                first.requestFocus();
            }
        }
        return dialog;
    }

    /** Caixa que limita a altura da lista de botões (a lista rola dentro dela). */
    private static final class MaxHeightFrame extends LinearLayout {
        private final int maxH;

        MaxHeightFrame(Activity a, View child, int maxH) {
            super(a);
            this.maxH = maxH;
            setOrientation(VERTICAL);
            addView(child, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec,
                    MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST));
        }
    }

    private static int dp(Activity a, int v) {
        return (int) (v * a.getResources().getDisplayMetrics().density + 0.5f);
    }
}

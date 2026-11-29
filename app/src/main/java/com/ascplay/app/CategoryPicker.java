package com.ascplay.app;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Janela de categorias: abre de baixo para cima, com a lista para escolher (e um campo para
 * filtrar quando a lista é grande). Usada em Canais, Filmes e Séries, no login por servidor
 * e no login por lista M3U. Quem chama recebe só a posição escolhida (a senha do controle
 * parental, se precisar, continua sendo pedida por quem chamou).
 */
final class CategoryPicker {

    interface Listener {
        /** A pessoa tocou numa categoria. Posição = posição em "labels". */
        void onPick(int position);
    }

    private static final int COLOR_BACK = 0xFF0B1B32;
    private static final int COLOR_BLUE = 0xFF2F7DFF;
    private static final int COLOR_NEUTRAL = 0xFFBED2F5;
    private static final int FILTER_FROM = 8;

    private CategoryPicker() {
    }

    private static int dp(Activity a, int v) {
        return Math.round(v * a.getResources().getDisplayMetrics().density);
    }

    private static String plain(String s) {
        String n = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD);
        return n.replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
    }

    static Dialog show(final Activity activity, String title, final List<String> labels,
                       final int selected, final Listener listener) {
        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        final LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(activity, 16), dp(activity, 14), dp(activity, 16), dp(activity, 12));
        GradientDrawable rootBg = new GradientDrawable();
        float r = dp(activity, 22);
        rootBg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        rootBg.setColor(COLOR_BACK);
        rootBg.setStroke(dp(activity, 1), 0x6696B9EB);
        root.setBackground(rootBg);

        // Título e botão de fechar
        LinearLayout head = new LinearLayout(activity);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView tvTitle = new TextView(activity);
        tvTitle.setText(title);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        tvTitle.setTypeface(tvTitle.getTypeface(), android.graphics.Typeface.BOLD);
        head.addView(tvTitle, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView close = new TextView(activity);
        close.setText("\u2715");
        close.setTextColor(COLOR_NEUTRAL);
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription("Fechar");
        close.setClickable(true);
        close.setOnClickListener(v -> dialog.dismiss());
        head.addView(close, new LinearLayout.LayoutParams(dp(activity, 44), dp(activity, 44)));
        root.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // Campo para filtrar (só quando a lista é grande)
        final boolean hasFilter = labels.size() > FILTER_FROM;
        EditText filter = null;
        if (hasFilter) {
            filter = new EditText(activity);
            filter.setHint("Buscar categoria");
            filter.setHintTextColor(0x99BED2F5);
            filter.setTextColor(Color.WHITE);
            filter.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            filter.setSingleLine(true);
            filter.setPadding(dp(activity, 16), 0, dp(activity, 16), 0);
            GradientDrawable fbg = new GradientDrawable();
            fbg.setCornerRadius(dp(activity, 24));
            fbg.setColor(0x1FFFFFFF);
            fbg.setStroke(dp(activity, 1), 0x9996B9EB);
            filter.setBackground(fbg);
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 46));
            flp.topMargin = dp(activity, 6);
            flp.bottomMargin = dp(activity, 8);
            root.addView(filter, flp);
        }

        // Lista (guarda a posição original de cada linha mostrada)
        final List<Integer> shown = new ArrayList<>();
        for (int i = 0; i < labels.size(); i++) {
            shown.add(i);
        }
        final ListView list = new ListView(activity);
        list.setDivider(null);
        list.setDividerHeight(dp(activity, 6));
        list.setVerticalScrollBarEnabled(false);
        list.setClipToPadding(false);
        final BaseAdapter adapter = new BaseAdapter() {
            @Override
            public int getCount() {
                return shown.size();
            }

            @Override
            public Object getItem(int position) {
                return labels.get(shown.get(position));
            }

            @Override
            public long getItemId(int position) {
                return shown.get(position);
            }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = convertView instanceof TextView ? (TextView) convertView : null;
                if (tv == null) {
                    tv = new TextView(activity);
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                    tv.setSingleLine(true);
                    tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    tv.setGravity(Gravity.CENTER_VERTICAL);
                    tv.setPadding(dp(activity, 18), 0, dp(activity, 18), 0);
                    tv.setLayoutParams(new ListView.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 50)));
                }
                int original = shown.get(position);
                boolean isSel = original == selected;
                tv.setText(isSel ? labels.get(original) + "  \u2713" : labels.get(original));
                tv.setTextColor(Color.WHITE);
                tv.setTypeface(null, isSel ? android.graphics.Typeface.BOLD
                        : android.graphics.Typeface.NORMAL);
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(dp(activity, 16));
                if (isSel) {
                    bg.setColor(COLOR_BLUE);
                } else {
                    bg.setColor(0x1FFFFFFF);
                    bg.setStroke(dp(activity, 1), 0x4496B9EB);
                }
                tv.setBackground(bg);
                return tv;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= shown.size()) {
                return;
            }
            int original = shown.get(position);
            dialog.dismiss();
            if (listener != null) {
                listener.onPick(original);
            }
        });
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                0, 1f));

        if (filter != null) {
            filter.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                    // nada a fazer
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    // nada a fazer
                }

                @Override
                public void afterTextChanged(Editable s) {
                    String q = plain(s.toString()).trim();
                    shown.clear();
                    for (int i = 0; i < labels.size(); i++) {
                        if (q.isEmpty() || plain(labels.get(i)).contains(q)) {
                            shown.add(i);
                        }
                    }
                    adapter.notifyDataSetChanged();
                }
            });
        }

        dialog.setContentView(root);
        dialog.setCanceledOnTouchOutside(true);

        Window window = dialog.getWindow();
        if (window != null) {
            int screenH = activity.getResources().getDisplayMetrics().heightPixels;
            int wanted = dp(activity, 14 + 44 + 12 + 24)
                    + (hasFilter ? dp(activity, 60) : 0)
                    + labels.size() * dp(activity, 56);
            int height = Math.min(wanted, Math.round(screenH * 0.78f));
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, height);
            window.setGravity(Gravity.BOTTOM);
            window.setDimAmount(0.6f);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        dialog.show();

        // Já abre mostrando a categoria atual
        list.post(() -> {
            int pos = shown.indexOf(selected);
            if (pos > 1) {
                list.setSelection(pos - 1);
            }
        });
        return dialog;
    }
}

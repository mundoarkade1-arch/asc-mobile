package com.ascplay.app;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/**
 * Janela de atualização: fundo escurecido (e desfocado nos Androids que permitem),
 * cartão no meio com "Atualizar agora" e "Depois".
 *
 * Não força nada: "Depois" (ou voltar) fecha a janela e o app continua normal.
 * Se a pessoa escolher "Depois", a janela não volta a aparecer até o app ser aberto de novo.
 * Usa o {@link Updater} (só baixa do repositório do app e confere o SHA-256).
 */
public final class UpdateDialog {

    /** Versão que a pessoa adiou nesta abertura do app (0 = nenhuma). */
    private static int postponedCode = 0;
    private static boolean showing = false;

    private UpdateDialog() {
    }

    /** Procura em segundo plano e, se houver versão nova (e não foi adiada), mostra a janela. */
    public static void checkAndShow(final Activity activity) {
        Updater.checkAsync(activity, new Updater.CheckListener() {
            @Override
            public void onUpdateAvailable(Updater.Info info) {
                if (activity.isFinishing() || activity.isDestroyed()) {
                    return;
                }
                if (info.code == postponedCode) {
                    return;
                }
                show(activity, info);
            }

            @Override
            public void onNoUpdate() {
                // nada a fazer
            }
        });
    }

    /** Mostra a janela para esta versão. */
    public static void show(final Activity activity, final Updater.Info info) {
        if (showing || info == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        showing = true;

        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        // ----- cartão -----
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(activity, 24), dp(activity, 28), dp(activity, 24), dp(activity, 22));
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xF22A4A7C, 0xF20B1B32});
        bg.setCornerRadius(dp(activity, 26));
        bg.setStroke(dp(activity, 1), 0x9996B9EB);
        card.setBackground(bg);

        // Ícone em círculo azul
        IconCircle icon = new IconCircle(activity);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(activity, 64), dp(activity, 64));
        card.addView(icon, ilp);

        TextView title = text(activity, "Nova versão disponível", 21, Color.WHITE, true);
        LinearLayout.LayoutParams tlp = wrap();
        tlp.topMargin = dp(activity, 16);
        card.addView(title, tlp);

        String ver = info.name == null || info.name.isEmpty() ? "" : "Versão " + info.name;
        final TextView sub = text(activity,
                (ver.isEmpty() ? "" : ver + "\n")
                        + "Atualize para ter as melhorias e correções mais novas.",
                15, 0xFFBED2F5, false);
        LinearLayout.LayoutParams slp = wrap();
        slp.topMargin = dp(activity, 8);
        card.addView(sub, slp);

        // Barra de andamento (só aparece ao baixar)
        final ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setVisibility(View.GONE);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 8));
        blp.topMargin = dp(activity, 18);
        card.addView(bar, blp);

        // Botões
        final Button now = button(activity, "Atualizar agora", R.drawable.bg_button, true);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 52));
        nlp.topMargin = dp(activity, 22);
        card.addView(now, nlp);

        final Button later = button(activity, "Depois", R.drawable.bg_glass_pill, false);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 52));
        llp.topMargin = dp(activity, 10);
        card.addView(later, llp);

        dialog.setContentView(card);

        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            // Largura: até 420dp, sempre com 20dp de folga de cada lado
            int maxW = activity.getResources().getDisplayMetrics().widthPixels - dp(activity, 40);
            w.setLayout(Math.min(maxW, dp(activity, 420)), WindowManager.LayoutParams.WRAP_CONTENT);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.72f;
            if (Build.VERSION.SDK_INT >= 31) {
                // Desfoca o app que está atrás (só onde o aparelho permite)
                w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                lp.setBlurBehindRadius(28);
            }
            w.setAttributes(lp);
        }

        // "Depois", voltar ou tocar fora: fecha e não mostra de novo nesta abertura do app
        final boolean[] downloading = {false};
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        dialog.setOnCancelListener(d -> postponedCode = info.code);
        dialog.setOnDismissListener(d -> showing = false);
        later.setOnClickListener(v -> {
            if (downloading[0]) {
                return;
            }
            postponedCode = info.code;
            dialog.dismiss();
        });

        now.setOnClickListener(v -> {
            if (downloading[0]) {
                return;
            }
            downloading[0] = true;
            dialog.setCancelable(false);
            dialog.setCanceledOnTouchOutside(false);
            now.setEnabled(false);
            later.setEnabled(false);
            bar.setVisibility(View.VISIBLE);
            bar.setIndeterminate(true);
            sub.setTextColor(0xFFBED2F5);
            sub.setText("Baixando a atualização...");

            Updater.downloadAndInstallAsync(activity, info, new Updater.InstallListener() {
                @Override
                public void onProgress(int percent) {
                    if (!alive(activity, dialog)) {
                        return;
                    }
                    if (percent >= 0) {
                        bar.setIndeterminate(false);
                        bar.setProgress(percent);
                        sub.setText("Baixando a atualização... " + percent + "%");
                    }
                }

                @Override
                public void onInstallerOpened() {
                    downloading[0] = false;
                    if (!alive(activity, dialog)) {
                        return;
                    }
                    // O instalador do Android abriu por cima: fecha esta janela
                    dialog.dismiss();
                }

                @Override
                public void onFailed(String message) {
                    downloading[0] = false;
                    if (!alive(activity, dialog)) {
                        return;
                    }
                    bar.setVisibility(View.GONE);
                    sub.setTextColor(0xFFFF6B78);
                    sub.setText(message);
                    now.setText("Tentar de novo");
                    now.setEnabled(true);
                    later.setEnabled(true);
                    dialog.setCancelable(true);
                    dialog.setCanceledOnTouchOutside(true);
                }
            });
        });

        dialog.show();
    }

    // ---------- Ajudas de montagem ----------

    private static boolean alive(Activity activity, Dialog dialog) {
        return !activity.isFinishing() && !activity.isDestroyed() && dialog.isShowing();
    }

    private static int dp(Activity a, int v) {
        return Math.round(v * a.getResources().getDisplayMetrics().density);
    }

    private static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private static TextView text(Activity a, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        if (bold) {
            t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        }
        return t;
    }

    private static Button button(Activity a, String label, int bgRes, boolean bold) {
        Button b = new Button(a);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        if (bold) {
            b.setTypeface(b.getTypeface(), android.graphics.Typeface.BOLD);
        }
        b.setBackgroundResource(bgRes);
        return b;
    }

    /** Círculo azul com o ícone de atualizar dentro. */
    private static final class IconCircle extends ImageView {
        IconCircle(Activity a) {
            super(a);
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(0xFF2F7DFF);
            setBackground(circle);
            setImageResource(R.drawable.ic_refresh);
            setColorFilter(Color.WHITE);
            int pad = Math.round(16 * a.getResources().getDisplayMetrics().density);
            setPadding(pad, pad, pad, pad);
            setContentDescription("Atualização");
        }
    }
}

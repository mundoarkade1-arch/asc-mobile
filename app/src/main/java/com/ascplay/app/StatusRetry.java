package com.ascplay.app;

import android.widget.TextView;

/**
 * Transforma a mensagem de erro de uma tela em um botão "tentar de novo".
 *
 * Uso: depois de mostrar o erro, chame {@link #attach}. Quando a tela mostrar qualquer outra
 * mensagem (ex.: "Carregando..."), chame {@link #clear} para a mensagem voltar a ser só texto.
 * O toque dispara a ação uma única vez e já volta a mensagem ao normal.
 */
final class StatusRetry {

    private static final String HINT = "\n\nToque aqui para tentar de novo.";

    private StatusRetry() {
    }

    /** Mensagem normal: não responde a toque. */
    static void clear(TextView tv) {
        tv.setOnClickListener(null); // isto marca como clicável; por isso desligamos em seguida
        tv.setClickable(false);
        tv.setFocusable(false);
    }

    /** Mensagem de erro: acrescenta o convite e liga o toque à ação de repetir. */
    static void attach(final TextView tv, final Runnable retry) {
        tv.setText(tv.getText() + HINT);
        tv.setClickable(true);
        tv.setFocusable(true);
        tv.setOnClickListener(v -> {
            clear(tv);
            retry.run();
        });
    }
}

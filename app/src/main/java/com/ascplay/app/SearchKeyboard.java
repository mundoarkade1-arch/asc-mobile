package com.ascplay.app;

import android.app.Activity;
import android.app.Dialog;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.Consumer;

/** Janela de pesquisa com o teclado do celular. Devolve o texto (2 a 40 letras). */
final class SearchKeyboard {

    private static final int MAX_LEN = 40;
    private static final int MIN_LEN = 2;

    private SearchKeyboard() {
    }

    static void show(Activity activity, String initial, Consumer<String> onSearch) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = Ui.card(activity);
        box.addView(Ui.title(activity, "Pesquisar"), Ui.row(activity, 0));

        EditText input = Ui.field(activity, "Canal, filme ou série", MAX_LEN);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(MAX_LEN)});
        input.setText(initial);
        input.setSelection(input.getText().length());
        box.addView(input, Ui.row(activity, 16));

        TextView message = Ui.text(activity, "Digite pelo menos " + MIN_LEN + " letras.", 14,
                Ui.ERROR);
        message.setVisibility(View.GONE);
        box.addView(message, Ui.row(activity, 8));

        Runnable submit = () -> {
            String text = input.getText().toString().trim();
            if (text.length() < MIN_LEN || SearchMatch.normalize(text).isEmpty()) {
                message.setVisibility(View.VISIBLE);
                return;
            }
            dialog.dismiss();
            onSearch.accept(text);
        };
        input.setOnEditorActionListener((v, actionId, event) -> {
            submit.run();
            return true;
        });

        Button search = Ui.button(activity, "Buscar", true);
        search.setOnClickListener(v -> submit.run());
        box.addView(search, Ui.buttonRow(activity, 16));
        Button cancel = Ui.button(activity, "Cancelar", false);
        cancel.setOnClickListener(v -> dialog.cancel());
        box.addView(cancel, Ui.buttonRow(activity, 8));

        dialog.setContentView(box);
        Window w = dialog.getWindow();
        if (w != null) {
            Ui.window(activity, w);
            w.setGravity(Gravity.TOP);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        input.requestFocus();
        dialog.show();
    }
}

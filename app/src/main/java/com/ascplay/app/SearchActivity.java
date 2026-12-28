package com.ascplay.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Busca em tudo, com o resultado separado em três partes: canais ao vivo, filmes e séries.
 * Dentro de cada parte, os melhores vêm primeiro (ver SearchMatch).
 *
 * Servidor (Xtream): um índice em arquivo por tipo (SearchIndex), os três em paralelo; cada
 * tipo aparece assim que termina. Lista M3U: uma única leitura da lista (M3uApi.searchAll).
 * Controle parental ligado: itens e categorias adultas não aparecem; se não der para saber
 * as categorias, aquele tipo não é mostrado.
 * O texto da busca nunca é registrado em log.
 */
public class SearchActivity extends Activity {

    public static final String EXTRA_QUERY = "query";

    private static final int LIMIT = 100;
    private static final int MAX_QUERY = 40;
    private static final XtreamApi.Kind[] KINDS = {XtreamApi.Kind.LIVE, XtreamApi.Kind.MOVIE,
            XtreamApi.Kind.SERIES};
    private static final String[] GROUP_NAMES = {"Canais ao vivo", "Filmes", "Séries"};

    private CredentialStore.Credentials creds;
    private String query = "";

    private TextView tvStatus;
    private TextView btnQuery;
    private ListView lvResults;
    private int columns = 3;

    // Cada linha é um título de seção (String) ou uma fileira de cartões (List).
    private final List<Object> rows = new ArrayList<>();
    private final List<SearchMatch.Ranked<XtreamApi.Item>> groups = new ArrayList<>();
    private final boolean[] failed = new boolean[KINDS.length];
    private int pending = 0;
    private RowAdapter adapter;

    // Cada nova busca (ou fechar a tela) invalida as threads anteriores.
    private volatile int run = 0;

    /** Abre o teclado e mostra os resultados. Usado pela Home e pelas abas. */
    static void open(Activity from) {
        // Enquanto a pessoa digita, a lista já vai sendo preparada.
        SearchIndex.warm(from, CredentialStore.load(from));
        SearchKeyboard.show(from, "", text ->
                from.startActivity(new Intent(from, SearchActivity.class)
                        .putExtra(EXTRA_QUERY, text)));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        creds = CredentialStore.load(this);
        String q = getIntent().getStringExtra(EXTRA_QUERY);
        boolean known = creds != null && (CredentialStore.MODE_XTREAM.equals(creds.mode)
                || CredentialStore.MODE_M3U.equals(creds.mode));
        if (!known || q == null || q.trim().isEmpty() || q.length() > MAX_QUERY) {
            finish();
            return;
        }
        query = q.trim();

        setContentView(R.layout.activity_browse);
        ((TextView) findViewById(R.id.tv_title)).setText("Busca");
        findViewById(R.id.nav_refresh).setVisibility(View.GONE);
        findViewById(R.id.group_categories).setVisibility(View.GONE);
        tvStatus = findViewById(R.id.tv_status);
        findViewById(R.id.gv_items).setVisibility(View.GONE);
        lvResults = findViewById(R.id.lv_results);
        lvResults.setVisibility(View.VISIBLE);

        btnQuery = findViewById(R.id.btn_search_top);
        btnQuery.setVisibility(View.VISIBLE);
        btnQuery.setOnClickListener(v -> SearchKeyboard.show(this, query, text -> {
            query = text;
            startSearch();
        }));

        int width = getResources().getDisplayMetrics().widthPixels
                - 2 * getResources().getDimensionPixelSize(R.dimen.screen_pad_h);
        columns = Math.max(2, Math.min(5,
                width / getResources().getDimensionPixelSize(R.dimen.grid_col_w)));
        adapter = new RowAdapter();
        lvResults.setAdapter(adapter);
        lvResults.setItemsCanFocus(true);

        startSearch();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        run++;
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        ImageLoader.clear();
    }

    // ---------- Busca ----------

    private void startSearch() {
        final int myRun = ++run;
        final String q = query;
        final boolean skipAdult = ParentalStore.isEnabled(this);
        final Context app = getApplicationContext();
        final CredentialStore.Credentials c = creds;

        btnQuery.setText(q);
        rows.clear();
        adapter.notifyDataSetChanged();
        groups.clear();
        groups.addAll(Arrays.asList(null, null, null));
        Arrays.fill(failed, false);
        pending = KINDS.length;
        showStatus("Buscando... na primeira vez pode demorar um pouco mais.", Ui.TEXT2);

        if (CredentialStore.MODE_M3U.equals(c.mode)) {
            new Thread(() -> {
                List<SearchMatch.Ranked<XtreamApi.Item>> found = null;
                try {
                    found = M3uApi.searchAll(c.m3uUrl, q, skipAdult, LIMIT, () -> run != myRun);
                } catch (Exception e) {
                    // avisa abaixo
                }
                for (int i = 0; i < KINDS.length; i++) {
                    deliver(myRun, i, found == null ? null : found.get(i));
                }
            }).start();
            return;
        }

        for (int i = 0; i < KINDS.length; i++) {
            final int slot = i;
            final XtreamApi.Kind kind = KINDS[i];
            new Thread(() -> {
                SearchIndex.Cancel cancel = () -> run != myRun;
                SearchMatch.Ranked<XtreamApi.Item> found = null;
                try {
                    Set<String> blocked = new HashSet<>();
                    if (skipAdult) {
                        for (XtreamApi.Category cat : SearchIndex.categories(
                                app, c.server, c.user, c.pass, kind)) {
                            if (ParentalStore.isAdultCategory(cat.name)) {
                                blocked.add(cat.id);
                            }
                        }
                    }
                    found = SearchIndex.search(app, c.server, c.user, c.pass, kind, q, skipAdult,
                            blocked, LIMIT, cancel);
                } catch (IOException | RuntimeException e) {
                    // sem rede, servidor fora do ar ou resposta estranha: avisa abaixo
                }
                deliver(myRun, slot, found);
            }).start();
        }
    }

    /** Um tipo terminou (found nulo = falhou). Chamado de qualquer thread. */
    private void deliver(int myRun, int slot, SearchMatch.Ranked<XtreamApi.Item> found) {
        runOnUiThread(() -> {
            if (run != myRun || isFinishing() || isDestroyed()) {
                return;
            }
            groups.set(slot, found);
            failed[slot] = found == null;
            pending--;
            showResults();
        });
    }

    private void showResults() {
        boolean wasEmpty = rows.isEmpty();
        rows.clear();
        int found = 0;
        for (int i = 0; i < KINDS.length; i++) {
            if (groups.get(i) == null) {
                continue;
            }
            List<XtreamApi.Item> list = SearchMatch.Ranked.merge(
                    Arrays.asList(groups.get(i)), LIMIT);
            if (list.isEmpty()) {
                continue;
            }
            found += list.size();
            rows.add(GROUP_NAMES[i] + " (" + list.size() + ")");
            for (int from = 0; from < list.size(); from += columns) {
                rows.add(list.subList(from, Math.min(list.size(), from + columns)));
            }
        }

        boolean anyFailed = failed[0] || failed[1] || failed[2];
        if (pending == 0 && hasWindowFocus()) {
            SearchIndex.warm(this, creds); // renova o que estiver velho, para a próxima busca
        }
        // Só mostra quando os três terminam: assim os canais não entram por cima do que
        // a pessoa já está olhando.
        if (pending > 0) {
            rows.clear();
            adapter.notifyDataSetChanged();
            return;
        }
        adapter.notifyDataSetChanged();
        if (found == 0) {
            if (anyFailed) {
                showStatus("Não foi possível buscar. Confira a internet e o login.", Ui.ERROR);
                StatusRetry.attach(tvStatus, this::startSearch);
            } else {
                showStatus("Nada encontrado com esse nome.", Ui.TEXT2);
            }
            return;
        }
        StatusRetry.clear(tvStatus);
        tvStatus.setVisibility(View.GONE);
        if (wasEmpty) {
            lvResults.setSelection(0);
        }
        if (anyFailed) {
            Toast.makeText(this, "Parte da busca falhou.", Toast.LENGTH_SHORT).show();
        }
    }

    private void openItem(XtreamApi.Item item) {
        boolean m3u = CredentialStore.MODE_M3U.equals(creds.mode);
        if (item.kind == XtreamApi.Kind.SERIES) {
            Intent s = new Intent(this, m3u ? M3uSeriesActivity.class : SeriesActivity.class);
            s.putExtra(HomeActivity.EXTRA_ID, item.id);
            s.putExtra(HomeActivity.EXTRA_NAME, item.name);
            s.putExtra(MovieActivity.EXTRA_ICON, item.icon);
            startActivity(s);
            return;
        }
        // Filme: abre a página do filme (capa e sinopse). Canal ao vivo: toca direto.
        Intent i = new Intent(this,
                item.kind == XtreamApi.Kind.MOVIE ? MovieActivity.class : MainActivity.class);
        i.putExtra(HomeActivity.EXTRA_KIND, item.kind.name());
        i.putExtra(HomeActivity.EXTRA_ID, item.id);
        i.putExtra(HomeActivity.EXTRA_EXT, item.ext);
        i.putExtra(HomeActivity.EXTRA_NAME, item.name);
        if (item.kind == XtreamApi.Kind.MOVIE) {
            i.putExtra(MovieActivity.EXTRA_ICON, item.icon);
        }
        if (item.kind == XtreamApi.Kind.LIVE) {
            // O player troca de canal com cima e baixo. Categoria não enviada = todas.
            i.putExtra(MainActivity.EXTRA_QUEUE, true);
        }
        if (m3u) {
            i.putExtra(MainActivity.EXTRA_URL, item.url);
        }
        startActivity(i);
    }

    private void showStatus(String text, int color) {
        StatusRetry.clear(tvStatus);
        tvStatus.setTextColor(color);
        tvStatus.setText(text);
        tvStatus.setVisibility(View.VISIBLE);
    }

    private static String firstLetter(String name) {
        String s = name == null ? "" : name.trim();
        if (s.isEmpty()) {
            return "?";
        }
        return new String(Character.toChars(s.codePointAt(0))).toUpperCase();
    }

    // ---------- Adaptador ----------

    private final class RowAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public Object getItem(int position) {
            return rows.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position) instanceof String ? 0 : 1;
        }

        @Override
        public boolean isEnabled(int position) {
            return false; // quem recebe o toque é o cartão
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Object row = rows.get(position);
            if (row instanceof String) {
                TextView title = (TextView) convertView;
                if (title == null) {
                    title = new TextView(SearchActivity.this);
                    title.setTextAppearance(R.style.Asc_Section);
                    int pad = Math.round(8 * getResources().getDisplayMetrics().density);
                    title.setPadding(pad / 2, pad * 2, 0, pad);
                    if (Build.VERSION.SDK_INT >= 28) {
                        title.setAccessibilityHeading(true);
                    }
                }
                title.setText((String) row);
                return title;
            }
            LinearLayout line = (LinearLayout) convertView;
            if (line == null) {
                line = new LinearLayout(SearchActivity.this);
                LayoutInflater inflater = LayoutInflater.from(SearchActivity.this);
                for (int i = 0; i < columns; i++) {
                    View card = inflater.inflate(R.layout.item_card, line, false);
                    LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) card.getLayoutParams();
                    lp.width = 0;
                    lp.weight = 1;
                    line.addView(card);
                }
            }
            List<?> items = (List<?>) row;
            for (int i = 0; i < columns; i++) {
                View card = line.getChildAt(i);
                if (i < items.size()) {
                    bind(card, (XtreamApi.Item) items.get(i));
                    card.setVisibility(View.VISIBLE);
                } else {
                    card.setVisibility(View.INVISIBLE); // mantém a largura das colunas
                }
            }
            return line;
        }

        private void bind(View card, XtreamApi.Item item) {
            boolean live = item.kind == XtreamApi.Kind.LIVE;
            ((TextView) card.findViewById(R.id.tv_name)).setText(item.name);
            ((TextView) card.findViewById(R.id.tv_initial)).setText(firstLetter(item.name));
            ImageView logo = card.findViewById(R.id.iv_logo);
            // Logo de canal aparece inteiro; capa de filme e série preenche o cartão.
            logo.setScaleType(live ? ImageView.ScaleType.FIT_CENTER
                    : ImageView.ScaleType.CENTER_CROP);
            ImageLoader.load(logo, item.icon);
            card.setOnClickListener(v -> openItem(item));
        }
    }
}

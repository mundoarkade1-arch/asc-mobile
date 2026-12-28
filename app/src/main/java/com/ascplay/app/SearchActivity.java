package com.ascplay.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Busca em tudo: canais, filmes e séries juntos, cada cartão com o selo do tipo.
 * Os melhores resultados vêm primeiro (ver SearchMatch).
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
    private static final String[] GROUP_NAMES = {"Canais", "Filmes", "Séries"};

    private CredentialStore.Credentials creds;
    private String query = "";

    private TextView tvStatus;
    private TextView tvCount;
    private TextView btnQuery;
    private GridView gvItems;

    private final List<XtreamApi.Item> items = new ArrayList<>();
    private final List<SearchMatch.Ranked<XtreamApi.Item>> groups = new ArrayList<>();
    private final boolean[] failed = new boolean[KINDS.length];
    private int pending = 0;
    private ItemAdapter adapter;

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
        tvCount = findViewById(R.id.tv_count);
        gvItems = findViewById(R.id.gv_items);

        btnQuery = findViewById(R.id.btn_search_top);
        btnQuery.setVisibility(View.VISIBLE);
        btnQuery.setOnClickListener(v -> SearchKeyboard.show(this, query, text -> {
            query = text;
            startSearch();
        }));

        ScreenFit.fitColumns(gvItems, getResources().getDimensionPixelSize(R.dimen.grid_col_w), 5);
        adapter = new ItemAdapter();
        gvItems.setAdapter(adapter);
        gvItems.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < items.size()) {
                openItem(items.get(position));
            }
        });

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
        items.clear();
        adapter.notifyDataSetChanged();
        groups.clear();
        groups.addAll(Arrays.asList(null, null, null));
        Arrays.fill(failed, false);
        pending = KINDS.length;
        tvCount.setVisibility(View.GONE);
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
        boolean wasEmpty = items.isEmpty();
        items.clear();
        items.addAll(SearchMatch.Ranked.merge(groups, LIMIT));
        adapter.notifyDataSetChanged();

        boolean anyFailed = failed[0] || failed[1] || failed[2];
        if (pending == 0 && hasWindowFocus()) {
            SearchIndex.warm(this, creds); // renova o que estiver velho, para a próxima busca
        }
        if (items.isEmpty()) {
            tvCount.setVisibility(View.GONE);
            if (pending > 0) {
                return;
            }
            if (anyFailed) {
                showStatus("Não foi possível buscar. Confira a internet e o login.", Ui.ERROR);
                StatusRetry.attach(tvStatus, this::startSearch);
            } else {
                showStatus("Nada encontrado com esse nome.", Ui.TEXT2);
            }
            return;
        }
        StringBuilder count = new StringBuilder();
        for (int i = 0; i < KINDS.length; i++) {
            SearchMatch.Ranked<XtreamApi.Item> g = groups.get(i);
            count.append(i == 0 ? "" : " · ").append(GROUP_NAMES[i]).append(": ");
            count.append(failed[i] ? "falhou" : g == null ? "..."
                    : String.valueOf(Math.min(g.size(), LIMIT)));
        }
        tvCount.setText(count);
        tvCount.setVisibility(View.VISIBLE);
        StatusRetry.clear(tvStatus);
        tvStatus.setVisibility(View.GONE);
        if (wasEmpty) {
            gvItems.setSelection(0);
        }
        if (pending == 0 && anyFailed) {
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

    private final class ItemAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Object getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View card = convertView;
            if (card == null) {
                card = LayoutInflater.from(SearchActivity.this)
                        .inflate(R.layout.item_card, parent, false);
                card.setFocusable(false);
                card.setClickable(false);
            }
            XtreamApi.Item item = items.get(position);
            boolean live = item.kind == XtreamApi.Kind.LIVE;
            boolean movie = item.kind == XtreamApi.Kind.MOVIE;
            ((TextView) card.findViewById(R.id.tv_name)).setText(item.name);
            ((TextView) card.findViewById(R.id.tv_initial)).setText(firstLetter(item.name));
            ImageView logo = card.findViewById(R.id.iv_logo);
            // Logo de canal aparece inteiro; capa de filme e série preenche o cartão.
            logo.setScaleType(live ? ImageView.ScaleType.FIT_CENTER
                    : ImageView.ScaleType.CENTER_CROP);
            ImageLoader.load(logo, item.icon);

            TextView badge = card.findViewById(R.id.tv_badge);
            badge.setText(live ? "Ao vivo" : movie ? "Filme" : "Série");
            badge.setBackgroundTintList(ColorStateList.valueOf(
                    live ? Ui.LIVE : movie ? Ui.ACCENT : Ui.SERIES));
            badge.setVisibility(View.VISIBLE);
            return card;
        }
    }
}

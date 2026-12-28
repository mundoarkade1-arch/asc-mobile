package com.ascplay.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Navegação por categorias ("Ver mais" da página inicial; também as abas Canais, Filmes e Séries
 * do menu à esquerda).
 * Esquerda: botão "Pesquisar" fixo e, abaixo, as categorias. Direita: itens, carregados por
 * páginas de 40, só quando a seleção chega perto do fim da grade (M12: teto de segurança de
 * 5000 por categoria; antes era 400).
 * Nunca baixa a lista inteira: pede ao servidor só a página necessária.
 * Nos canais ao vivo, cada cartão mostra o programa que passa agora (EPG por canal).
 * Sobre um canal ao vivo, a tecla das três listras ou segurar o OK abre a janela com a
 * programação do canal (o que passa agora e os próximos programas).
 * Ao escolher uma série, abre a tela da série (temporadas e episódios), levando a capa do item.
 * Ao escolher um filme, abre a página do filme (MovieActivity), com capa e sinopse.
 * Ao escolher um canal ao vivo, o player pode trocar de canal com cima e baixo (R4): esta tela
 * manda EXTRA_QUEUE = true e a categoria aberta (EXTRA_QUEUE_CAT; nada = todas as categorias).
 *
 * Ordem do foco: menu, Pesquisar, categorias, itens. Esquerda na primeira coluna dos itens
 * leva o foco às categorias (Rodada 1, R3).
 *
 * Menu à esquerda (ícone e nome): ligado pelo NavBar. Troca de aba, volta à tela inicial e
 * recarrega a categoria aberta (Atualizar).
 *
 * Pesquisa (Rodada 4, R4-1): o botão "Pesquisar" (btn_search_top) fica FIXO acima da lista de
 * categorias, sempre à vista. No layout ele nasce escondido (a SearchActivity, que reaproveita
 * o mesmo layout, não o mostra); esta tela o mostra. OK nele pesquisa SÓ o tipo desta tela
 * (canais, filmes ou séries): abre o teclado de letras e, ao buscar, a tela de resultados
 * (SearchActivity). A lista de categorias NÃO tem mais a linha "Pesquisar": a posição da lista
 * é o índice em catIds/catNames.
 *
 * Controle parental (quando ligado): categorias adultas mostram um cadeado e pedem a senha
 * de 4 números para abrir. A liberação vale só para aquela categoria, enquanto a pessoa está
 * nela. Na lista "Todas as categorias", conteúdo adulto não aparece.
 */
public class BrowseActivity extends Activity {

    private static final int PAGE = 60;
    private static final int MAX_ITEMS = 5000;
    private static final int LOAD_AHEAD = 24;
    private static final int COLOR_NEUTRAL = Ui.TEXT2;
    private static final int COLOR_ERROR = Ui.ERROR;
    private static final String LOCK = "\uD83D\uDD12 ";

    private CredentialStore.Credentials creds;
    private XtreamApi.Kind kind;

    private TextView tvTitle;
    private TextView tvStatus;
    private TextView btnSearch;
    private CategoryChips lvCategories;
    private TextView btnCategories;
    private Dialog categoryDialog;
    private GridView gvItems;

    private final List<String> catIds = new ArrayList<>();
    private final List<String> catNames = new ArrayList<>();
    private final List<XtreamApi.Item> items = new ArrayList<>();
    private CategoryAdapter catAdapter;
    private ItemAdapter itemAdapter;

    // Programa de agora de cada canal já consultado nesta categoria (id do canal -> texto).
    private final Map<String, XtreamApi.Epg> nowText = new HashMap<>();
    private final Set<String> nowAsked = new HashSet<>();

    private String currentCat = null;
    private String currentName = "Todas as categorias";

    // Controle das páginas. "gen" muda a cada troca de categoria para ignorar respostas atrasadas.
    private int gen = 0;
    private boolean loading = false;
    private boolean ended = false;
    private boolean loadFailed = false;
    private boolean focusGridWhenReady = true;
    // Quantos itens o servidor já entregou (antes do filtro do controle parental)
    private int rawLoaded = 0;

    // Controle parental
    // Lista guardada no aparelho: fromCache = a categoria aberta veio dela; skipCache = "Atualizar"
    private boolean fromCache = false;
    private boolean skipCache = false;

    private boolean parentalOn = false;
    private boolean catsDone = false;
    private final Set<String> adultCatIds = new HashSet<>();
    private String adultOkId = null;
    private PinDialog pinDialog;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        creds = CredentialStore.load(this);
        try {
            kind = XtreamApi.Kind.valueOf(getIntent().getStringExtra(HomeActivity.EXTRA_KIND));
        } catch (Exception e) {
            kind = null;
        }
        if (creds == null || !CredentialStore.MODE_XTREAM.equals(creds.mode) || kind == null) {
            finish();
            return;
        }

        parentalOn = ParentalStore.isEnabled(this);

        setContentView(R.layout.activity_browse);
        tvTitle = findViewById(R.id.tv_title);
        tvStatus = findViewById(R.id.tv_status);
        btnSearch = findViewById(R.id.btn_search_top);
        lvCategories = findViewById(R.id.lv_categories);
        btnCategories = findViewById(R.id.btn_categories);
        gvItems = findViewById(R.id.gv_items);

        lvCategories.setDividerHeight(dp(6));
        gvItems.setHorizontalSpacing(dp(10));
        gvItems.setVerticalSpacing(dp(10));
        // Canais: uma coluna (cards largos). Filmes e séries: colunas conforme a largura (3 no celular)
        if (kind == XtreamApi.Kind.LIVE) {
            gvItems.setNumColumns(1);
            gvItems.setVerticalSpacing(0);
        } else {
            ScreenFit.fitColumns(gvItems, getResources().getDimensionPixelSize(R.dimen.grid_col_w), 5);
        }

        // Botão "Pesquisar" fixo: sempre à vista, acima da lista de categorias (R4-1).
        // Foco: do botão, baixo vai à lista; do alto da lista, cima volta ao botão.
        btnSearch.setVisibility(View.VISIBLE);
        btnSearch.setText("Pesquisar");
        btnSearch.setNextFocusDownId(R.id.btn_categories);
        btnCategories.setNextFocusUpId(R.id.btn_search_top);
        btnCategories.setOnClickListener(v -> openCategoryPicker());
        btnSearch.setOnClickListener(v -> SearchActivity.open(this));

        // Menu à esquerda (ícone e nome)
        NavBar.bind(this, navCurrent(), () -> refreshCurrent());

        catIds.add(null);
        catNames.add("Todos");
        catAdapter = new CategoryAdapter();
        itemAdapter = new ItemAdapter();
        lvCategories.setAdapter(catAdapter);
        gvItems.setAdapter(itemAdapter);

        // Posição da lista = índice da categoria em catIds/catNames
        lvCategories.setOnItemClickListener((parent, view, position, id) -> onCategoryClick(position));
        gvItems.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < items.size()) {
                openItem(items.get(position));
            }
        });
        gvItems.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int scrollState) {
                // nada a fazer
            }

            @Override
            public void onScroll(AbsListView view, int first, int visible, int total) {
                if (total > 0 && first + visible >= total - LOAD_AHEAD) {
                    loadPage();
                }
            }
        });

        loadCategories();
        selectCategory(0);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (pinDialog != null) {
            pinDialog.dismiss();
            pinDialog = null;
        }
        if (categoryDialog != null) {
            categoryDialog.dismiss();
            categoryDialog = null;
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        ImageLoader.clear();
        EpgCache.clear();
    }

    // ---------- Teclas: ordem do foco e programação do canal ----------

    /**
     * Com o foco na grade de itens:
     * - esquerda na primeira coluna leva o foco às categorias (ordem: menu, Pesquisar,
     *   categorias, itens);
     * - com um canal ao vivo selecionado, a tecla das três listras (menu) abre a janela da
     *   programação do canal, e OK segurado faz o mesmo (segunda via).
     * Em qualquer outro lugar, as teclas funcionam como antes.
     */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();

        if (code == KeyEvent.KEYCODE_DPAD_LEFT && gvItems != null && gvItems.hasFocus()) {
            int position = gvItems.getSelectedItemPosition();
            int columns = Math.max(1, gvItems.getNumColumns());
            if (position >= 0 && position % columns == 0) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    goToCategories();
                }
                return true;
            }
        }

        boolean okKey = code == KeyEvent.KEYCODE_DPAD_CENTER
                || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_NUMPAD_ENTER;

        if (event.getAction() == KeyEvent.ACTION_DOWN
                && ((code == KeyEvent.KEYCODE_MENU && event.getRepeatCount() == 0)
                || (okKey && event.getRepeatCount() == 1))) {
            XtreamApi.Item selected = selectedLiveItem();
            if (selected != null) {
                gvItems.setPressed(false);
                openSchedule(selected);
                return true;
            }
        }
        if (code == KeyEvent.KEYCODE_MENU && selectedLiveItem() != null) {
            return true; // a tecla das três listras não faz mais nada aqui
        }
        return super.dispatchKeyEvent(event);
    }

    /** Leva o foco à lista de categorias, já na categoria que está aberta. */
    private void goToCategories() {
        int position = catIds.indexOf(currentCat);
        if (position < 0) {
            position = 0;
        }
        btnCategories.requestFocus();
    }

    /** O canal ao vivo selecionado na grade, ou null se o foco está em outro lugar. */
    private XtreamApi.Item selectedLiveItem() {
        if (kind != XtreamApi.Kind.LIVE || gvItems == null || !gvItems.hasFocus()) {
            return null;
        }
        int position = gvItems.getSelectedItemPosition();
        if (position < 0 || position >= items.size()) {
            return null;
        }
        XtreamApi.Item item = items.get(position);
        return item.kind == XtreamApi.Kind.LIVE ? item : null;
    }

    /** Abre a janela da programação de um canal. */
    private void openSchedule(XtreamApi.Item item) {
        EpgDialog.show(this, creds.server, creds.user, creds.pass, item.id, item.name);
    }

    // ---------- Menu à esquerda ----------

    /** Qual aba do menu esta tela representa. */
    private int navCurrent() {
        switch (kind) {
            case MOVIE:
                return NavBar.MOVIE;
            case SERIES:
                return NavBar.SERIES;
            default:
                return NavBar.LIVE;
        }
    }

    /** Atualizar: recarrega a categoria que está aberta. */
    private void refreshCurrent() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        EpgCache.clear();
        skipCache = true; // daqui em diante esta tela pergunta ao servidor
        SearchIndex.expire(this);
        SearchIndex.warm(this, creds);
        int position = catIds.indexOf(currentCat);
        if (position < 0) {
            position = 0;
        }
        selectCategory(position);
    }

    // ---------- Categorias ----------

    /** O botão mostra a categoria aberta. */
    private void updateCategoryButton() {
        if (btnCategories != null) {
            btnCategories.setText("Categoria: " + currentName);
        }
    }

    /** Abre a janela com as categorias para escolher (a senha do controle parental continua valendo). */
    private void openCategoryPicker() {
        if (catNames.size() <= 1) {
            Toast.makeText(this, catsDone ? "Nenhuma categoria disponível."
                    : "Carregando categorias...", Toast.LENGTH_SHORT).show();
            return;
        }
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < catNames.size(); i++) {
            String id = catIds.get(i);
            boolean locked = parentalOn && id != null && adultCatIds.contains(id);
            labels.add(locked ? LOCK + catNames.get(i) : catNames.get(i));
        }
        int selected = catIds.indexOf(currentCat);
        if (selected < 0) {
            selected = 0;
        }
        if (categoryDialog != null) {
            categoryDialog.dismiss();
        }
        categoryDialog = CategoryPicker.show(this, "Categorias", labels, selected,
                position -> onCategoryClick(position));
    }

    private void loadCategories() {
        final String server = creds.server;
        final String user = creds.user;
        final String pass = creds.pass;
        final XtreamApi.Kind k = kind;
        final Context app = getApplicationContext();
        new Thread(() -> {
            List<XtreamApi.Category> result = null;
            try {
                result = SearchIndex.categories(app, server, user, pass, k);
            } catch (Exception e) {
                // sem rede ou resposta estranha: segue só com "Todas as categorias"
            }
            final List<XtreamApi.Category> res = result;
            runOnUiThread(() -> onCategories(res));
        }).start();
    }

    private void onCategories(List<XtreamApi.Category> res) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        if (res == null) {
            Toast.makeText(this, "Não foi possível carregar as categorias.",
                    Toast.LENGTH_SHORT).show();
        } else {
            // Ordem do provedor; categorias adultas (com cadeado e senha) vão por último.
            List<XtreamApi.Category> normal = new ArrayList<>();
            List<XtreamApi.Category> adult = new ArrayList<>();
            for (XtreamApi.Category c : res) {
                if (ParentalStore.isAdultCategory(c.name)) {
                    adult.add(c);
                } else {
                    normal.add(c);
                }
            }
            normal.addAll(adult);
            for (XtreamApi.Category c : normal) {
                catIds.add(c.id);
                catNames.add(c.name);
                if (parentalOn && ParentalStore.isAdultCategory(c.name)) {
                    adultCatIds.add(c.id);
                }
            }
            catAdapter.notifyDataSetChanged();
        }
        catsDone = true;
        // Com o controle parental ligado, a primeira página esperou as categorias chegarem.
        if (items.isEmpty() && !loading && !ended && !loadFailed) {
            loadPage();
        }
    }

    /** A pessoa escolheu uma categoria (índice em catIds). Se for adulta e trancada, pede a senha. */
    private void onCategoryClick(int position) {
        if (position < 0 || position >= catIds.size()) {
            return;
        }
        String id = catIds.get(position);
        boolean needPin = parentalOn && id != null && adultCatIds.contains(id)
                && !id.equals(adultOkId);
        if (!needPin) {
            selectCategory(position);
            return;
        }
        askPin(position);
    }

    private void askPin(final int position) {
        pinDialog = PinDialog.show(this, "Senha do controle parental",
                catNames.get(position), new PinDialog.Listener() {
                    @Override
                    public void onPin(PinDialog d, String pin) {
                        long wait = ParentalStore.lockedSeconds(BrowseActivity.this);
                        if (wait > 0) {
                            d.setMessage("Muitas tentativas. Aguarde " + wait + " segundos.", true);
                            return;
                        }
                        if (ParentalStore.check(BrowseActivity.this, pin)) {
                            d.dismiss();
                            adultOkId = catIds.get(position);
                            selectCategory(position);
                            return;
                        }
                        wait = ParentalStore.lockedSeconds(BrowseActivity.this);
                        if (wait > 0) {
                            d.setMessage("Muitas tentativas. Aguarde " + wait + " segundos.", true);
                        } else {
                            d.setMessage("Senha incorreta.", true);
                        }
                    }

                    @Override
                    public void onCancel() {
                        // saiu sem digitar a senha: continua na categoria de antes
                    }
                });
    }

    private void selectCategory(int position) {
        if (position < 0 || position >= catIds.size()) {
            return;
        }
        currentCat = catIds.get(position);
        currentName = catNames.get(position);
        lvCategories.setSelectedIndex(position);
        updateCategoryButton();

        // A liberação da senha vale só para a categoria liberada
        if (adultOkId != null && !adultOkId.equals(currentCat)) {
            adultOkId = null;
        }

        gen++;
        items.clear();
        nowText.clear();
        nowAsked.clear();
        itemAdapter.notifyDataSetChanged();
        loading = false;
        ended = false;
        loadFailed = false;
        focusGridWhenReady = true;
        rawLoaded = 0;

        tvTitle.setText(kindLabel());
        showStatus("Carregando...", COLOR_NEUTRAL);
        loadPage();
    }

    private String kindLabel() {
        switch (kind) {
            case MOVIE:
                return "Filmes";
            case SERIES:
                return "Séries";
            default:
                return "Canais ao vivo";
        }
    }

    /** Este item pode aparecer? Com o controle parental ligado, adulto fica escondido. */
    private boolean allowed(XtreamApi.Item item) {
        if (!parentalOn) {
            return true;
        }
        if (adultOkId != null && adultOkId.equals(item.categoryId)) {
            return true;
        }
        if (adultCatIds.contains(item.categoryId)) {
            return false;
        }
        // Categoria que esta tela não conhece: não dá para saber se é adulta, então esconde
        if (catIds.size() > 1 && !item.categoryId.isEmpty() && !catIds.contains(item.categoryId)) {
            return false;
        }
        return !ParentalStore.isAdultName(item.name);
    }

    // ---------- Itens, por páginas ----------

    private void loadPage() {
        if (loading || ended || loadFailed) {
            return;
        }
        // Com o controle parental ligado, espera saber quais categorias são adultas
        if (parentalOn && !catsDone) {
            return;
        }
        if (items.size() >= MAX_ITEMS) {
            ended = true;
            return;
        }
        loading = true;
        final int myGen = gen;
        final int offset = rawLoaded;
        final int want = Math.min(PAGE, MAX_ITEMS - items.size());
        final String cat = currentCat;
        final String server = creds.server;
        final String user = creds.user;
        final String pass = creds.pass;
        final XtreamApi.Kind k = kind;
        final Context app = getApplicationContext();
        // A mesma fonte do começo ao fim da categoria, para as páginas não se desencontrarem
        final boolean useCache = !skipCache && (offset == 0 || fromCache);
        new Thread(() -> {
            List<XtreamApi.Item> result = useCache
                    ? SearchIndex.page(app, server, user, k, cat, offset, want) : null;
            if (result != null && offset == 0 && result.isEmpty()) {
                result = null; // nada guardado nesta categoria: confirma no servidor
            }
            final boolean cached = result != null;
            if (!cached) {
                try {
                    result = XtreamApi.items(server, user, pass, k, cat, offset, want);
                } catch (Exception e) {
                    // sem rede, servidor fora do ar ou resposta estranha
                }
            }
            final List<XtreamApi.Item> res = result;
            runOnUiThread(() -> {
                if (myGen == gen) {
                    fromCache = cached;
                }
                onPage(myGen, res, want);
            });
        }).start();
    }

    private void onPage(int myGen, List<XtreamApi.Item> res, int want) {
        if (isFinishing() || isDestroyed() || myGen != gen) {
            return; // tela fechada ou categoria já trocada: ignora a resposta atrasada
        }
        loading = false;

        if (res == null) {
            loadFailed = true;
            if (items.isEmpty()) {
                showStatus("Não foi possível carregar. Confira a internet e o servidor.", COLOR_ERROR);
                StatusRetry.attach(tvStatus, this::refreshCurrent);
            } else {
                Toast.makeText(this, "Não foi possível carregar mais itens.",
                        Toast.LENGTH_SHORT).show();
            }
            return;
        }

        rawLoaded += res.size();
        int added = 0;
        for (XtreamApi.Item it : res) {
            if (allowed(it)) {
                items.add(it);
                added++;
            }
        }
        if (res.size() < want) {
            ended = true;
        } else if (items.size() >= MAX_ITEMS) {
            ended = true;
            Toast.makeText(this, "Limite de " + MAX_ITEMS
                    + " itens atingido. Use o Pesquisar para achar o resto.",
                    Toast.LENGTH_LONG).show();
        }
        itemAdapter.notifyDataSetChanged();

        // A página veio toda escondida pelo controle parental: busca a próxima
        if (added == 0 && !ended) {
            loadPage();
            return;
        }

        if (items.isEmpty()) {
            showStatus("Nada encontrado nesta categoria.", COLOR_NEUTRAL);
            return;
        }
        tvStatus.setVisibility(View.GONE);
        if (focusGridWhenReady) {
            focusGridWhenReady = false;
            gvItems.setSelection(0);
            gvItems.requestFocus();
        }
    }

    private void openItem(XtreamApi.Item item) {
        if (item.kind == XtreamApi.Kind.SERIES) {
            Intent s = new Intent(this, SeriesActivity.class);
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
            // R4: o player troca de canal com cima e baixo, a partir da categoria aberta.
            // Em "Todas as categorias" (currentCat nulo) não se manda categoria.
            i.putExtra(MainActivity.EXTRA_QUEUE, true);
            if (currentCat != null) {
                i.putExtra(MainActivity.EXTRA_QUEUE_CAT, currentCat);
            }
        }
        startActivity(i);
    }

    // ---------- Programa de agora (EPG) ----------

    /**
     * Preenche o card do canal: selo de qualidade e, no servidor, o programa de agora com a
     * barra de progresso e o A SEGUIR. Pede o guia ao servidor uma única vez por canal.
     */
    private void bindLive(final XtreamApi.Item item, final View card) {
        final TextView now = card.findViewById(R.id.tv_now);
        ChannelRow.bind(card, item.name);
        now.setTag(item.id);
        if (nowText.containsKey(item.id)) {
            ChannelRow.showEpg(card, nowText.get(item.id), item.name, categoryOf(item));
            return;
        }
        if (!nowAsked.add(item.id)) {
            return; // já pedido: a resposta vai preencher o card quando chegar
        }
        final int myGen = gen;
        EpgCache.get(creds.server, creds.user, creds.pass, item.id, epg -> {
            if (isFinishing() || isDestroyed() || myGen != gen) {
                return;
            }
            nowText.put(item.id, epg);
            if (item.id.equals(now.getTag())) {
                ChannelRow.showEpg(card, epg, item.name, categoryOf(item));
            } else {
                itemAdapter.notifyDataSetChanged();
            }
        });
    }

    private String categoryOf(XtreamApi.Item item) {
        int index = catIds.indexOf(item.categoryId);
        return index > 0 ? catNames.get(index) : "";
    }

    // ---------- Ajudas ----------

    private void showStatus(String text, int color) {
        StatusRetry.clear(tvStatus);
        tvStatus.setTextColor(color);
        tvStatus.setText(text);
        tvStatus.setVisibility(View.VISIBLE);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static String firstLetter(String name) {
        String s = name == null ? "" : name.trim();
        if (s.isEmpty()) {
            return "?";
        }
        return new String(Character.toChars(s.codePointAt(0))).toUpperCase();
    }

    // ---------- Adaptadores (reaproveitam as linhas ao rolar) ----------

    /** Posição da lista = índice da categoria em catIds/catNames. */
    private final class CategoryAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return catNames.size();
        }

        @Override
        public Object getItem(int position) {
            return catNames.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            TextView tv;
            if (convertView == null) {
                tv = (TextView) LayoutInflater.from(BrowseActivity.this)
                        .inflate(R.layout.item_category, parent, false);
                // Quem controla a seleção e o clique é a própria lista.
                tv.setFocusable(false);
                tv.setClickable(false);
            } else {
                tv = (TextView) convertView;
            }
            String id = catIds.get(position);
            boolean locked = parentalOn && id != null && adultCatIds.contains(id);
            tv.setText(locked ? LOCK + catNames.get(position) : catNames.get(position));
            return tv;
        }
    }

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
                card = LayoutInflater.from(BrowseActivity.this)
                        .inflate(kind == XtreamApi.Kind.LIVE ? R.layout.item_channel
                                : R.layout.item_card, parent, false);
                card.setFocusable(false);
                card.setClickable(false);
            }
            XtreamApi.Item item = items.get(position);
            ((TextView) card.findViewById(R.id.tv_name)).setText(item.name);
            ((TextView) card.findViewById(R.id.tv_initial)).setText(firstLetter(item.name));
            ImageLoader.load((ImageView) card.findViewById(R.id.iv_logo), item.icon);

            if (item.kind == XtreamApi.Kind.LIVE) {
                bindLive(item, card);
            } else {
                TextView now = card.findViewById(R.id.tv_now);
                now.setTag(null);
                now.setVisibility(View.GONE);
            }
            return card;
        }
    }
}

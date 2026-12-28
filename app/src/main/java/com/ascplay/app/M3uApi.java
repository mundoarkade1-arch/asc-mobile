package com.ascplay.app;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Lê uma lista M3U e separa canais ao vivo, filmes e séries.
 *
 * Economia de memória: a lista é lida aos poucos (linha por linha) e a leitura PARA
 * assim que acha o que foi pedido. A lista inteira nunca fica na memória.
 * Para listas gigantes, a leitura também para depois de 200 MB ou de 1 minuto e devolve
 * o que já achou.
 *
 * Funções públicas:
 * - sample: os primeiros itens de cada tipo (página inicial).
 * - categories: os nomes das categorias de um tipo ("Ver mais").
 * - page: uma página de itens de um tipo, de uma categoria ou de todas ("Ver mais").
 * - episodes: os episódios de UMA série, achados pelo título (tela da série).
 * - search: os itens de um tipo cujo nome combina com o que a pessoa digitou (busca).
 * - searchAll: busca canais, filmes e séries numa leitura só.
 *
 * Faz acesso à rede: NUNCA chamar na thread principal.
 * Os endereços dos vídeos costumam conter usuário e senha: nunca mostrar nem registrar em log.
 */
public final class M3uApi {

    /** Primeiros itens de cada tipo, na ordem em que aparecem na lista. */
    public static final class Sample {
        public final List<XtreamApi.Item> live = new ArrayList<>();
        public final List<XtreamApi.Item> movie = new ArrayList<>();
        public final List<XtreamApi.Item> series = new ArrayList<>();
    }

    /**
     * Um episódio de série da lista M3U. "season" é a temporada e "number" o número do
     * episódio (1 e 0 quando o nome não diz). "url" é o endereço direto do vídeo e costuma
     * conter usuário e senha: nunca mostrar nem registrar em log.
     */
    public static final class Episode {
        public final String title;
        public final int season;
        public final int number;
        public final String url;

        Episode(String title, int season, int number, String url) {
            this.title = title;
            this.season = season;
            this.number = number;
            this.url = url;
        }
    }

    /** Recebe cada item da lista. Devolve false para parar a leitura. */
    private interface Visitor {
        boolean entry(String url, String group, String name, String icon, String tvgId,
                      int counter);
    }

    /** Uma tarefa que lê a lista já aberta. */
    private interface Job {
        void run(Reader reader) throws IOException;
    }

    /** Uma tarefa que recebe os bytes da lista, direto da internet. */
    private interface Raw {
        void run(InputStream in) throws IOException;
    }

    private static final int TIMEOUT_MS = 15000;
    private static final int MAX_REDIRECTS = 5;
    private static final long MAX_BYTES = 200L * 1024L * 1024L;
    private static final long MAX_SECONDS = 60L;
    private static final int MAX_LINE = 4096;
    private static final int MAX_NAME = 200;
    private static final int MAX_CATEGORIES = 3000;
    private static final int MAX_EPISODES = 500;
    private static final String USER_AGENT = "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    private static final Pattern ATTR = Pattern.compile("([\\w-]+)=\"([^\"]*)\"");
    private static final Pattern EP = Pattern.compile(
            "\\bS\\d{1,2}\\s?E\\d{1,3}\\b|\\bT\\d{1,2}\\s?E\\d{1,3}\\b|\\b\\d{1,2}x\\d{2,3}\\b|temporada",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SEASON_EP = Pattern.compile(
            "\\b[ST](\\d{1,2})\\s?E(\\d{1,3})\\b|\\b(\\d{1,2})x(\\d{2,3})\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern VIDEO_EXT = Pattern.compile(
            "\\.(mp4|mkv|avi|mov|wmv|flv|mpg|mpeg|webm)$");
    private static final Pattern LIVE_EXT = Pattern.compile("\\.(m3u8|ts)$");
    private static final Pattern G_SERIES = Pattern.compile(
            "s[e\u00e9]ries?|novelas?|animes?|doramas?|temporada");
    private static final Pattern G_LIVE = Pattern.compile(
            "canais|canal|24\\s?h|ao vivo|live|\\btv\\b|esporte|abertos|not[i\u00ed]cias");
    private static final Pattern G_MOVIE = Pattern.compile(
            "filmes?|movies?|\\bvod\\b|cine|lan[c\u00e7]amentos?");
    private static final Pattern SERIES_TITLE = Pattern.compile(
            "\\s*[-\u2013]?\\s*[ST]\\d{1,2}\\s?E\\d{1,3}.*$|\\s*[-\u2013]?\\s*\\d{1,2}x\\d{2,3}.*$",
            Pattern.CASE_INSENSITIVE);

    private M3uApi() {
    }

    // ---------- Lista guardada na memória ----------

    // Comprimida, ocupa cerca de um décimo do tamanho. Em disco só criptografada (M3uDisk),
    // porque os endereços da lista levam usuário e senha.
    private static final long CACHE_MS = 6L * 60L * 60L * 1000L;
    private static final long RETRY_MS = 30L * 60L * 1000L;
    private static final int MAX_CACHE_BYTES = 32 * 1024 * 1024;

    private static final class Cached {
        final String url;
        final byte[] gzip; // null = não coube ou falhou; espera RETRY_MS para tentar de novo
        final long at = System.currentTimeMillis();

        Cached(String url, byte[] gzip) {
            this.url = url;
            this.gzip = gzip;
        }
    }

    private static volatile Cached cached;
    private static final Object DOWNLOAD = new Object();

    static void clearCache() {
        cached = null;
    }

    static byte[] cachedList(String url) {
        return fromCache(url);
    }

    static void putCache(String url, byte[] gzip) {
        cached = new Cached(url, gzip);
    }

    private static byte[] fromCache(String url) {
        Cached c = cached;
        return c != null && c.gzip != null && c.url.equals(url)
                && System.currentTimeMillis() - c.at < CACHE_MS ? c.gzip : null;
    }

    /**
     * Baixa a lista inteira uma vez para a memória. Se já está lá, volta na hora; se outro
     * está baixando, espera por ele. Falha em silêncio: quem lê vai direto à internet.
     * NUNCA chamar na thread principal.
     */
    static void cache(String m3uUrl, BooleanSupplier cancelled) {
        if (m3uUrl == null) {
            return;
        }
        String url = m3uUrl.trim();
        synchronized (DOWNLOAD) {
            Cached c = cached;
            if (fromCache(url) != null || (c != null && c.gzip == null && c.url.equals(url)
                    && System.currentTimeMillis() - c.at < RETRY_MS)) {
                return;
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            boolean[] stopped = {false};
            try {
                download(url, in -> {
                    long deadline = System.nanoTime() + MAX_SECONDS * 1000000000L;
                    try (GZIPOutputStream zip = new GZIPOutputStream(bytes)) {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) >= 0) {
                            if (cancelled.getAsBoolean()) {
                                stopped[0] = true;
                                return;
                            }
                            zip.write(buf, 0, n);
                            if (bytes.size() > MAX_CACHE_BYTES || System.nanoTime() > deadline) {
                                throw new IOException("grande demais");
                            }
                        }
                    }
                });
                if (!stopped[0]) {
                    cached = new Cached(url, bytes.toByteArray());
                }
            } catch (IOException | OutOfMemoryError e) {
                cached = new Cached(url, null);
            }
        }
    }

    // ---------- Chamadas públicas ----------

    /**
     * Devolve até "limit" itens de cada tipo (canais, filmes e séries), lendo a lista só até
     * achar o suficiente. Séries são agrupadas pelo título (sem "S01E03"): um item por série.
     * Se hideAdult for verdadeiro, itens adultos (pelo nome ou pela categoria) são pulados.
     */
    public static Sample sample(String m3uUrl, int limit, boolean hideAdult) throws IOException {
        final Sample out = new Sample();
        try {
            readList(m3uUrl, reader -> scan(reader, out, limit, hideAdult));
        } catch (IOException e) {
            // Lista enorme ou conexão que caiu no meio: se já achamos algo, mostra o que deu.
            if (out.live.isEmpty() && out.movie.isEmpty() && out.series.isEmpty()) {
                throw e;
            }
        }
        return out;
    }

    /**
     * Devolve os nomes das categorias (group-title) que têm itens do tipo pedido, na ordem
     * em que aparecem na lista. Lê a lista até o fim (ou até 200 MB ou 1 minuto) e guarda
     * só os nomes das categorias, nunca os itens.
     */
    public static List<String> categories(String m3uUrl, XtreamApi.Kind kind)
            throws IOException {
        final List<String> out = new ArrayList<>();
        final HashSet<String> seen = new HashSet<>();
        cache(m3uUrl, () -> false); // lê a lista toda de qualquer jeito: já fica guardada
        try {
            readList(m3uUrl, reader -> walk(reader, (url, grp, name, icon, tvgId, counter) -> {
                if (classify(url, grp, name) == kind && seen.add(grp)) {
                    out.add(cut(grp));
                }
                return out.size() < MAX_CATEGORIES;
            }));
        } catch (IOException e) {
            if (out.isEmpty()) {
                throw e;
            }
        }
        return out;
    }

    /**
     * Devolve uma página de itens do tipo pedido. Se "group" for null, vale qualquer categoria.
     * Pula os primeiros "offset" itens (que já foram mostrados) e devolve até "limit".
     * Se skipAdult for verdadeiro, itens adultos (pelo nome ou pela categoria) são pulados
     * e NÃO contam no "offset". Séries vêm agrupadas pelo título, um item por série.
     * A lista é lida desde o começo a cada chamada, mas só uma página fica na memória.
     */
    public static List<XtreamApi.Item> page(String m3uUrl, XtreamApi.Kind kind, String group,
                                            int offset, int limit, boolean skipAdult)
            throws IOException {
        final List<XtreamApi.Item> out = new ArrayList<>();
        final HashSet<String> seenSeries = new HashSet<>();
        final int[] skipped = {0};
        try {
            readList(m3uUrl, reader -> walk(reader, (url, grp, name, icon, tvgId, counter) -> {
                if (classify(url, grp, name) != kind) {
                    return true;
                }
                if (group != null && !group.equals(grp)) {
                    return true;
                }
                if (skipAdult && (ParentalStore.isAdultCategory(grp)
                        || ParentalStore.isAdultName(name))) {
                    return true;
                }
                String shownName = name;
                if (kind == XtreamApi.Kind.SERIES) {
                    shownName = seriesTitle(name);
                    if (!seenSeries.add(shownName.toLowerCase(Locale.ROOT))) {
                        return true;
                    }
                }
                if (skipped[0] < offset) {
                    skipped[0]++;
                    return true;
                }
                if (kind == XtreamApi.Kind.SERIES) {
                    // Série: sem endereço próprio. Os episódios são buscados quando a série abrir.
                    out.add(new XtreamApi.Item(kind, String.valueOf(counter), cut(shownName),
                            icon, grp, "", ""));
                } else {
                    out.add(new XtreamApi.Item(kind, String.valueOf(counter), cut(shownName),
                            icon, grp, tvgId, "", url));
                }
                return out.size() < limit;
            }));
        } catch (IOException e) {
            if (out.isEmpty()) {
                throw e;
            }
        }
        return out;
    }

    /**
     * Devolve os episódios de UMA série, achados lendo a lista e juntando os itens de série
     * cujo título (sem "S01E03") é igual a "seriesName". No máximo 500 episódios, na ordem em
     * que aparecem na lista. Só os episódios dessa série ficam na memória.
     * A tela da série só abre a partir de itens que já passaram pelo controle parental,
     * por isso aqui não se repete essa conferência.
     */
    public static List<Episode> episodes(String m3uUrl, String seriesName) throws IOException {
        final List<Episode> out = new ArrayList<>();
        final String wanted = seriesName == null ? ""
                : cut(seriesName.trim()).toLowerCase(Locale.ROOT);
        if (wanted.isEmpty()) {
            return out;
        }
        try {
            readList(m3uUrl, reader -> walk(reader, (url, grp, name, icon, tvgId, counter) -> {
                if (classify(url, grp, name) != XtreamApi.Kind.SERIES) {
                    return true;
                }
                String title = cut(seriesTitle(name)).toLowerCase(Locale.ROOT);
                if (!title.equals(wanted)) {
                    return true;
                }
                int season = 1;
                int number = 0;
                Matcher m = SEASON_EP.matcher(name);
                if (m.find()) {
                    String s = m.group(1) != null ? m.group(1) : m.group(3);
                    String e = m.group(2) != null ? m.group(2) : m.group(4);
                    season = parseIntSafe(s, 1);
                    number = parseIntSafe(e, 0);
                }
                out.add(new Episode(cut(name), season, number, url));
                return out.size() < MAX_EPISODES;
            }));
        } catch (IOException e) {
            if (out.isEmpty()) {
                throw e;
            }
        }
        return out;
    }

    /**
     * Busca por nome nos três tipos de uma vez, lendo a lista UMA vez só.
     * Devolve um grupo por tipo, na ordem canais, filmes, séries. Se a leitura falhar no meio
     * depois de achar algo, termina sem erro. NUNCA chamar na thread principal.
     */
    static List<SearchMatch.Ranked<XtreamApi.Item>> searchAll(String m3uUrl, String query,
            boolean skipAdult, int limit, BooleanSupplier cancelled) throws IOException {
        final String q = SearchMatch.normalize(query);
        final String[] words = q.split(" ");
        final XtreamApi.Kind[] kinds = {XtreamApi.Kind.LIVE, XtreamApi.Kind.MOVIE,
                XtreamApi.Kind.SERIES};
        final List<SearchMatch.Ranked<XtreamApi.Item>> out = new ArrayList<>();
        for (int i = 0; i < kinds.length; i++) {
            out.add(new SearchMatch.Ranked<>(limit));
        }
        final HashSet<String> seenSeries = new HashSet<>();
        cache(m3uUrl, cancelled);
        try {
            readList(m3uUrl, reader -> walk(reader, (url, grp, name, icon, tvgId, counter) -> {
                if (cancelled.getAsBoolean()) {
                    return false;
                }
                // Filtro rápido: se o nome completo não serve, nenhum tipo serve.
                String full = SearchMatch.normalize(name);
                boolean fuzzy = out.get(0).wantsFuzzy() || out.get(1).wantsFuzzy()
                        || out.get(2).wantsFuzzy();
                if (SearchMatch.score(full, q, words, fuzzy) == SearchMatch.NO) {
                    return true;
                }
                XtreamApi.Kind kind = classify(url, grp, name);
                int slot = kind == XtreamApi.Kind.LIVE ? 0 : kind == XtreamApi.Kind.MOVIE ? 1 : 2;
                SearchMatch.Ranked<XtreamApi.Item> group = out.get(slot);
                String shown = kind == XtreamApi.Kind.SERIES ? seriesTitle(name) : name;
                int score = SearchMatch.score(SearchMatch.normalize(shown), q, words,
                        group.wantsFuzzy());
                if (score == SearchMatch.NO || (skipAdult && (ParentalStore.isAdultCategory(grp)
                        || ParentalStore.isAdultName(name)))) {
                    return true;
                }
                if (kind == XtreamApi.Kind.SERIES) {
                    if (!seenSeries.add(shown.toLowerCase(Locale.ROOT))) {
                        return true;
                    }
                    // Série: sem endereço próprio. Os episódios são buscados quando a série abrir.
                    group.add(score, new XtreamApi.Item(kind, String.valueOf(counter), cut(shown),
                            icon, grp, "", ""));
                } else {
                    group.add(score, new XtreamApi.Item(kind, String.valueOf(counter), cut(shown),
                            icon, grp, tvgId, "", url));
                }
                return true;
            }));
        } catch (IOException e) {
            if (out.get(0).size() + out.get(1).size() + out.get(2).size() == 0) {
                throw e;
            }
        }
        return out;
    }

    // ---------- Leitura da lista ----------

    /** Entrega a leitura à tarefa: da memória, se a lista está guardada; senão da internet. */
    private static void readList(String m3uUrl, Job job) throws IOException {
        if (m3uUrl == null || !isHttp(m3uUrl.trim())) {
            throw new IOException("endereco");
        }
        byte[] gzip = fromCache(m3uUrl.trim());
        if (gzip != null) {
            job.run(new InputStreamReader(new GZIPInputStream(new ByteArrayInputStream(gzip)),
                    StandardCharsets.UTF_8));
            return;
        }
        download(m3uUrl.trim(), in -> job.run(new InputStreamReader(in, StandardCharsets.UTF_8)));
    }

    /** Abre a lista na internet, entrega os bytes à tarefa e fecha tudo no fim. */
    private static void download(String url, Raw job) throws IOException {
        if (!isHttp(url)) {
            throw new IOException("endereco");
        }
        HttpURLConnection conn = open(url);
        try {
            int code = conn.getResponseCode();
            if (code != 200) {
                throw new IOException("resposta " + code);
            }
            try (InputStream in = new LimitedStream(conn.getInputStream(), MAX_BYTES)) {
                job.run(in);
            }
        } finally {
            conn.disconnect();
        }
    }

    /** Página inicial: separa os itens por tipo e para quando cada tipo chega no limite. */
    private static void scan(Reader reader, final Sample out, final int limit,
                             final boolean hideAdult) throws IOException {
        final HashSet<String> seenSeries = new HashSet<>();
        walk(reader, (url, group, name, icon, tvgId, counter) -> {
            XtreamApi.Kind kind = classify(url, group, name);
            List<XtreamApi.Item> target;
            if (kind == XtreamApi.Kind.LIVE) {
                target = out.live;
            } else if (kind == XtreamApi.Kind.MOVIE) {
                target = out.movie;
            } else {
                target = out.series;
            }
            if (target.size() >= limit) {
                return true;
            }
            if (hideAdult && (ParentalStore.isAdultCategory(group)
                    || ParentalStore.isAdultName(name))) {
                return true;
            }

            if (kind == XtreamApi.Kind.SERIES) {
                String seriesName = seriesTitle(name);
                if (!seenSeries.add(seriesName.toLowerCase(Locale.ROOT))) {
                    return true;
                }
                // Série: sem endereço próprio. Os episódios são buscados na lista quando a série abrir.
                target.add(new XtreamApi.Item(kind, String.valueOf(counter), cut(seriesName),
                        icon, group, "", ""));
            } else {
                target.add(new XtreamApi.Item(kind, String.valueOf(counter), cut(name),
                        icon, group, tvgId, "", url));
            }

            // Continua lendo enquanto algum tipo ainda não chegou no limite
            return !(out.live.size() >= limit && out.movie.size() >= limit
                    && out.series.size() >= limit);
        });
    }

    /**
     * Lê a lista linha por linha e entrega cada item ao "visitor". Para quando o visitor
     * devolver false, quando a lista acabar ou quando passar de 1 minuto.
     */
    private static void walk(Reader reader, Visitor visitor) throws IOException {
        long deadline = System.nanoTime() + MAX_SECONDS * 1000000000L;
        Lines lines = new Lines(reader);
        StringBuilder sb = new StringBuilder();

        boolean have = false;
        String name = "";
        String logo = "";
        String group = "";
        String tvgId = "";
        int counter = 0;
        int count = 0;

        while (lines.next(sb)) {
            if ((++count & 1023) == 0 && System.nanoTime() > deadline) {
                return;
            }
            String line = sb.toString().trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("#EXTINF")) {
                int comma = line.lastIndexOf(',');
                String head = comma > 0 ? line.substring(0, comma) : line;
                String title = comma >= 0 ? line.substring(comma + 1).trim() : "";
                String tvgName = "";
                logo = "";
                group = "";
                tvgId = "";
                Matcher m = ATTR.matcher(head);
                while (m.find()) {
                    String key = m.group(1).toLowerCase(Locale.ROOT);
                    String value = m.group(2).trim();
                    if ("tvg-logo".equals(key)) {
                        logo = value;
                    } else if ("group-title".equals(key)) {
                        group = value;
                    } else if ("tvg-id".equals(key)) {
                        tvgId = value;
                    } else if ("tvg-name".equals(key)) {
                        tvgName = value;
                    }
                }
                name = title.isEmpty() ? tvgName : title;
                if (group.isEmpty()) {
                    group = "Outros";
                }
                have = true;
                continue;
            }
            if (line.charAt(0) == '#' || !have) {
                continue;
            }
            have = false;
            if (!isHttp(line) || name.isEmpty()) {
                continue;
            }
            counter++;

            String icon = isHttp(logo) ? logo : "";
            if (!visitor.entry(line, group, name, icon, tvgId, counter)) {
                return;
            }
        }
    }

    /** Decide se o item é canal ao vivo, filme ou série (mesmas regras do app original). */
    static XtreamApi.Kind classify(String url, String group, String name) {
        String path = url;
        int q = path.indexOf('?');
        if (q >= 0) {
            path = path.substring(0, q);
        }
        path = path.toLowerCase(Locale.ROOT);
        String g = group.toLowerCase(Locale.ROOT);

        if (path.contains("/series/")) {
            return XtreamApi.Kind.SERIES;
        }
        if (path.contains("/movie/")) {
            return XtreamApi.Kind.MOVIE;
        }
        if (path.contains("/live/")) {
            return XtreamApi.Kind.LIVE;
        }
        boolean episodeLike = EP.matcher(name).find() || G_SERIES.matcher(g).find();
        if (VIDEO_EXT.matcher(path).find()) {
            return episodeLike ? XtreamApi.Kind.SERIES : XtreamApi.Kind.MOVIE;
        }
        if (LIVE_EXT.matcher(path).find()) {
            return XtreamApi.Kind.LIVE;
        }
        if (G_LIVE.matcher(g).find()) {
            return XtreamApi.Kind.LIVE;
        }
        if (episodeLike) {
            return XtreamApi.Kind.SERIES;
        }
        if (G_MOVIE.matcher(g).find()) {
            return XtreamApi.Kind.MOVIE;
        }
        return XtreamApi.Kind.LIVE;
    }

    /** Tira "S01E03", "T1 E5" ou "1x05" do fim do nome, deixando só o título da série. */
    static String seriesTitle(String name) {
        String t = SERIES_TITLE.matcher(name).replaceFirst("").trim();
        return t.isEmpty() ? name : t;
    }

    // ---------- Ajudas ----------

    private static boolean isHttp(String s) {
        return s != null && (s.regionMatches(true, 0, "http://", 0, 7)
                || s.regionMatches(true, 0, "https://", 0, 8));
    }

    private static String cut(String s) {
        return s.length() > MAX_NAME ? s.substring(0, MAX_NAME) : s;
    }

    private static int parseIntSafe(String s, int fallback) {
        if (s == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** Abre o endereço seguindo redirecionamentos (inclusive de http para https). */
    private static HttpURLConnection open(String address) throws IOException {
        URL url = new URL(address);
        for (int i = 0; i <= MAX_REDIRECTS; i++) {
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null || location.isEmpty()) {
                    throw new IOException("redirecionamento sem destino");
                }
                // IPTV: muitos servidores só têm http, e links curtos em https costumam mandar
                // para um servidor http. Por isso https -> http É permitido (decisão do dono).
                url = new URL(url, location);
                String protocol = url.getProtocol();
                if (!"http".equals(protocol) && !"https".equals(protocol)) {
                    throw new IOException("redirecionamento invalido");
                }
                continue;
            }
            return conn;
        }
        throw new IOException("redirecionamentos demais");
    }

    /** Lê linha por linha. Linhas maiores que o limite são cortadas (o resto é descartado). */
    private static final class Lines {
        private final Reader reader;
        private final char[] buf = new char[8192];
        private int len = 0;
        private int pos = 0;

        Lines(Reader reader) {
            this.reader = reader;
        }

        /** Põe a próxima linha em sb. Devolve false quando a lista acabou. */
        boolean next(StringBuilder sb) throws IOException {
            sb.setLength(0);
            boolean any = false;
            while (true) {
                if (pos >= len) {
                    len = reader.read(buf, 0, buf.length);
                    pos = 0;
                    if (len < 0) {
                        len = 0;
                        return any;
                    }
                    if (len == 0) {
                        continue;
                    }
                }
                while (pos < len) {
                    char c = buf[pos++];
                    any = true;
                    if (c == '\n') {
                        return true;
                    }
                    if (c != '\r' && sb.length() < MAX_LINE) {
                        sb.append(c);
                    }
                }
            }
        }
    }

    /** Corta a leitura se a resposta passar do limite de bytes. */
    private static final class LimitedStream extends FilterInputStream {
        private long left;

        LimitedStream(InputStream in, long max) {
            super(in);
            this.left = max;
        }

        @Override
        public int read() throws IOException {
            if (left <= 0) {
                throw new IOException("resposta grande demais");
            }
            int b = super.read();
            if (b >= 0) {
                left--;
            }
            return b;
        }

        @Override
        public int read(byte[] buf, int off, int len) throws IOException {
            if (left <= 0) {
                throw new IOException("resposta grande demais");
            }
            int n = super.read(buf, off, (int) Math.min(len, left));
            if (n > 0) {
                left -= n;
            }
            return n;
        }
    }
}

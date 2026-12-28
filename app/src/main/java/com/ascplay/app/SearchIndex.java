package com.ascplay.app;

import android.content.Context;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * M11c: índice de busca em ARQUIVO (servidor Xtream).
 *
 * A primeira busca de um tipo (canais, filmes ou séries) lê a lista do servidor uma vez
 * e grava um arquivo de texto no armazenamento do app (pasta de cache), uma linha por item.
 * As buscas seguintes leem só esse arquivo, sem baixar nada. Depois de TTL_MS o arquivo
 * é refeito sozinho.
 *
 * Memória: nada fica na RAM; cada linha é escrita ou lida e esquecida.
 * Segurança: o nome do arquivo é o SHA-1 de servidor + usuário + tipo (a senha não entra e
 * nenhum endereço aparece em texto). O arquivo guarda só nome, capa, ids e extensão.
 *
 * Faz acesso a disco e rede: NUNCA chamar na thread principal.
 */
public final class SearchIndex {

    /** Dá para pedir o cancelamento enquanto o índice é montado. */
    public interface Cancel {
        boolean isCancelled();
    }

    /** Validade do índice: 6 horas. Para mudar, mude só este número. */
    private static final long TTL_MS = 6L * 60L * 60L * 1000L;
    /** Teto de itens e de tamanho do arquivo. */
    private static final int MAX_ITEMS = 400000;
    private static final long MAX_FILE_BYTES = 120L * 1024L * 1024L;
    private static final String DIR = "search_index";
    private static final String SEP = "\t";

    private SearchIndex() {
    }

    /**
     * Busca por nome no índice de um tipo, montando-o antes se não existir. Um índice velho é
     * usado assim mesmo (resposta na hora); warm() o renova depois.
     * Itens das categorias em "blockedCategories" (ou com nome adulto, se skipAdult) ficam fora.
     */
    static SearchMatch.Ranked<XtreamApi.Item> search(Context ctx, String server, String user,
            String pass, XtreamApi.Kind kind, String query, boolean skipAdult,
            Set<String> blockedCategories, int limit, Cancel cancel) throws IOException {
        SearchMatch.Ranked<XtreamApi.Item> out = new SearchMatch.Ranked<>(limit);
        String q = SearchMatch.normalize(query);
        if (q.isEmpty()) {
            return out;
        }
        String[] words = q.split(" ");
        File file = fileFor(ctx, server, user, kind);
        if (!file.exists() || file.length() == 0) {
            try {
                build(file, server, user, pass, kind, cancel);
            } catch (IOException indexError) {
                // Não deu para gravar o índice (lista enorme ou pouco espaço): procura direto
                // no servidor, sem arquivo.
                XtreamApi.streamAll(server, user, pass, kind, item -> {
                    int score = SearchMatch.score(SearchMatch.normalize(item.name), q, words,
                            out.wantsFuzzy());
                    if (score != SearchMatch.NO && !blockedCategories.contains(item.categoryId)
                            && !(skipAdult && ParentalStore.isAdultName(item.name))) {
                        out.add(score, item);
                    }
                    return cancel == null || !cancel.isCancelled();
                });
                return out;
            }
        }
        if ((cancel != null && cancel.isCancelled()) || !file.exists()) {
            return out;
        }
        try (BufferedReader in = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8), 65536)) {
            int count = 0;
            String line;
            while ((line = in.readLine()) != null) {
                if ((++count & 1023) == 0 && cancel != null && cancel.isCancelled()) {
                    break;
                }
                // O nome já normalizado é o último campo: só separa os campos quando serve.
                int lastTab = line.lastIndexOf('\t');
                if (lastTab < 0) {
                    continue;
                }
                int score = SearchMatch.score(line.substring(lastTab + 1), q, words,
                        out.wantsFuzzy());
                if (score == SearchMatch.NO) {
                    continue;
                }
                String[] f = line.split(SEP, -1);
                if (f.length < 7 || (skipAdult && ParentalStore.isAdultName(f[5]))
                        || blockedCategories.contains(f[2])) {
                    continue;
                }
                out.add(score, new XtreamApi.Item(kind, f[0], f[5], f[1], f[2], f[3], f[4]));
            }
        }
        return out;
    }

    // ---------- Lista guardada: telas abrem na hora (como no app da TV) ----------

    /**
     * Uma página de itens direto do arquivo, sem rede. categoryId nulo = todas.
     * Devolve null quando ainda não há nada guardado (quem chamou busca no servidor).
     * Um arquivo velho vale assim mesmo: warm() o renova em segundo plano.
     */
    static List<XtreamApi.Item> page(Context ctx, String server, String user, XtreamApi.Kind kind,
                                     String categoryId, int offset, int limit) {
        File file = fileFor(ctx, server, user, kind);
        if (!file.exists() || file.length() == 0) {
            return null;
        }
        String wanted = categoryId == null ? null : SEP + categoryId + SEP;
        List<XtreamApi.Item> out = new ArrayList<>();
        try (BufferedReader in = reader(file)) {
            int skipped = 0;
            String line;
            while (out.size() < limit && (line = in.readLine()) != null) {
                if (wanted != null && !line.contains(wanted)) {
                    continue;
                }
                String[] f = line.split(SEP, -1);
                if (f.length < 7 || (categoryId != null && !categoryId.equals(f[2]))) {
                    continue;
                }
                if (skipped < offset) {
                    skipped++;
                    continue;
                }
                out.add(new XtreamApi.Item(kind, f[0], f[5], f[1], f[2], f[3], f[4]));
            }
        } catch (IOException e) {
            return null;
        }
        return out;
    }

    /** Categorias guardadas; na primeira vez busca no servidor e guarda. */
    static List<XtreamApi.Category> categories(Context ctx, String server, String user,
            String pass, XtreamApi.Kind kind) throws IOException {
        File file = categoryFile(fileFor(ctx, server, user, kind));
        if (file.exists() && file.length() > 0) {
            List<XtreamApi.Category> out = new ArrayList<>();
            try (BufferedReader in = reader(file)) {
                String line;
                while ((line = in.readLine()) != null) {
                    int tab = line.indexOf('\t');
                    if (tab > 0) {
                        out.add(new XtreamApi.Category(line.substring(0, tab),
                                line.substring(tab + 1)));
                    }
                }
            }
            return out;
        }
        List<XtreamApi.Category> fresh = XtreamApi.categories(server, user, pass, kind);
        saveCategories(file, fresh);
        return fresh;
    }

    /** Falhar em guardar não é erro: só fica sem o atalho. */
    private static void saveCategories(File file, List<XtreamApi.Category> list) {
        File dir = file.getParentFile();
        if (list.isEmpty() || dir == null || (!dir.exists() && !dir.mkdirs() && !dir.exists())) {
            return;
        }
        File tmp = new File(file.getPath() + ".tmp" + Thread.currentThread().getId());
        try (BufferedWriter out = new BufferedWriter(
                new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8))) {
            for (XtreamApi.Category c : list) {
                out.write(c.id + SEP + clean(c.name) + "\n");
            }
        } catch (IOException e) {
            tmp.delete();
            return;
        }
        if (!tmp.renameTo(file)) {
            tmp.delete();
        }
    }

    // ---------- Preparo em segundo plano ----------

    /** Muda a cada stopWarm(): o preparo que estava rodando percebe e para. */
    private static volatile int warmRun = 0;
    private static Thread warming;

    /**
     * Deixa canais, filmes e séries prontos no aparelho antes de a pessoa buscar. Não faz nada
     * se já está tudo em dia ou se já há um preparo rodando. O player chama stopWarm(), porque
     * baixar o catálogo enquanto o vídeo toca faz o vídeo engasgar.
     */
    static synchronized void warm(Context ctx, CredentialStore.Credentials c) {
        if (c == null || (warming != null && warming.isAlive())) {
            return;
        }
        final Context app = ctx.getApplicationContext();
        final int run = warmRun;
        final Cancel cancel = () -> run != warmRun;
        warming = new Thread(() -> {
            if (CredentialStore.MODE_M3U.equals(c.mode)) {
                M3uApi.cache(c.m3uUrl, cancel::isCancelled);
                return;
            }
            for (XtreamApi.Kind kind : new XtreamApi.Kind[]{XtreamApi.Kind.LIVE,
                    XtreamApi.Kind.MOVIE, XtreamApi.Kind.SERIES}) {
                if (cancel.isCancelled()) {
                    return;
                }
                try {
                    build(fileFor(app, c.server, c.user, kind), c.server, c.user, c.pass, kind,
                            cancel);
                } catch (IOException | RuntimeException ignored) {
                    // sem rede: fica o que já estava guardado
                }
            }
        });
        warming.setPriority(Thread.MIN_PRIORITY);
        warming.start();
    }

    static File dir(Context ctx) {
        return new File(ctx.getApplicationContext().getCacheDir(), DIR);
    }

    /** Baixa e guarda um tipo agora (tela de carregamento). */
    static void load(Context ctx, CredentialStore.Credentials c, XtreamApi.Kind kind,
                     Cancel cancel) throws IOException {
        build(fileFor(ctx, c.server, c.user, kind), c.server, c.user, c.pass, kind, cancel);
    }

    static synchronized void stopWarm() {
        warmRun++;
        warming = null;
    }

    /** "Atualizar": marca tudo como velho (sem apagar, para continuar valendo sem internet). */
    static void expire(Context ctx) {
        File[] files = new File(ctx.getApplicationContext().getCacheDir(), DIR).listFiles();
        if (files != null) {
            for (File f : files) {
                f.setLastModified(0L);
            }
        }
    }

    /** Apaga tudo que está guardado (para usar, por exemplo, em "Apagar dados de uso"). */
    public static void clear(Context ctx) {
        stopWarm();
        M3uApi.clearCache();
        File dir = new File(ctx.getApplicationContext().getCacheDir(), DIR);
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            f.delete();
        }
    }

    private static BufferedReader reader(File file) throws IOException {
        return new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8), 65536);
    }

    private static File categoryFile(File index) {
        return new File(index.getPath() + ".cat");
    }

    // ---------- Montagem do índice ----------

    private static boolean isFresh(File file) {
        if (!file.exists() || file.length() == 0) {
            return false;
        }
        long age = System.currentTimeMillis() - file.lastModified();
        return age >= 0 && age < TTL_MS;
    }

    private static void build(File file, String server, String user, String pass,
                              XtreamApi.Kind kind, final Cancel cancel) throws IOException {
        // Uma trava por arquivo: canais, filmes e séries podem ser montados ao mesmo tempo.
        synchronized (file.getPath().intern()) {
            // Outra busca pode ter montado o índice enquanto esta esperava.
            if (isFresh(file)) {
                return;
            }
            File dir = file.getParentFile();
            if (dir != null && !dir.exists() && !dir.mkdirs() && !dir.exists()) {
                throw new IOException("sem pasta");
            }
            // Categorias primeiro: nunca ficam mais velhas que os itens (o filtro adulto usa elas).
            saveCategories(categoryFile(file),
                    XtreamApi.categories(server, user, pass, kind));
            final File tmp = new File(file.getPath() + ".tmp");
            final BufferedWriter out = new BufferedWriter(
                    new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8),
                    65536);
            boolean done = false;
            try {
                final int[] count = {0};
                final long[] bytes = {0L};
                final boolean[] stopped = {false};
                XtreamApi.streamAll(server, user, pass, kind, new XtreamApi.ResultListener() {
                    @Override
                    public boolean onItem(XtreamApi.Item item) {
                        if (cancel != null && cancel.isCancelled()) {
                            stopped[0] = true;
                            return false;
                        }
                        String line = item.id + SEP + clean(item.icon) + SEP
                                + clean(item.categoryId) + SEP + clean(item.epgId) + SEP
                                + clean(item.ext) + SEP + clean(item.name) + SEP
                                + SearchMatch.normalize(item.name) + "\n";
                        try {
                            out.write(line);
                        } catch (IOException e) {
                            stopped[0] = true;
                            return false;
                        }
                        count[0]++;
                        bytes[0] += line.length();
                        if (count[0] >= MAX_ITEMS || bytes[0] > MAX_FILE_BYTES) {
                            stopped[0] = true;
                            return false;
                        }
                        return true;
                    }
                });
                out.flush();
                boolean cancelled = cancel != null && cancel.isCancelled();
                if (stopped[0] && !cancelled) {
                    // Parou por erro de disco ou por passar do limite: não usar índice pela metade.
                    throw new IOException("lista grande demais");
                }
                if (cancelled) {
                    return;
                }
                done = true;
            } finally {
                try {
                    out.close();
                } catch (IOException ignored) {
                    // nada a fazer
                }
                if (done) {
                    file.delete();
                    if (!tmp.renameTo(file)) {
                        tmp.delete();
                        throw new IOException("nao salvou");
                    }
                } else {
                    tmp.delete();
                }
            }
        }
    }

    /** Tira tabulação e quebra de linha, que quebrariam o formato do arquivo. */
    private static String clean(String s) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        return s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    private static File fileFor(Context ctx, String server, String user, XtreamApi.Kind kind) {
        File dir = new File(ctx.getApplicationContext().getCacheDir(), DIR);
        return new File(dir, sha1(server + "|" + user + "|" + kind.name()) + ".idx2");
    }

    static String sha1(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] d = md.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(text.hashCode());
        }
    }
}

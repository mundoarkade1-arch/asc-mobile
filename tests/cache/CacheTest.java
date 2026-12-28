package com.ascplay.app;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;

/** Confere o que fica guardado: lista Xtream em arquivo e lista M3U na memória. */
public class CacheTest {
    static void ok(boolean b, String what) {
        if (!b) throw new AssertionError(what);
    }

    public static void main(String[] args) throws Exception {
        android.content.Context ctx = new android.content.Context();
        ctx.dir = java.nio.file.Files.createTempDirectory("asc").toFile();
        XtreamApi.Kind k = XtreamApi.Kind.MOVIE;

        ok(SearchIndex.page(ctx, "s", "u", k, null, 0, 5) == null, "sem arquivo = vai ao servidor");
        ok(SearchIndex.search(ctx, "s", "u", "p", k, "filme 3", false,
                new java.util.HashSet<>(), 10, null).size() >= 1, "primeira busca monta o índice");
        XtreamApi.offline = true;
        int calls = XtreamApi.calls;
        ok(SearchIndex.page(ctx, "s", "u", k, null, 0, 5).size() == 5, "primeira página sem rede");
        ok(SearchIndex.page(ctx, "s", "u", k, "2", 2, 10).size() == 3, "categoria com pulo");
        ok(SearchIndex.categories(ctx, "s", "u", "p", k).get(0).name.equals("Ação"), "categorias");
        ok(XtreamApi.calls == calls, "nada foi à rede");
        SearchIndex.expire(ctx);
        ok(SearchIndex.page(ctx, "s", "u", k, null, 0, 5).size() == 5, "velho ainda vale sem rede");
        SearchIndex.clear(ctx);
        ok(SearchIndex.page(ctx, "s", "u", k, null, 0, 5) == null, "apagar apaga");

        XtreamApi.offline = false;
        CredentialStore.Credentials c = new CredentialStore.Credentials();
        c.mode = "xtream"; c.server = "s"; c.user = "u"; c.pass = "p";
        SearchIndex.warm(ctx, c); // prepara tudo sozinho, em segundo plano
        for (int i = 0; i < 100 && SearchIndex.page(ctx, "s", "u", XtreamApi.Kind.SERIES, null, 0, 5) == null; i++) {
            Thread.sleep(50);
        }
        for (XtreamApi.Kind kind : new XtreamApi.Kind[]{XtreamApi.Kind.LIVE, k, XtreamApi.Kind.SERIES}) {
            ok(SearchIndex.page(ctx, "s", "u", kind, null, 0, 5) != null, "preparo de " + kind);
        }
        SearchIndex.clear(ctx);

        int[] downloads = {0};
        HttpServer http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        http.createContext("/", e -> {
            downloads[0]++;
            byte[] body = ("#EXTM3U\n#EXTINF:-1 group-title=\"Filmes\",Matrix\n"
                    + "http://x/movie/1.mp4\n").getBytes("UTF-8");
            e.sendResponseHeaders(200, body.length);
            e.getResponseBody().write(body);
            e.close();
        });
        http.start();
        String url = "http://127.0.0.1:" + http.getAddress().getPort() + "/l.m3u";
        for (int i = 0; i < 3; i++) {
            ok(M3uApi.searchAll(url, "matrix", false, 10, () -> false).get(1).size() == 1, "busca M3U");
        }
        ok(M3uApi.page(url, k, null, 0, 10, false).size() == 1, "página M3U");
        ok(downloads[0] == 1, "baixou uma vez só: " + downloads[0]);
        M3uApi.clearCache();
        M3uApi.cache(url, () -> true);
        ok(M3uApi.page(url, k, null, 0, 10, false).size() == 1 && downloads[0] == 3,
                "download cancelado não fica guardado");
        // Tela de carregamento: passos, marca do dia e troca de lista
        SearchIndex.clear(ctx);
        StringBuilder steps = new StringBuilder();
        Loading.Progress p = (i, n, t) -> steps.append(i).append('/').append(n).append(' ');
        ok(!Loading.doneToday(ctx) && !Loading.seenBefore(ctx), "lista nova");
        XtreamApi.offline = true;
        ok(!Loading.run(ctx, c, p, () -> false) && !Loading.doneToday(ctx), "sem rede não marca");
        XtreamApi.offline = false;
        steps.setLength(0);
        ok(Loading.run(ctx, c, p, () -> false), "carrega");
        ok(steps.toString().equals("1/3 2/3 3/3 "), "passos " + steps);
        ok(Loading.doneToday(ctx) && Loading.seenBefore(ctx), "marcou o dia");
        ListStore.active = "b";
        ok(!Loading.doneToday(ctx), "trocou de lista: carrega de novo");

        // M3U: guardada criptografada e usada depois sem baixar
        CredentialStore.Credentials m = new CredentialStore.Credentials();
        m.mode = "m3u"; m.m3uUrl = url;
        M3uApi.clearCache();
        ok(Loading.run(ctx, m, p, () -> false), "carrega M3U");
        for (java.io.File f : SearchIndex.dir(ctx).listFiles()) {
            String raw = new String(java.nio.file.Files.readAllBytes(f.toPath()), "ISO-8859-1");
            ok(!raw.contains("movie/1.mp4"), "lista em texto aberto");
        }
        M3uApi.clearCache(); // como se o Android tivesse fechado o app
        int before = downloads[0];
        ok(M3uDisk.restore(ctx, url), "trouxe do disco");
        ok(M3uApi.page(url, k, null, 0, 10, false).size() == 1 && downloads[0] == before,
                "sem baixar de novo");
        http.stop(0);
        ok(!Loading.run(ctx, m, p, () -> false) && M3uApi.cachedList(url) != null,
                "sem rede fica a lista antiga");
        System.out.println("lista guardada: ok");
    }
}

package com.ascplay.app;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;

/**
 * Tela de carregamento, como no app da TV: na primeira abertura do dia, com lista nova ou
 * trocada e no "Atualizar", baixa tudo e guarda no celular. Depois disso as telas abrem na hora.
 */
final class Loading {

    interface Progress {
        void step(int step, int total, String text);
    }

    private Loading() {
    }

    /** Já carregou esta lista hoje? Trocar de lista muda a resposta para "não". */
    static boolean doneToday(Context ctx) {
        return read(new File(SearchIndex.dir(ctx), "loaded")).equals(today(ctx));
    }

    /** Esta lista já foi carregada alguma vez (muda só o título da tela). */
    static boolean seenBefore(Context ctx) {
        return new File(SearchIndex.dir(ctx), "seen-" + ListStore.activeId(ctx)).exists();
    }

    /**
     * Baixa o conteúdo da lista ativa. Devolve false se algo falhou (o que já estava guardado
     * continua valendo, e a próxima abertura tenta de novo). NUNCA chamar na thread principal.
     */
    static boolean run(Context ctx, CredentialStore.Credentials c, Progress progress,
                       SearchIndex.Cancel cancel) {
        SearchIndex.stopWarm();
        boolean ok = true;
        if (CredentialStore.MODE_M3U.equals(c.mode)) {
            progress.step(1, 2, "Baixando a lista...");
            M3uApi.clearCache();
            M3uApi.cache(c.m3uUrl, cancel::isCancelled);
            progress.step(2, 2, "Preparando canais, filmes e séries...");
            ok = M3uDisk.save(ctx, c.m3uUrl);
            if (!ok && !M3uDisk.restore(ctx, c.m3uUrl)) {
                M3uApi.clearCache(); // deixa a página inicial tentar direto na internet
            }
        } else {
            SearchIndex.expire(ctx);
            XtreamApi.Kind[] kinds = {XtreamApi.Kind.LIVE, XtreamApi.Kind.MOVIE,
                    XtreamApi.Kind.SERIES};
            String[] names = {"canais ao vivo", "filmes", "séries"};
            for (int i = 0; i < kinds.length && !cancel.isCancelled(); i++) {
                progress.step(i + 1, kinds.length, "Baixando " + names[i] + "...");
                try {
                    SearchIndex.load(ctx, c, kinds[i], cancel);
                } catch (IOException | RuntimeException e) {
                    ok = false; // sem rede ou resposta estranha: segue para o próximo
                }
            }
        }
        if (ok && !cancel.isCancelled()) {
            write(new File(SearchIndex.dir(ctx), "loaded"), today(ctx));
            write(new File(SearchIndex.dir(ctx), "seen-" + ListStore.activeId(ctx)), "1");
        }
        return ok;
    }

    private static String today(Context ctx) {
        return ListStore.activeId(ctx) + "|" + LocalDate.now();
    }

    private static String read(File file) {
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private static void write(File file, String text) {
        File dir = file.getParentFile();
        if (dir != null) {
            dir.mkdirs();
        }
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            // sem marca: só carrega de novo na próxima abertura
        }
    }
}

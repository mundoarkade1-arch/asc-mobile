package com.ascplay.app;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Regras da busca (Java puro, sem Android; testado em tests/SearchMatchTest.java).
 * Nota do resultado: 0 nome igual, 1 começa com o texto, 2 todas as palavras começam palavras
 * do nome, 3 o texto está no meio do nome, 4 parecido (um erro de digitação). -1 = não serve.
 */
final class SearchMatch {

    static final int NO = -1;
    static final int FUZZY = 4;

    private SearchMatch() {
    }

    /** Sem acento, minúsculas, e tudo que não é letra ou número vira um espaço só. */
    static String normalize(String s) {
        if (s == null) {
            return "";
        }
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) > 127) {
                s = Normalizer.normalize(s, Normalizer.Form.NFD);
                break;
            }
        }
        StringBuilder sb = new StringBuilder(s.length());
        boolean space = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c) || Character.isSurrogate(c)) {
                if (space && sb.length() > 0) {
                    sb.append(' ');
                }
                space = false;
                sb.append(c);
            } else if (Character.getType(c) != Character.NON_SPACING_MARK) {
                space = true;
            }
        }
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    /** "name" e "query" já normalizados. "fuzzy" liga a tolerância a erro de digitação. */
    static int score(String name, String query, String[] words, boolean fuzzy) {
        if (query.isEmpty()) {
            return NO;
        }
        if (name.equals(query)) {
            return 0;
        }
        if (name.startsWith(query)) {
            return 1;
        }
        boolean starts = true;
        boolean inside = true;
        for (String w : words) {
            int at = name.indexOf(w);
            if (at < 0) {
                inside = false;
                break;
            }
            starts &= at == 0 || name.contains(" " + w);
        }
        if (inside) {
            return starts ? 2 : 3;
        }
        // "spiderman" acha "Spider-Man" (e o contrário)
        if (name.replace(" ", "").contains(query.replace(" ", ""))) {
            return 3;
        }
        if (!fuzzy) {
            return NO;
        }
        String[] parts = name.split(" ");
        for (String w : words) {
            if (name.contains(w)) {
                continue;
            }
            if (w.length() < 4 || !anyClose(parts, w)) {
                return NO;
            }
        }
        return FUZZY;
    }

    private static boolean anyClose(String[] parts, String word) {
        for (String p : parts) {
            if (oneEdit(p, word)
                    || (p.length() > word.length() && oneEdit(p.substring(0, word.length()), word))) {
                return true;
            }
        }
        return false;
    }

    /** Verdadeiro se "a" e "b" diferem por no máximo uma letra trocada, faltando, sobrando ou invertida. */
    static boolean oneEdit(String a, String b) {
        int la = a.length();
        int lb = b.length();
        if (Math.abs(la - lb) > 1) {
            return false;
        }
        int i = 0;
        while (i < la && i < lb && a.charAt(i) == b.charAt(i)) {
            i++;
        }
        if (i == la || i == lb) {
            return true;
        }
        if (la > lb) {
            return a.substring(i + 1).equals(b.substring(i));
        }
        if (lb > la) {
            return b.substring(i + 1).equals(a.substring(i));
        }
        if (a.substring(i + 1).equals(b.substring(i + 1))) {
            return true;
        }
        return i + 1 < la && a.charAt(i) == b.charAt(i + 1) && a.charAt(i + 1) == b.charAt(i)
                && a.substring(i + 2).equals(b.substring(i + 2));
    }

    /** Guarda os melhores resultados, separados por nota, sem passar do limite em cada nota. */
    static final class Ranked<T> {
        private final List<List<T>> buckets = new ArrayList<>();
        private final int limit;
        private int size = 0;

        Ranked(int limit) {
            this.limit = limit;
            for (int i = 0; i <= FUZZY; i++) {
                buckets.add(new ArrayList<>());
            }
        }

        void add(int score, T item) {
            if (buckets.get(score).size() < limit) {
                buckets.get(score).add(item);
                size++;
            }
        }

        /** Só vale procurar "parecidos" enquanto nada de verdade foi achado. */
        boolean wantsFuzzy() {
            return size == buckets.get(FUZZY).size();
        }

        int size() {
            return size;
        }

        List<T> bucket(int score) {
            return buckets.get(score);
        }

        /** Junta vários grupos (ex.: canais, filmes, séries): melhores notas primeiro. */
        static <T> List<T> merge(List<Ranked<T>> groups, int perGroup) {
            List<T> out = new ArrayList<>();
            int[] used = new int[groups.size()];
            for (int s = 0; s <= FUZZY; s++) {
                for (int g = 0; g < groups.size(); g++) {
                    Ranked<T> r = groups.get(g);
                    if (r == null) {
                        continue;
                    }
                    for (T item : r.bucket(s)) {
                        if (used[g] < perGroup) {
                            out.add(item);
                            used[g]++;
                        }
                    }
                }
            }
            return out;
        }
    }
}

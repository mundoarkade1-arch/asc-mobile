package com.ascplay.app;

public class SearchMatchTest {
    static int score(String name, String query, boolean fuzzy) {
        String q = SearchMatch.normalize(query);
        return SearchMatch.score(SearchMatch.normalize(name), q, q.split(" "), fuzzy);
    }

    static void is(int got, int want) {
        if (got != want) {
            throw new AssertionError("esperado " + want + ", veio " + got);
        }
    }

    public static void main(String[] args) {
        is(score("Ação", "acao", false), 0);
        is(score("Batman Begins", "batman", false), 1);
        is(score("O Batman", "batman", false), 2);
        is(score("Superbatman", "batman", false), 3);
        is(score("Spider-Man", "spiderman", false), 3);
        is(score("The Batman", "batman the", false), 2);
        is(score("Batman", "batmam", false), SearchMatch.NO);
        is(score("Batman", "batmam", true), SearchMatch.FUZZY);
        is(score("Globo SP", "golbo", true), SearchMatch.FUZZY);
        is(score("Record", "globo", true), SearchMatch.NO);
        is(score("Globo", "+++", true), SearchMatch.NO);

        SearchMatch.Ranked<String> a = new SearchMatch.Ranked<>(2);
        a.add(3, "canal-meio");
        a.add(0, "canal-igual");
        SearchMatch.Ranked<String> b = new SearchMatch.Ranked<>(2);
        b.add(1, "filme-comeca");
        if (!SearchMatch.Ranked.merge(java.util.Arrays.asList(a, null, b), 2).toString()
                .equals("[canal-igual, filme-comeca, canal-meio]")) {
            throw new AssertionError("ordem");
        }
        System.out.println("busca: ok");
    }
}

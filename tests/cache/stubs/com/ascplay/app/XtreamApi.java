package com.ascplay.app;
import java.util.*;
/** Servidor de mentira para testar o que fica guardado no aparelho. */
public final class XtreamApi {
    public enum Kind { LIVE, MOVIE, SERIES, EPISODE }
    public interface ResultListener { boolean onItem(Item item); }
    public static final class Category {
        public final String id, name;
        Category(String i, String n) { id = i; name = n; }
    }
    public static final class Item {
        public final Kind kind; public final String id, name, icon, categoryId, epgId, ext, url;
        Item(Kind k, String i, String n, String ic, String c, String e, String x) { this(k, i, n, ic, c, e, x, ""); }
        Item(Kind k, String i, String n, String ic, String c, String e, String x, String u) {
            kind = k; id = i; name = n; icon = ic; categoryId = c; epgId = e; ext = x; url = u;
        }
    }
    static int calls = 0;
    static boolean offline = false;
    static List<Category> categories(String s, String u, String p, Kind k) throws java.io.IOException {
        calls++; if (offline) throw new java.io.IOException("sem rede");
        return Arrays.asList(new Category("1", "Ação"), new Category("2", "Drama"));
    }
    static void streamAll(String s, String u, String p, Kind k, ResultListener l) throws java.io.IOException {
        calls++; if (offline) throw new java.io.IOException("sem rede");
        for (int i = 0; i < 10; i++) {
            if (!l.onItem(new Item(k, "" + i, "Filme " + i, "", i % 2 == 0 ? "1" : "2", "", "mp4"))) return;
        }
    }
}

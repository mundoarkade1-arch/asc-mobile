package com.ascplay.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URI;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Várias listas (logins) guardadas no aparelho.
 *
 * - Cada lista tem um nome, o tipo (servidor ou M3U) e os dados de acesso.
 * - Tudo é guardado criptografado numa peça só (mesma chave do Android Keystore do login).
 *   Se o Keystore não funcionar, as listas ficam só na memória enquanto o app estiver aberto.
 * - A lista "ativa" é a que o resto do app usa: ela é copiada para o CredentialStore, então
 *   nenhuma outra tela precisou mudar.
 * - Quem já tinha um login salvo antes disto ganha automaticamente a primeira lista.
 * - O "Continue assistindo" é separado por lista (ver continueFileName).
 * Nunca registra senhas ou endereços em log.
 */
public final class ListStore {

    public static final int MAX_LISTS = 10;
    private static final int MAX_NAME = 40;

    private static final String PREFS = "asc_lists";
    private static final String KEY_DATA = "data";
    private static final String KEY_ACTIVE = "active";
    private static final String KEY_LEGACY = "legacy";
    private static final String CONTINUE_BASE = "asc_continue";

    /** Uma lista salva. */
    public static final class Entry {
        public final String id;
        public final String name;
        public final CredentialStore.Credentials creds;

        Entry(String id, String name, CredentialStore.Credentials creds) {
            this.id = id;
            this.name = name;
            this.creds = creds;
        }
    }

    /** Cópia na memória (vale se o Keystore não deixar gravar no disco). */
    private static List<Entry> memory = null;

    private ListStore() {
    }

    // ---------- Consulta ----------

    /** Todas as listas salvas, na ordem em que foram adicionadas. */
    public static synchronized List<Entry> all(Context context) {
        migrateIfNeeded(context);
        return new ArrayList<>(read(context));
    }

    /** A lista que está em uso agora, ou null se não houver nenhuma. */
    public static synchronized Entry active(Context context) {
        String id = activeId(context);
        for (Entry e : all(context)) {
            if (e.id.equals(id)) {
                return e;
            }
        }
        return null;
    }

    public static synchronized String activeId(Context context) {
        return prefs(context).getString(KEY_ACTIVE, "");
    }

    // ---------- Mudanças ----------

    /**
     * Guarda a lista (ou atualiza, se for o mesmo servidor/usuário ou o mesmo link) e já a
     * deixa ativa. Devolve null se já houver {@link #MAX_LISTS} listas.
     */
    public static synchronized Entry add(Context context, String name, CredentialStore.Credentials c) {
        migrateIfNeeded(context); // garante que a lista antiga não se perde
        List<Entry> list = new ArrayList<>(read(context));
        String clean = cleanName(name);

        int same = -1;
        for (int i = 0; i < list.size(); i++) {
            if (sameList(list.get(i).creds, c)) {
                same = i;
                break;
            }
        }
        if (same < 0 && list.size() >= MAX_LISTS) {
            return null;
        }
        Entry entry;
        if (same >= 0) {
            Entry old = list.get(same);
            entry = new Entry(old.id, clean.isEmpty() ? old.name : uniqueName(list, clean, old.id), c);
            list.set(same, entry);
        } else {
            String finalName = clean.isEmpty() ? suggestName(c) : clean;
            entry = new Entry(newId(), uniqueName(list, finalName, null), c);
            list.add(entry);
        }
        write(context, list);
        prefs(context).edit().putString(KEY_ACTIVE, entry.id).apply();
        CredentialStore.save(context, c);
        return entry;
    }

    /**
     * Troca o nome de uma lista. Nome vazio volta para o nome automático (só o usuário).
     * Devolve o nome final, ou null se a lista não existir mais.
     */
    public static synchronized String rename(Context context, String id, String newName) {
        migrateIfNeeded(context);
        List<Entry> list = new ArrayList<>(read(context));
        for (int i = 0; i < list.size(); i++) {
            Entry old = list.get(i);
            if (old.id.equals(id)) {
                String clean = cleanName(newName);
                String base = clean.isEmpty() ? suggestName(old.creds) : clean;
                Entry entry = new Entry(old.id, uniqueName(list, base, old.id), old.creds);
                list.set(i, entry);
                write(context, list);
                return entry.name;
            }
        }
        return null;
    }

    /** Passa a usar esta lista. Devolve false se ela não existir mais. */
    public static synchronized boolean activate(Context context, String id) {
        for (Entry e : all(context)) {
            if (e.id.equals(id)) {
                prefs(context).edit().putString(KEY_ACTIVE, e.id).apply();
                CredentialStore.save(context, e.creds);
                return true;
            }
        }
        return false;
    }

    /**
     * Remove a lista (e o "Continue assistindo" dela). Se era a ativa, passa a usar a primeira
     * que sobrou; se não sobrou nenhuma, apaga o login.
     */
    public static synchronized void remove(Context context, String id) {
        List<Entry> list = new ArrayList<>(read(context));
        boolean wasActive = id.equals(activeId(context));
        String contFile = continueFileNameFor(context, id);
        List<Entry> left = new ArrayList<>();
        for (Entry e : list) {
            if (!e.id.equals(id)) {
                left.add(e);
            }
        }
        if (left.size() == list.size()) {
            return;
        }
        write(context, left);
        context.getApplicationContext().getSharedPreferences(contFile, Context.MODE_PRIVATE)
                .edit().clear().apply();
        if (prefs(context).getString(KEY_LEGACY, "").equals(id)) {
            prefs(context).edit().remove(KEY_LEGACY).apply();
        }
        if (wasActive) {
            if (left.isEmpty()) {
                prefs(context).edit().remove(KEY_ACTIVE).apply();
                CredentialStore.clear(context);
            } else {
                activate(context, left.get(0).id);
            }
        }
    }

    // ---------- Continue assistindo (um por lista) ----------

    /** Nome do arquivo do "Continue assistindo" da lista ativa. */
    public static String continueFileName(Context context) {
        return continueFileNameFor(context, activeId(context));
    }

    private static String continueFileNameFor(Context context, String id) {
        SharedPreferences p = prefs(context);
        if (id == null || id.isEmpty() || id.equals(p.getString(KEY_LEGACY, ""))) {
            // Lista que já existia antes das várias listas: mantém o arquivo antigo
            return CONTINUE_BASE;
        }
        return CONTINUE_BASE + "_" + id;
    }

    // ---------- Nome ----------

    /**
     * Nome mostrado quando a pessoa não escolhe um: só o usuário (ou "Lista M3U" / "Lista").
     * Nunca usa servidor, senha ou link.
     */
    public static String suggestName(CredentialStore.Credentials c) {
        boolean m3u = CredentialStore.MODE_M3U.equals(c.mode);
        String base;
        if (m3u) {
            base = "Lista M3U";
        } else if (c.user == null || c.user.trim().isEmpty()) {
            base = "Lista";
        } else {
            base = c.user.trim();
        }
        return cleanName(base);
    }

    /** Nome que versões antigas do app criavam (mostrava o servidor). Só para limpar listas velhas. */
    private static String legacySuggestName(CredentialStore.Credentials c) {
        boolean m3u = CredentialStore.MODE_M3U.equals(c.mode);
        String host = hostOf(m3u ? c.m3uUrl : c.server);
        String base;
        if (m3u) {
            base = host.isEmpty() ? "Lista M3U" : "M3U " + host;
        } else if (host.isEmpty()) {
            base = "Servidor";
        } else {
            base = c.user == null || c.user.isEmpty() ? host : host + " - " + c.user;
        }
        return cleanName(base);
    }

    private static String hostOf(String address) {
        if (address == null) {
            return "";
        }
        try {
            String h = new URI(address.trim()).getHost();
            return h == null ? "" : h;
        } catch (Exception e) {
            return "";
        }
    }

    private static String cleanName(String name) {
        if (name == null) {
            return "";
        }
        String n = name.replaceAll("[\\p{Cntrl}]", " ").replaceAll("\\s+", " ").trim();
        return n.length() > MAX_NAME ? n.substring(0, MAX_NAME).trim() : n;
    }

    /** Se já existir uma lista com o mesmo nome, acrescenta (2), (3)... */
    private static String uniqueName(List<Entry> list, String name, String exceptId) {
        String candidate = name;
        int n = 2;
        while (nameTaken(list, candidate, exceptId)) {
            candidate = name + " (" + n + ")";
            n++;
        }
        return candidate;
    }

    private static boolean nameTaken(List<Entry> list, String name, String exceptId) {
        for (Entry e : list) {
            if (e.name.equalsIgnoreCase(name) && !e.id.equals(exceptId)) {
                return true;
            }
        }
        return false;
    }

    // ---------- Comparação ----------

    private static boolean sameList(CredentialStore.Credentials a, CredentialStore.Credentials b) {
        if (!a.mode.equals(b.mode)) {
            return false;
        }
        if (CredentialStore.MODE_M3U.equals(a.mode)) {
            return a.m3uUrl.equals(b.m3uUrl);
        }
        return a.server.toLowerCase(Locale.ROOT).equals(b.server.toLowerCase(Locale.ROOT))
                && a.user.equals(b.user);
    }

    // ---------- Primeira vez ----------

    /** Quem já tinha login salvo antes das várias listas ganha a primeira lista automaticamente. */
    private static void migrateIfNeeded(Context context) {
        if (!read(context).isEmpty()) {
            return;
        }
        CredentialStore.Credentials old = CredentialStore.load(context);
        if (old == null) {
            return;
        }
        List<Entry> list = new ArrayList<>();
        Entry e = new Entry(newId(), suggestName(old), old);
        list.add(e);
        write(context, list);
        prefs(context).edit()
                .putString(KEY_ACTIVE, e.id)
                .putString(KEY_LEGACY, e.id)
                .apply();
    }

    // ---------- Leitura e escrita (criptografadas) ----------

    private static List<Entry> read(Context context) {
        if (memory != null) {
            return memory;
        }
        List<Entry> out = new ArrayList<>();
        String stored = prefs(context).getString(KEY_DATA, null);
        if (stored == null || stored.isEmpty()) {
            return out;
        }
        try {
            JSONArray arr = new JSONArray(CredentialStore.unseal(stored));
            for (int i = 0; i < arr.length() && out.size() < MAX_LISTS; i++) {
                JSONObject o = arr.getJSONObject(i);
                String id = o.optString("id", "");
                String mode = o.optString("mode", "");
                if (id.isEmpty() || (!CredentialStore.MODE_XTREAM.equals(mode)
                        && !CredentialStore.MODE_M3U.equals(mode))) {
                    continue;
                }
                CredentialStore.Credentials c = new CredentialStore.Credentials(mode,
                        o.optString("server", ""), o.optString("user", ""),
                        o.optString("pass", ""), o.optString("m3u", ""));
                String savedName = cleanName(o.optString("name", ""));
                // Lista velha com nome automático que mostrava o servidor: troca pelo nome seguro
                if (savedName.isEmpty() || savedName.equals(legacySuggestName(c))) {
                    savedName = suggestName(c);
                }
                out.add(new Entry(id, savedName, c));
            }
        } catch (Exception e) {
            // Chave perdida ou dado corrompido: começa vazio (o login atual ainda vale).
            prefs(context).edit().remove(KEY_DATA).apply();
            out.clear();
        }
        return out;
    }

    private static void write(Context context, List<Entry> list) {
        memory = new ArrayList<>(list);
        try {
            JSONArray arr = new JSONArray();
            for (Entry e : list) {
                JSONObject o = new JSONObject();
                o.put("id", e.id);
                o.put("name", e.name);
                o.put("mode", e.creds.mode);
                o.put("server", e.creds.server);
                o.put("user", e.creds.user);
                o.put("pass", e.creds.pass);
                o.put("m3u", e.creds.m3uUrl);
                arr.put(o);
            }
            prefs(context).edit().putString(KEY_DATA, CredentialStore.seal(arr.toString())).apply();
        } catch (Exception e) {
            // Keystore com problema: não grava nada em texto aberto; fica só na memória.
            prefs(context).edit().remove(KEY_DATA).apply();
        }
    }

    private static String newId() {
        byte[] b = new byte[6];
        new SecureRandom().nextBytes(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : b) {
            sb.append(String.format("%02x", x));
        }
        return sb.toString();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}

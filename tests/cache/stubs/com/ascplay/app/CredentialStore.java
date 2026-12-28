package com.ascplay.app;
final class CredentialStore {
    static final String MODE_M3U = "m3u";
    static final class Credentials { String mode, server, user, pass, m3uUrl; }
    static String seal(String s) { return "selado:" + new StringBuilder(s).reverse(); }
    static String unseal(String s) { return new StringBuilder(s.substring(7)).reverse().toString(); }
}

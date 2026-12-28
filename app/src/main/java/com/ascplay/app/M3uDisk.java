package com.ascplay.app;

import android.content.Context;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Guarda a lista M3U no celular, criptografada (os endereços dela levam usuário e senha).
 * A chave do arquivo é protegida pelo Android Keystore; sem Keystore, nada vai para o disco.
 * Só a lista em uso fica guardada.
 */
final class M3uDisk {

    private M3uDisk() {
    }

    /** Grava a lista que está na memória. Devolve false se não há lista na memória. */
    static boolean save(Context ctx, String url) {
        byte[] list = url == null ? null : M3uApi.cachedList(url.trim());
        if (list == null) {
            return false;
        }
        File file = file(ctx, url);
        File dir = file.getParentFile();
        File tmp = new File(file.getPath() + ".tmp");
        try {
            if (dir != null) {
                dir.mkdirs();
            }
            byte[] key = new byte[32];
            byte[] iv = new byte[12];
            SecureRandom random = new SecureRandom();
            random.nextBytes(key);
            random.nextBytes(iv);
            try (DataOutputStream out = new DataOutputStream(new FileOutputStream(tmp))) {
                out.writeUTF(CredentialStore.seal(Base64.getEncoder().encodeToString(key)));
                out.write(iv);
                out.write(cipher(Cipher.ENCRYPT_MODE, key, iv).doFinal(list));
            }
            File[] old = dir == null ? null : dir.listFiles();
            if (old != null) {
                for (File f : old) {
                    if (f.getName().startsWith("m3u-") && !f.equals(tmp)) {
                        f.delete();
                    }
                }
            }
            tmp.renameTo(file);
        } catch (Exception | OutOfMemoryError e) {
            tmp.delete(); // fica só na memória, que já basta para esta vez
        }
        return true;
    }

    /** Traz a lista guardada para a memória. NUNCA chamar na thread principal. */
    static boolean restore(Context ctx, String url) {
        if (url == null) {
            return false;
        }
        if (M3uApi.cachedList(url.trim()) != null) {
            return true;
        }
        File file = file(ctx, url);
        try (DataInputStream in = new DataInputStream(new FileInputStream(file))) {
            byte[] key = Base64.getDecoder().decode(CredentialStore.unseal(in.readUTF()));
            byte[] iv = new byte[12];
            in.readFully(iv);
            byte[] data = new byte[(int) Math.min(file.length(), 40L * 1024 * 1024)];
            int size = 0;
            int n;
            while (size < data.length && (n = in.read(data, size, data.length - size)) >= 0) {
                size += n;
            }
            M3uApi.putCache(url.trim(),
                    cipher(Cipher.DECRYPT_MODE, key, iv).doFinal(data, 0, size));
            return true;
        } catch (IOException e) {
            return false;
        } catch (Exception | OutOfMemoryError e) {
            file.delete(); // estragado ou chave perdida
            return false;
        }
    }

    private static Cipher cipher(int mode, byte[] key, byte[] iv) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        return cipher;
    }

    private static File file(Context ctx, String url) {
        return new File(SearchIndex.dir(ctx), "m3u-" + SearchIndex.sha1(url.trim()) + ".bin");
    }
}

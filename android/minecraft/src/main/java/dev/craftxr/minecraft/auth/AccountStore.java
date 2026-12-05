package dev.craftxr.minecraft.auth;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Base64;

import dev.craftxr.core.Log;
import dev.craftxr.core.security.SecretCipher;

/**
 * Persists the signed-in account in app-private internal storage. The whole record (refresh
 * token, access token, profile) is encrypted with {@link SecretCipher}; if decryption fails the
 * record is discarded and the player signs in again.
 */
public final class AccountStore {
    private static final String TAG = "AccountStore";
    private static final Gson GSON = new Gson();
    private final File file;
    private final SecretCipher cipher;

    public AccountStore(File file, SecretCipher cipher) {
        this.file = file;
        this.cipher = cipher;
    }

    public synchronized Account load() {
        if (!file.isFile()) return null;
        try {
            byte[] enc = Base64.getDecoder().decode(new String(Files.readAllBytes(file.toPath()), StandardCharsets.US_ASCII).trim());
            Account a = GSON.fromJson(new String(cipher.decrypt(enc), StandardCharsets.UTF_8), Account.class);
            if (a == null || a.uuid == null || a.name == null) throw new IOException("incomplete account record");
            return a;
        } catch (IOException | IllegalArgumentException | JsonParseException e) {
            Log.w(TAG, "Stored account unreadable; signing out", e);
            clear();
            return null;
        }
    }

    public synchronized void save(Account a) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create " + parent);
        byte[] enc = cipher.encrypt(GSON.toJson(a).getBytes(StandardCharsets.UTF_8));
        File tmp = new File(file.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(Base64.getEncoder().encode(enc));
            out.getFD().sync();
        }
        if (!tmp.renameTo(file)) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
            if (!tmp.renameTo(file)) throw new IOException("Cannot replace " + file);
        }
    }

    public synchronized void clear() {
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}

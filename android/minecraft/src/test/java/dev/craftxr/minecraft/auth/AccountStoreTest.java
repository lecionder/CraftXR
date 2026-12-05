package dev.craftxr.minecraft.auth;

import static org.junit.Assert.*;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import dev.craftxr.core.security.SecretCipher;

public class AccountStoreTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    /** XOR "cipher" with an integrity byte; enough to prove nothing is stored in clear text. */
    static final class FakeCipher implements SecretCipher {
        boolean broken;

        @Override public byte[] encrypt(byte[] p) {
            byte[] o = new byte[p.length + 1];
            for (int i = 0; i < p.length; i++) o[i] = (byte) (p[i] ^ 0x5A);
            o[p.length] = 0x42;
            return o;
        }

        @Override public byte[] decrypt(byte[] c) throws IOException {
            if (broken || c.length == 0 || c[c.length - 1] != 0x42) throw new IOException("tag mismatch");
            byte[] o = new byte[c.length - 1];
            for (int i = 0; i < o.length; i++) o[i] = (byte) (c[i] ^ 0x5A);
            return o;
        }
    }

    @Test public void roundTripEncrypted() throws Exception {
        File f = new File(tmp.getRoot(), "auth/account.bin");
        FakeCipher c = new FakeCipher();
        AccountStore s = new AccountStore(f, c);
        assertNull(s.load());
        Account a = new Account();
        a.uuid = "069a79f444e94726a5befca90e38aaf5";
        a.name = "Steve";
        a.msRefreshToken = "super-secret-refresh";
        s.save(a);
        String onDisk = new String(Files.readAllBytes(f.toPath()), StandardCharsets.US_ASCII);
        assertFalse(onDisk.contains("super-secret-refresh"));
        assertFalse(onDisk.contains("Steve"));
        Account back = new AccountStore(f, c).load();
        assertEquals("Steve", back.name);
        assertEquals("super-secret-refresh", back.msRefreshToken);
    }

    @Test public void undecryptableRecordSignsOut() throws Exception {
        File f = new File(tmp.getRoot(), "account.bin");
        FakeCipher c = new FakeCipher();
        Account a = new Account();
        a.uuid = "u";
        a.name = "n";
        new AccountStore(f, c).save(a);
        c.broken = true;
        assertNull(new AccountStore(f, c).load());
        assertFalse(f.exists());
    }
}

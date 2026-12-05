package dev.craftxr.core.error;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

import dev.craftxr.core.download.DownloadException;

public class UserErrorTest {
    @Test public void networkErrorsAreRetryable() {
        UserError e = UserError.from(new UnknownHostException("piston-meta.mojang.com"));
        assertEquals(UserError.Kind.NETWORK, e.kind);
        assertTrue(e.retryable);
        assertEquals(UserError.Kind.NETWORK, UserError.from(new RuntimeException(new SocketTimeoutException())).kind);
    }

    @Test public void storage() {
        assertEquals(UserError.Kind.STORAGE, UserError.from(new DownloadException(DownloadException.Kind.STORAGE, "x")).kind);
        assertEquals(UserError.Kind.STORAGE, UserError.from(new IOException("write failed: ENOSPC (No space left on device)")).kind);
    }

    @Test public void httpCodes() {
        UserError nf = UserError.from(new DownloadException(DownloadException.Kind.HTTP, "x", 404, null));
        assertEquals(UserError.Kind.SERVER, nf.kind);
        assertFalse(nf.retryable);
        assertTrue(UserError.from(new DownloadException(DownloadException.Kind.HTTP, "x", 503, null)).retryable);
    }

    @Test public void checksumAndInternal() {
        assertEquals(UserError.Kind.CORRUPT, UserError.from(new DownloadException(DownloadException.Kind.CHECKSUM, "x")).kind);
        UserError i = UserError.from(new IllegalStateException("bug"));
        assertEquals(UserError.Kind.INTERNAL, i.kind);
        assertFalse(i.retryable);
    }
}

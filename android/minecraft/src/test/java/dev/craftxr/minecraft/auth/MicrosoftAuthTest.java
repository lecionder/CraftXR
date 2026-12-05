package dev.craftxr.minecraft.auth;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;

import dev.craftxr.minecraft.FakeTransport;

public class MicrosoftAuthTest {
    private static final String DC = "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode";
    private static final String TOKEN = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token";
    private static final String XBL = "https://user.auth.xboxlive.com/";
    private static final String XSTS = "https://xsts.auth.xboxlive.com/";
    private static final String MC = "https://api.minecraftservices.com/authentication/";
    private static final String PROFILE = "https://api.minecraftservices.com/minecraft/profile";

    private final AtomicLong now = new AtomicLong(1_000_000);

    private MicrosoftAuth auth(FakeTransport t) {
        return new MicrosoftAuth(t, "test-client", new MicrosoftAuth.Endpoints(), ms -> now.addAndGet(ms), now::get);
    }

    private static FakeTransport happyChain() {
        return new FakeTransport()
                .on(DC, 200, "{\"user_code\":\"ABCD-EFGH\",\"device_code\":\"dev123\",\"verification_uri\":\"https://www.microsoft.com/link\",\"expires_in\":900,\"interval\":5}")
                .on(XBL, 200, "{\"Token\":\"xbl-token\",\"DisplayClaims\":{\"xui\":[{\"uhs\":\"uhs42\"}]}}")
                .on(XSTS, 200, "{\"Token\":\"xsts-token\",\"DisplayClaims\":{\"xui\":[{\"uhs\":\"uhs42\"}]}}")
                .on(MC, 200, "{\"access_token\":\"mc-token\",\"expires_in\":86400}")
                .on(PROFILE, 200, "{\"id\":\"069a79f444e94726a5befca90e38aaf5\",\"name\":\"Steve\",\"skins\":[{\"state\":\"ACTIVE\",\"url\":\"https://textures.minecraft.net/texture/abc\"}]}");
    }

    @Test public void deviceCodeHappyPathWithPendingAndSlowDown() throws Exception {
        FakeTransport t = happyChain()
                .on(TOKEN, 400, "{\"error\":\"authorization_pending\"}")
                .on(TOKEN, 400, "{\"error\":\"slow_down\"}")
                .on(TOKEN, 200, "{\"access_token\":\"ms-access\",\"refresh_token\":\"ms-refresh\"}");
        MicrosoftAuth a = auth(t);
        DeviceCode code = a.startDeviceCode();
        assertEquals("ABCD-EFGH", code.userCode);
        assertEquals("https://www.microsoft.com/link", code.verificationUri);
        long before = now.get();
        Account acc = a.awaitDeviceCode(code, () -> false);
        assertEquals(3, t.count(TOKEN));
        assertEquals(5000 + 5000 + 10000, now.get() - before); // slow_down adds 5 s to later polls

        assertEquals("Steve", acc.name);
        assertEquals("069a79f4-44e9-4726-a5be-fca90e38aaf5", acc.dashedUuid());
        assertEquals("mc-token", acc.mcAccessToken);
        assertEquals("ms-refresh", acc.msRefreshToken);
        assertEquals("https://textures.minecraft.net/texture/abc", acc.skinUrl);
        assertTrue(acc.mcTokenValid(now.get()));

        // Wire format checks
        FakeTransport.Call xbl = t.calls.stream().filter(c -> c.url.startsWith(XBL)).findFirst().get();
        assertTrue(xbl.body.contains("\"RpsTicket\":\"d=ms-access\""));
        FakeTransport.Call mc = t.calls.stream().filter(c -> c.url.startsWith(MC)).findFirst().get();
        assertTrue(mc.body.contains("XBL3.0 x=uhs42;xsts-token"));
        FakeTransport.Call prof = t.calls.stream().filter(c -> c.url.startsWith(PROFILE)).findFirst().get();
        assertEquals("Bearer mc-token", prof.headers.get("Authorization"));
    }

    @Test public void expiredCode() throws Exception {
        FakeTransport t = happyChain().on(TOKEN, 400, "{\"error\":\"authorization_pending\"}");
        MicrosoftAuth a = auth(t);
        DeviceCode code = a.startDeviceCode();
        AuthException e = assertAuth(() -> a.awaitDeviceCode(code, () -> false));
        assertEquals(AuthException.Kind.CODE_EXPIRED, e.kind);
        assertTrue(e.userRetryable());
    }

    @Test public void declinedAndCancelled() throws Exception {
        FakeTransport t = happyChain().on(TOKEN, 400, "{\"error\":\"authorization_declined\"}");
        MicrosoftAuth a = auth(t);
        DeviceCode code = a.startDeviceCode();
        assertEquals(AuthException.Kind.DECLINED, assertAuth(() -> a.awaitDeviceCode(code, () -> false)).kind);
        assertEquals(AuthException.Kind.CANCELLED, assertAuth(() -> a.awaitDeviceCode(code, () -> true)).kind);
    }

    @Test public void xstsNoXboxAccount() throws Exception {
        FakeTransport t = happyChain().on(XSTS + "xsts", 401, "{\"XErr\":2148916233,\"Message\":\"\"}");
        AuthException e = assertAuth(() -> auth(t).completeFromMicrosoft("a", "r"));
        assertEquals(AuthException.Kind.NO_XBOX_ACCOUNT, e.kind);
        assertFalse(e.userRetryable());
    }

    @Test public void childAccount() throws Exception {
        FakeTransport t = happyChain().on(XSTS + "xsts", 401, "{\"XErr\":2148916238}");
        assertEquals(AuthException.Kind.XBOX_CHILD_ACCOUNT, assertAuth(() -> auth(t).completeFromMicrosoft("a", "r")).kind);
    }

    @Test public void notOwned() throws Exception {
        FakeTransport t = happyChain().set(PROFILE, 404, "{\"error\":\"NOT_FOUND\"}");
        assertEquals(AuthException.Kind.NO_MINECRAFT, assertAuth(() -> auth(t).completeFromMicrosoft("a", "r")).kind);
    }

    @Test public void unapprovedClient() throws Exception {
        FakeTransport t = happyChain().on(MC + "login", 403, "{}");
        assertEquals(AuthException.Kind.CLIENT_NOT_APPROVED, assertAuth(() -> auth(t).completeFromMicrosoft("a", "r")).kind);
    }

    @Test public void refreshKeepsOldRefreshTokenWhenNoneReturned() throws Exception {
        FakeTransport t = happyChain().on(TOKEN, 200, "{\"access_token\":\"ms-access-2\"}");
        Account old = new Account();
        old.msRefreshToken = "keep-me";
        Account a = auth(t).refresh(old);
        assertEquals("keep-me", a.msRefreshToken);
        assertTrue(t.calls.stream().anyMatch(c -> c.url.equals(TOKEN) && c.body.contains("grant_type=refresh_token")));
    }

    @Test public void revokedRefreshMeansSignInAgain() throws Exception {
        FakeTransport t = happyChain().on(TOKEN, 400, "{\"error\":\"invalid_grant\"}");
        Account old = new Account();
        old.msRefreshToken = "dead";
        assertEquals(AuthException.Kind.SESSION_EXPIRED, assertAuth(() -> auth(t).refresh(old)).kind);
    }

    @Test public void unconfiguredClientIdFailsClearly() {
        MicrosoftAuth a = new MicrosoftAuth(new FakeTransport(), "  ");
        assertFalse(a.isConfigured());
        assertEquals(AuthException.Kind.NOT_CONFIGURED, assertAuth(a::startDeviceCode).kind);
    }

    private interface Body { void run() throws Exception; }

    private static AuthException assertAuth(Body b) {
        try {
            b.run();
        } catch (AuthException e) {
            return e;
        } catch (Exception e) {
            throw new AssertionError("expected AuthException, got " + e, e);
        }
        throw new AssertionError("expected AuthException");
    }
}

package dev.craftxr.minecraft.auth;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

import dev.craftxr.core.Log;
import dev.craftxr.core.net.Transport;

/**
 * Sign-in for Minecraft: Java Edition.
 * <pre>
 * 1. OAuth 2.0 device authorization grant (Microsoft identity platform, "consumers" tenant,
 *    scope XboxLive.signin offline_access) - the player approves on a phone/PC or the Quest browser.
 * 2. Xbox Live user token (RPS ticket "d=&lt;access token&gt;").
 * 3. XSTS token for relying party rp://api.minecraftservices.com/.
 * 4. Minecraft services login_with_xbox -> Minecraft access token.
 * 5. Profile lookup: 404 means the account does not own Java Edition.
 * </pre>
 * Requires an Azure app registration whose client id Mojang has approved for the Minecraft API.
 * No secrets are logged.
 */
public final class MicrosoftAuth {
    private static final String TAG = "Auth";
    public static final String SCOPE = "XboxLive.signin offline_access";

    /** Endpoints are injectable for tests. */
    public static final class Endpoints {
        public String deviceCode = "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode";
        public String token = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token";
        public String xbl = "https://user.auth.xboxlive.com/user/authenticate";
        public String xsts = "https://xsts.auth.xboxlive.com/xsts/authorize";
        public String mcLogin = "https://api.minecraftservices.com/authentication/login_with_xbox";
        public String mcProfile = "https://api.minecraftservices.com/minecraft/profile";
    }

    public interface Sleeper { void sleep(long ms) throws InterruptedException; }

    private final Transport http;
    private final String clientId;
    private final Endpoints ep;
    private final Sleeper sleeper;
    private final LongSupplierClock clock;

    public interface LongSupplierClock { long now(); }

    public MicrosoftAuth(Transport http, String clientId) {
        this(http, clientId, new Endpoints(), Thread::sleep, System::currentTimeMillis);
    }

    public MicrosoftAuth(Transport http, String clientId, Endpoints ep, Sleeper sleeper, LongSupplierClock clock) {
        this.http = http;
        this.clientId = clientId == null ? "" : clientId.trim();
        this.ep = ep;
        this.sleeper = sleeper;
        this.clock = clock;
    }

    public boolean isConfigured() {
        return !clientId.isEmpty();
    }

    private void requireConfigured() throws AuthException {
        if (!isConfigured()) {
            throw new AuthException(AuthException.Kind.NOT_CONFIGURED, "Sign-in not configured",
                    "This CraftXR build has no Microsoft app client ID. See docs/MICROSOFT_AUTH.md "
                            + "to register one and build with craftxr.msaClientId set.");
        }
    }

    // ---- Step 1: device code ---------------------------------------------------------------

    public DeviceCode startDeviceCode() throws IOException {
        requireConfigured();
        Map<String, String> form = new LinkedHashMap<>();
        form.put("client_id", clientId);
        form.put("scope", SCOPE);
        Transport.Response r = http.postForm(ep.deviceCode, form, null);
        JsonObject o = json(r);
        if (!r.ok()) throw oauthError("Requesting a sign-in code", o, r);
        long now = clock.now();
        return new DeviceCode(str(o, "user_code"), str(o, "verification_uri"), str(o, "device_code"),
                now + o.get("expires_in").getAsLong() * 1000L,
                o.has("interval") ? o.get("interval").getAsInt() : 5,
                o.has("message") ? o.get("message").getAsString() : null);
    }

    /**
     * Polls until the player approves, then completes steps 2-5.
     * @param cancelled checked between polls; returns AuthException(CANCELLED) when true.
     */
    public Account awaitDeviceCode(DeviceCode code, BooleanSupplier cancelled) throws IOException {
        requireConfigured();
        long interval = Math.max(1, code.intervalSec) * 1000L;
        while (true) {
            if (cancelled.getAsBoolean()) throw cancelled();
            if (clock.now() >= code.expiresAtMs) throw expired();
            try {
                sleeper.sleep(interval);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw cancelled();
            }
            if (cancelled.getAsBoolean()) throw cancelled();
            Map<String, String> form = new LinkedHashMap<>();
            form.put("grant_type", "urn:ietf:params:oauth:grant-type:device_code");
            form.put("client_id", clientId);
            form.put("device_code", code.deviceCode);
            Transport.Response r = http.postForm(ep.token, form, null);
            JsonObject o = json(r);
            if (r.ok()) {
                Log.i(TAG, "Microsoft account approved; continuing with Xbox Live");
                return completeFromMicrosoft(str(o, "access_token"), optStr(o, "refresh_token"));
            }
            String err = optStr(o, "error");
            if ("authorization_pending".equals(err)) continue;
            if ("slow_down".equals(err)) {
                interval += 5000;
                continue;
            }
            if ("expired_token".equals(err)) throw expired();
            if ("authorization_declined".equals(err)) {
                throw new AuthException(AuthException.Kind.DECLINED, "Sign-in declined",
                        "The sign-in request was declined. Start again if that was a mistake.");
            }
            throw oauthError("Waiting for sign-in approval", o, r);
        }
    }

    /** Renews a session with the stored Microsoft refresh token (no player interaction). */
    public Account refresh(Account previous) throws IOException {
        requireConfigured();
        if (previous.msRefreshToken == null) throw sessionExpired();
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "refresh_token");
        form.put("client_id", clientId);
        form.put("refresh_token", previous.msRefreshToken);
        form.put("scope", SCOPE);
        Transport.Response r = http.postForm(ep.token, form, null);
        JsonObject o = json(r);
        if (!r.ok()) {
            if ("invalid_grant".equals(optStr(o, "error"))) throw sessionExpired();
            throw oauthError("Refreshing the Microsoft session", o, r);
        }
        String newRefresh = optStr(o, "refresh_token");
        return completeFromMicrosoft(str(o, "access_token"), newRefresh != null ? newRefresh : previous.msRefreshToken);
    }

    // ---- Steps 2-5 ---------------------------------------------------------------------------

    Account completeFromMicrosoft(String msAccessToken, String msRefreshToken) throws IOException {
        // 2. Xbox Live
        JsonObject xblReq = new JsonObject();
        JsonObject props = new JsonObject();
        props.addProperty("AuthMethod", "RPS");
        props.addProperty("SiteName", "user.auth.xboxlive.com");
        props.addProperty("RpsTicket", "d=" + msAccessToken);
        xblReq.add("Properties", props);
        xblReq.addProperty("RelyingParty", "http://auth.xboxlive.com");
        xblReq.addProperty("TokenType", "JWT");
        Transport.Response xbl = http.postJson(ep.xbl, xblReq.toString(), xboxHeaders());
        if (!xbl.ok()) throw AuthException.service("Xbox Live sign-in", "HTTP " + xbl.code);
        JsonObject xblJ = json(xbl);
        String xblToken = str(xblJ, "Token");
        String uhs = userHash(xblJ);

        // 3. XSTS
        JsonObject xstsReq = new JsonObject();
        JsonObject xp = new JsonObject();
        xp.addProperty("SandboxId", "RETAIL");
        JsonArray tokens = new JsonArray();
        tokens.add(xblToken);
        xp.add("UserTokens", tokens);
        xstsReq.add("Properties", xp);
        xstsReq.addProperty("RelyingParty", "rp://api.minecraftservices.com/");
        xstsReq.addProperty("TokenType", "JWT");
        Transport.Response xsts = http.postJson(ep.xsts, xstsReq.toString(), xboxHeaders());
        JsonObject xstsJ = json(xsts);
        if (xsts.code == 401 && xstsJ.has("XErr")) throw AuthException.fromXErr(xstsJ.get("XErr").getAsLong());
        if (!xsts.ok()) throw AuthException.service("Xbox security token", "HTTP " + xsts.code);
        String xstsToken = str(xstsJ, "Token");

        // 4. Minecraft services
        JsonObject mcReq = new JsonObject();
        mcReq.addProperty("identityToken", "XBL3.0 x=" + uhs + ";" + xstsToken);
        Transport.Response mc = http.postJson(ep.mcLogin, mcReq.toString(), null);
        if (mc.code == 403 || mc.code == 401) {
            throw new AuthException(AuthException.Kind.CLIENT_NOT_APPROVED, "App not approved by Mojang",
                    "Minecraft services refused this app's sign-in (HTTP " + mc.code + "). The Microsoft app client ID "
                            + "must be approved by Mojang for Minecraft login - see docs/MICROSOFT_AUTH.md.");
        }
        if (!mc.ok()) throw AuthException.service("Minecraft sign-in", "HTTP " + mc.code);
        JsonObject mcJ = json(mc);
        String mcToken = str(mcJ, "access_token");
        long expiresIn = mcJ.has("expires_in") ? mcJ.get("expires_in").getAsLong() : 86400;

        // 5. Profile = ownership check
        Map<String, String> auth = Collections.singletonMap("Authorization", "Bearer " + mcToken);
        Transport.Response prof = http.get(ep.mcProfile, auth);
        if (prof.code == 404) {
            throw new AuthException(AuthException.Kind.NO_MINECRAFT, "Minecraft not owned",
                    "This Microsoft account does not own Minecraft: Java Edition, or has not created a Java profile yet "
                            + "(visit minecraft.net once). CraftXR only works with a purchased copy.");
        }
        if (!prof.ok()) throw AuthException.service("Minecraft profile", "HTTP " + prof.code);
        JsonObject p = json(prof);

        Account a = new Account();
        a.uuid = str(p, "id");
        a.name = str(p, "name");
        a.skinUrl = activeSkin(p);
        a.skinSlim = activeSkinSlim(p);
        a.mcAccessToken = mcToken;
        a.mcExpiresAtMs = clock.now() + expiresIn * 1000L;
        a.msRefreshToken = msRefreshToken;
        a.signedInAtMs = clock.now();
        Log.i(TAG, "Signed in as " + a.name);
        return a;
    }

    // ---- helpers --------------------------------------------------------------------------

    private static Map<String, String> xboxHeaders() {
        Map<String, String> h = new HashMap<>();
        h.put("x-xbl-contract-version", "1");
        return h;
    }

    private static String userHash(JsonObject xbl) throws AuthException {
        try {
            return xbl.getAsJsonObject("DisplayClaims").getAsJsonArray("xui").get(0).getAsJsonObject().get("uhs").getAsString();
        } catch (RuntimeException e) {
            throw AuthException.service("Xbox Live sign-in", "missing user hash");
        }
    }

    private static String activeSkin(JsonObject profile) {
        if (!profile.has("skins")) return null;
        for (JsonElement e : profile.getAsJsonArray("skins")) {
            JsonObject s = e.getAsJsonObject();
            if ("ACTIVE".equals(optStr(s, "state")) && s.has("url")) return s.get("url").getAsString();
        }
        return null;
    }

    private static boolean activeSkinSlim(JsonObject profile) {
        if (!profile.has("skins")) return false;
        for (JsonElement e : profile.getAsJsonArray("skins")) {
            JsonObject s = e.getAsJsonObject();
            if ("ACTIVE".equals(optStr(s, "state"))) return "SLIM".equalsIgnoreCase(optStr(s, "variant"));
        }
        return false;
    }

    private static JsonObject json(Transport.Response r) {
        try {
            JsonElement e = JsonParser.parseString(r.body);
            return e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
        } catch (RuntimeException e) {
            return new JsonObject();
        }
    }

    private static String str(JsonObject o, String key) throws AuthException {
        if (!o.has(key) || o.get(key).isJsonNull()) throw AuthException.service("Sign-in", "response missing " + key);
        return o.get(key).getAsString();
    }

    private static String optStr(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : null;
    }

    private AuthException oauthError(String step, JsonObject o, Transport.Response r) {
        String err = optStr(o, "error");
        if ("invalid_client".equals(err) || "unauthorized_client".equals(err)) {
            return new AuthException(AuthException.Kind.NOT_CONFIGURED, "Sign-in app misconfigured",
                    "Microsoft rejected the app client ID (" + err + "). Check the Azure app registration: personal "
                            + "Microsoft accounts and public client flows must be enabled.");
        }
        return AuthException.service(step, err != null ? err : "HTTP " + r.code);
    }

    private static AuthException expired() {
        return new AuthException(AuthException.Kind.CODE_EXPIRED, "Code expired",
                "The sign-in code expired before it was used. Start sign-in again for a new code.");
    }

    private static AuthException cancelled() {
        return new AuthException(AuthException.Kind.CANCELLED, "Sign-in cancelled", "Sign-in was cancelled.");
    }

    private static AuthException sessionExpired() {
        return new AuthException(AuthException.Kind.SESSION_EXPIRED, "Please sign in again",
                "Your Microsoft session expired or was revoked. Sign in again to keep playing.");
    }
}

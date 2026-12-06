package dev.craftxr.minecraft.auth;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collections;

import dev.craftxr.core.net.Transport;

/**
 * Public skin of a Java Edition player by name (Mojang's public profile API; no sign-in, metadata only).
 * Used for the skin preview; the texture itself comes from textures.minecraft.net.
 */
public final class SkinLookup {
    static final String PROFILES = "https://api.mojang.com/users/profiles/minecraft/";
    static final String SESSION = "https://sessionserver.mojang.com/session/minecraft/profile/";

    public static final class Skin {
        public final String name;
        public final String url;
        public final boolean slim;

        public Skin(String name, String url, boolean slim) {
            this.name = name;
            this.url = url;
            this.slim = slim;
        }
    }

    private SkinLookup() {}

    public static boolean validName(String name) {
        return name != null && name.matches("[A-Za-z0-9_]{1,16}");
    }

    /** @return the player's skin, or null if there is no such player or they use a default skin. */
    public static Skin byName(Transport http, String name) throws IOException {
        if (!validName(name)) throw new IOException("\"" + name + "\" is not a valid Minecraft name");
        Transport.Response r = http.get(PROFILES + name, Collections.<String, String>emptyMap());
        if (r.code == 204 || r.code == 404) return null;
        if (!r.ok()) throw new IOException("Mojang profile lookup failed (" + r.code + ")");
        JsonObject p = obj(r.body);
        String id = str(p, "id");
        if (id == null || !id.matches("[0-9a-fA-F]{32}")) return null;
        String realName = str(p, "name") != null ? str(p, "name") : name;

        r = http.get(SESSION + id, Collections.<String, String>emptyMap());
        if (r.code == 204 || r.code == 404) return null;
        if (!r.ok()) throw new IOException("Mojang skin lookup failed (" + r.code + ")");
        JsonObject profile = obj(r.body);
        if (!profile.has("properties")) return null;
        for (JsonElement e : profile.getAsJsonArray("properties")) {
            JsonObject prop = e.getAsJsonObject();
            if (!"textures".equals(str(prop, "name")) || str(prop, "value") == null) continue;
            JsonObject textures;
            try {
                textures = obj(new String(Base64.getDecoder().decode(str(prop, "value")), StandardCharsets.UTF_8));
            } catch (IllegalArgumentException bad) {
                return null;
            }
            JsonObject t = textures.has("textures") ? textures.getAsJsonObject("textures") : null;
            JsonObject skin = t != null && t.has("SKIN") ? t.getAsJsonObject("SKIN") : null;
            String url = skin != null ? str(skin, "url") : null;
            if (url == null) return null;
            boolean slim = skin.has("metadata") && "slim".equals(str(skin.getAsJsonObject("metadata"), "model"));
            return new Skin(realName, url, slim);
        }
        return null;
    }

    private static JsonObject obj(String body) {
        try {
            JsonElement e = JsonParser.parseString(body);
            return e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
        } catch (RuntimeException e) {
            return new JsonObject();
        }
    }

    private static String str(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : null;
    }
}

package dev.craftxr.minecraft.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import dev.craftxr.minecraft.FakeTransport;

public class SkinLookupTest {
    private static final String ID = "0123456789abcdef0123456789abcdef";

    @Test
    public void findsSkinUrlAndModel() throws Exception {
        String textures = "{\"textures\":{\"SKIN\":{\"url\":\"https://textures.minecraft.net/texture/abc\",\"metadata\":{\"model\":\"slim\"}}}}";
        String value = Base64.getEncoder().encodeToString(textures.getBytes(StandardCharsets.UTF_8));
        FakeTransport http = new FakeTransport()
                .on(SkinLookup.PROFILES + "alex_", 200, "{\"id\":\"" + ID + "\",\"name\":\"Alex_\"}")
                .on(SkinLookup.SESSION + ID, 200, "{\"id\":\"" + ID + "\",\"properties\":[{\"name\":\"textures\",\"value\":\"" + value + "\"}]}");
        SkinLookup.Skin s = SkinLookup.byName(http, "alex_");
        assertEquals("Alex_", s.name);
        assertEquals("https://textures.minecraft.net/texture/abc", s.url);
        assertTrue(s.slim);
    }

    @Test
    public void unknownPlayerAndBadNames() throws Exception {
        FakeTransport http = new FakeTransport().on(SkinLookup.PROFILES, 404, "");
        assertNull(SkinLookup.byName(http, "nobody"));
        try {
            SkinLookup.byName(http, "../evil");
            fail();
        } catch (java.io.IOException expected) {
            assertEquals(1, http.calls.size());
        }
    }
}

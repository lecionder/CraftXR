package dev.craftxr.minecraft.feed;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.List;

import dev.craftxr.minecraft.FakeTransport;

public class LauncherFeedTest {
    @Test public void parsesNewsAndSkipsBadItems() {
        List<LauncherFeed.Item> items = LauncherFeed.parseNews("{\"items\":["
                + "{\"title\":\"Hello\",\"body\":\"World\",\"date\":\"2026-12-06\"},"
                + "{\"title\":\"No date\",\"body\":\"x\"},"
                + "{\"title\":\"\",\"body\":\"x\",\"date\":\"2026-12-06\"},"
                + "42]}");
        assertEquals(1, items.size());
        assertEquals("Hello", items.get(0).title);
        assertTrue(LauncherFeed.parseNews("not json").isEmpty());
        assertTrue(LauncherFeed.parseNews("{\"items\":7}").isEmpty());
    }

    @Test public void findsOnlyNewerProperReleases() throws Exception {
        String page = "https://github.com/lecionder/CraftXR/releases/tag/v0.5.0";
        String rel = "{\"tag_name\":\"v0.5.0\",\"name\":\"CraftXR 0.5\",\"html_url\":\"" + page + "\",\"body\":\"Notes\"}";
        LauncherFeed.Release r = LauncherFeed.newerRelease(rel, "0.4.0-m4");
        assertNotNull(r);
        assertEquals("0.5.0", r.version);
        assertEquals(page, r.pageUrl);
        assertNull(LauncherFeed.newerRelease(rel, "0.5.0"));
        assertNull(LauncherFeed.newerRelease(rel, "0.6.0"));
        assertNull(LauncherFeed.newerRelease(rel.replace("\"name\"", "\"prerelease\":true,\"name\""), "0.4.0"));
        assertNull(LauncherFeed.newerRelease(rel.replace(page, "https://evil.example/x"), "0.4.0"));
    }

    @Test public void noReleaseYetIsNotAnError() throws Exception {
        FakeTransport http = new FakeTransport().on(LauncherFeed.RELEASE_URL, 404, "{\"message\":\"Not Found\"}");
        assertNull(LauncherFeed.newerRelease(http, "0.4.0"));
    }
}

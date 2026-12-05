package dev.craftxr.minecraft.install;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import org.junit.Test;

import java.util.Collections;
import java.util.List;

import dev.craftxr.core.net.Transport;
import dev.craftxr.core.net.UrlTransport;
import dev.craftxr.minecraft.SupportedVersions;
import dev.craftxr.minecraft.VersionManifest;

/**
 * Opt-in check against the real public APIs (metadata only - no game files are downloaded):
 *   tools/gradle.ps1 :minecraft:testDebugUnitTest -Pcraftxr.live=true --tests '*LiveApiCheck*'
 */
public class LiveApiCheck {
    private static boolean enabled() {
        return "true".equals(System.getProperty("craftxr.live")) || "true".equals(System.getenv("CRAFTXR_LIVE"));
    }

    @Test public void publicApisMatchOurParsers() throws Exception {
        assumeTrue(enabled());
        Transport http = new UrlTransport("CraftXR-dev-check/0.3");
        VersionManifest m = VersionManifest.parse(http.get(VersionManifest.URL, null).body);
        System.out.println("Mojang latest release: " + m.latest.release);

        for (SupportedVersions.Supported s : SupportedVersions.all()) {
            VersionManifest.Entry e = m.find(s.id);
            assertNotNull("Mojang lists " + s.id, e);
            VersionJson v = VersionJson.parse(http.get(e.url, null).body);
            int libs = 0;
            for (VersionJson.Library l : v.libraries) if (LibraryRules.include(l)) libs++;
            String loader = new FabricMeta(http).latestStableLoader(s.id);
            FabricMeta.Profile p = new FabricMeta(http).profile(s.id, loader);
            List<Modrinth.ModFile> mods = new Modrinth(http).resolve(s.id, InstallPlanner.VR_MODS, InstallPlanner.PERFORMANCE_MODS);
            StringBuilder ms = new StringBuilder();
            for (Modrinth.ModFile f : mods) ms.append(f.projectSlug).append('=').append(f.fileName).append(' ');
            System.out.println(s.id + ": java " + (v.javaVersion == null ? "?" : v.javaVersion.majorVersion)
                    + ", " + libs + "/" + v.libraries.size() + " libs kept, client " + (v.client().size / 1024 / 1024) + " MB"
                    + ", assets " + v.assetIndex.id + " (" + (v.assetIndex.totalSize / 1024 / 1024) + " MB)"
                    + ", fabric " + loader + " (" + p.libraries.size() + " libs), mods: " + ms);
            assertTrue(s.id + " has a Vivecraft Fabric build",
                    mods.stream().anyMatch(f -> f.fileName.toLowerCase().contains("vivecraft")));
        }
        assertTrue(Collections.emptyList().isEmpty());
    }
}

package dev.craftxr.minecraft.launch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BootProgressTest {
    @Test
    public void followsARealBoot() {
        BootProgress p = new BootProgress();
        assertEquals(BootProgress.Stage.JAVA, p.stage());
        assertTrue(p.line("[16:47:21] [main/INFO]: Loading Minecraft 1.21.1 with Fabric Loader 0.20.1"));
        assertEquals(BootProgress.Stage.MODS, p.stage());
        assertTrue(p.line("[16:47:25] [Datafixer Bootstrap/INFO]: 226 Datafixer optimizations took 835 milliseconds"));
        assertTrue(p.line("[16:47:33] [Render thread/INFO]: Setting user: Steve"));
        assertTrue(p.line("[16:47:36] [Render thread/INFO]: Reloading ResourceManager: vanilla, fabric"));
        assertTrue(p.line("[16:47:40] [Render thread/INFO]: Sound engine started"));
        assertFalse(p.line("[16:47:40] [Render thread/INFO]: Created: 1024x512x4 minecraft:textures/atlas/blocks.png-atlas"));
        assertTrue(p.line("[16:47:42] [Render thread/INFO]: Vivecraft: Connecting to OpenVR"));
        assertEquals(BootProgress.Stage.VR, p.stage());
    }

    @Test
    public void neverGoesBack() {
        BootProgress p = new BootProgress();
        p.line("[x] Reloading ResourceManager: vanilla");
        assertFalse(p.line("[x] Setting user: Steve"));
        assertFalse(p.line("unrelated"));
        assertEquals(BootProgress.Stage.RESOURCES, p.stage());
    }

    @Test
    public void displayCreepsButStaysInTheStage() {
        BootProgress.Stage s = BootProgress.Stage.GAME;
        assertEquals(s.start, BootProgress.display(s, 0, 5000), 1e-6);
        float mid = BootProgress.display(s, 5000, 5000);
        float late = BootProgress.display(s, 60000, 5000);
        assertTrue(mid > s.start && late > mid);
        assertTrue(late < s.end());
        assertTrue(BootProgress.display(BootProgress.Stage.VR, 999999, 1000) < 1f);
    }
}

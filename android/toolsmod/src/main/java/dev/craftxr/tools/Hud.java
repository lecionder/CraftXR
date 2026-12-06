package dev.craftxr.tools;

import net.minecraft.class_310;
import net.minecraft.class_327;
import net.minecraft.class_332;
import net.minecraft.class_746;

/** Bedrock-style "Show coordinates" and "Show days played" in the top-left corner of the HUD. */
public final class Hud {
    private Hud() {}

    /** InGameHud.render TAIL. */
    public static void render(class_332 ctx) {
        class_310 mc = class_310.method_1551();
        Prefs p = Prefs.get();
        if ((!p.showCoords && !p.showDays) || mc.field_1690.field_1842) return; // hidden HUD (F1)
        if (mc.method_53526().method_53536()) return; // the F3 screen shows all of it already
        class_746 player = mc.field_1724;
        if (player == null || mc.field_1687 == null) return;
        boolean tr = CraftXRTools.turkish(mc);
        class_327 font = mc.field_1772;
        String coords = null, days = null;
        if (p.showCoords) {
            coords = (tr ? "Konum: " : "Position: ") + player.method_31477() + ", " + player.method_31478() + ", "
                    + player.method_31479() + "  " + facing(tr, player.method_36454());
        }
        if (p.showDays) {
            long d = mc.field_1687.method_8532() / 24000L;
            days = (tr ? "Oynanan gün: " : "Days played: ") + d;
        }
        int x = 4, y = 4;
        int w = Math.max(coords == null ? 0 : font.method_1727(coords), days == null ? 0 : font.method_1727(days));
        int lines = (coords != null ? 1 : 0) + (days != null ? 1 : 0);
        ctx.method_25294(x - 2, y - 2, x + w + 2, y + lines * 10, 0x80000000);
        if (coords != null) {
            ctx.method_25303(font, coords, x, y, 0xFFFFFF);
            y += 10;
        }
        if (days != null) ctx.method_25303(font, days, x, y, 0xFFFFFF);
    }

    /** Minecraft yaw: 0 = south, 90 = west, 180 = north, 270 = east. */
    static String facing(boolean tr, float yaw) {
        int i = Math.floorMod(Math.round(yaw / 90f), 4);
        switch (i) {
            case 0: return tr ? "Güney" : "South";
            case 1: return tr ? "Batı" : "West";
            case 2: return tr ? "Kuzey" : "North";
            default: return tr ? "Doğu" : "East";
        }
    }
}

package dev.craftxr.tools;

import net.minecraft.class_2561;
import net.minecraft.class_310;
import net.minecraft.class_332;
import net.minecraft.class_4185;
import net.minecraft.class_437;

/** Buttons on a circle around a Close button: the F3 menu, and the game mode choice it opens. */
public final class RadialScreen extends class_437 {
    interface Action {
        void run(class_310 mc);
    }

    // GLFW key codes of the F3 combinations
    private static final int KEY_B = 66, KEY_C = 67, KEY_D = 68, KEY_G = 71, KEY_H = 72, KEY_T = 84;

    private final String[] labels;
    private final Action[] actions;
    private final String closeLabel;

    private RadialScreen(String title, String closeLabel, String[] labels, Action[] actions) {
        super(class_2561.method_43470(title));
        this.labels = labels;
        this.actions = actions;
        this.closeLabel = closeLabel;
    }

    /** The eight F3 functions, clockwise from the top. */
    static RadialScreen f3(class_310 mc) {
        boolean tr = CraftXRTools.turkish(mc);
        String[] labels = tr
                ? new String[]{"Hata ayıklama ekranı", "Çarpışma kutuları", "Chunk sınırları", "Gelişmiş ipuçları",
                "Kaynakları yenile", "Koordinatları kopyala", "Oyun modu", "Sohbeti temizle"}
                : new String[]{"Debug screen", "Hitboxes", "Chunk borders", "Advanced tooltips",
                "Reload resources", "Copy coordinates", "Game mode", "Clear chat"};
        Action[] actions = {
                c -> c.method_53526().method_53539(),
                c -> CraftXRTools.f3(c, KEY_B),
                c -> CraftXRTools.f3(c, KEY_G),
                c -> CraftXRTools.f3(c, KEY_H),
                c -> CraftXRTools.f3(c, KEY_T),
                c -> CraftXRTools.f3(c, KEY_C),
                // Vanilla's F3 + F4 switcher only works while F3 is held down, which VR can't do: send the
                // same /gamemode command it sends (needs cheats or operator rights, like F3 + F4).
                c -> c.method_1507(gameModes(c)),
                c -> CraftXRTools.f3(c, KEY_D),
        };
        return new RadialScreen(tr ? "F3 menüsü" : "F3 menu", tr ? "Kapat" : "Close", labels, actions);
    }

    static RadialScreen gameModes(class_310 mc) {
        boolean tr = CraftXRTools.turkish(mc);
        String[] labels = tr
                ? new String[]{"Hayatta kalma", "Yaratıcı", "Macera", "İzleyici"}
                : new String[]{"Survival", "Creative", "Adventure", "Spectator"};
        Action[] actions = {
                c -> CraftXRTools.command(c, "gamemode survival"),
                c -> CraftXRTools.command(c, "gamemode creative"),
                c -> CraftXRTools.command(c, "gamemode adventure"),
                c -> CraftXRTools.command(c, "gamemode spectator"),
        };
        return new RadialScreen(tr ? "Oyun modu" : "Game mode", tr ? "Kapat" : "Close", labels, actions);
    }

    @Override
    protected void method_25426() {
        int w = field_22789, h = field_22790;
        int bw = Math.min(120, Math.max(80, w / 4)), bh = 20;
        int cx = w / 2, cy = h / 2 + 6;
        double rx = Math.max(bw, Math.min(150, w / 2.0 - bw / 2.0 - 8));
        double ry = Math.max(bh * 2, Math.min(80, h / 2.0 - bh - 18));
        int n = labels.length;
        for (int i = 0; i < n; i++) {
            double a = -Math.PI / 2 + i * 2 * Math.PI / n;
            int x = (int) Math.round(cx + rx * Math.cos(a) - bw / 2.0);
            int y = (int) Math.round(cy + ry * Math.sin(a) - bh / 2.0);
            Action action = actions[i];
            method_37063(class_4185.method_46430(class_2561.method_43470(labels[i]), b -> {
                class_310 mc = field_22787;
                mc.method_1507(null);
                action.run(mc);
            }).method_46434(x, y, bw, bh).method_46431());
        }
        int closeW = 60;
        method_37063(class_4185.method_46430(class_2561.method_43470(closeLabel), b -> method_25419())
                .method_46434(cx - closeW / 2, cy - bh / 2, closeW, bh).method_46431());
    }

    @Override
    public void method_25394(class_332 context, int mouseX, int mouseY, float delta) {
        super.method_25394(context, mouseX, mouseY, delta);
        context.method_27534(field_22793, field_22785, field_22789 / 2, 8, 0xFFFFFF);
    }

    /** Keep the world running so the toggles show at once. */
    @Override
    public boolean method_25421() {
        return false;
    }
}

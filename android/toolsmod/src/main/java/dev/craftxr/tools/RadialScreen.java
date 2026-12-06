package dev.craftxr.tools;

import net.minecraft.class_2561;
import net.minecraft.class_310;
import net.minecraft.class_332;
import net.minecraft.class_4185;
import net.minecraft.class_437;

import java.util.List;
import java.util.function.Function;

/**
 * Buttons on a circle around a center button (Back in a submenu, Close in the main menu). The menus themselves are
 * built by {@link Menus}.
 */
public final class RadialScreen extends class_437 {
    interface Action {
        void run(class_310 mc);
    }

    /** One button. */
    static final class Entry {
        final String label;
        final Action action;
        /** Toggles stay open and show their new state; everything else closes the menu first. */
        final boolean keepOpen;

        private Entry(String label, Action action, boolean keepOpen) {
            this.label = label;
            this.action = action;
            this.keepOpen = keepOpen;
        }

        /** Runs and closes the menu. */
        static Entry run(String label, Action action) {
            return new Entry(label, action, false);
        }

        /** Opens another menu (the action sets the screen). */
        static Entry open(String label, Function<class_310, class_437> menu) {
            return new Entry(label + "  ›", mc -> mc.method_1507(menu.apply(mc)), true);
        }

        /** Runs and redraws this menu (for toggles). */
        static Entry toggle(String label, Action action) {
            return new Entry(label, action, true);
        }
    }

    private final List<Entry> entries;
    private final Function<class_310, class_437> self;
    private final Function<class_310, class_437> back;
    private final String centerLabel;

    /**
     * @param self rebuilds this menu (after a toggle)
     * @param back the menu the center button returns to, or null for Close
     */
    RadialScreen(String title, List<Entry> entries, Function<class_310, class_437> self,
                 Function<class_310, class_437> back, boolean turkish) {
        super(class_2561.method_43470(title));
        this.entries = entries;
        this.self = self;
        this.back = back;
        this.centerLabel = back != null ? (turkish ? "‹ Geri" : "‹ Back") : (turkish ? "Kapat" : "Close");
    }

    @Override
    protected void method_25426() {
        int w = field_22789, h = field_22790;
        int bw = Math.min(140, Math.max(80, w / 3 - 8)), bh = 20;
        int cx = w / 2, cy = h / 2 + 6;
        double rx = Math.max(bw * 0.8, Math.min(150, w / 2.0 - bw / 2.0 - 6));
        double ry = Math.max(bh * 2, Math.min(80, h / 2.0 - bh - 18));
        int n = entries.size();
        for (int i = 0; i < n; i++) {
            double a = -Math.PI / 2 + i * 2 * Math.PI / n;
            int x = (int) Math.round(cx + rx * Math.cos(a) - bw / 2.0);
            int y = (int) Math.round(cy + ry * Math.sin(a) - bh / 2.0);
            Entry e = entries.get(i);
            method_37063(class_4185.method_46430(class_2561.method_43470(e.label), b -> press(e))
                    .method_46434(x, y, bw, bh).method_46431());
        }
        int centerW = 64;
        method_37063(class_4185.method_46430(class_2561.method_43470(centerLabel), b -> {
            if (back != null) field_22787.method_1507(back.apply(field_22787));
            else method_25419();
        }).method_46434(cx - centerW / 2, cy - bh / 2, centerW, bh).method_46431());
    }

    private void press(Entry e) {
        class_310 mc = field_22787;
        if (!e.keepOpen) mc.method_1507(null);
        e.action.run(mc);
        // A toggle that did not open another screen: show the new state.
        if (e.keepOpen && mc.field_1755 == this) mc.method_1507(self.apply(mc));
    }

    @Override
    public void method_25394(class_332 context, int mouseX, int mouseY, float delta) {
        super.method_25394(context, mouseX, mouseY, delta);
        context.method_27534(field_22793, field_22785, field_22789 / 2, 8, 0xFFFFFF);
    }

    /** Keep the world running so changes show at once. */
    @Override
    public boolean method_25421() {
        return false;
    }
}

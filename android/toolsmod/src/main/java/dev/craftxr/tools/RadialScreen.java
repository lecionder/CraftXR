package dev.craftxr.tools;

import net.minecraft.class_2561;
import net.minecraft.class_310;
import net.minecraft.class_332;
import net.minecraft.class_4185;
import net.minecraft.class_437;

import java.util.List;
import java.util.function.Function;

/**
 * A CraftXR menu page: its buttons in an evenly spaced grid, Back (submenu) or Close (main menu) below. The menus
 * themselves are built by {@link Menus}. (The name is from the first version, which placed buttons on a ring.)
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
    private final String titleText;

    /**
     * @param self rebuilds this menu (after a toggle)
     * @param back the menu the center button returns to, or null for Close
     */
    RadialScreen(String title, List<Entry> entries, Function<class_310, class_437> self,
                 Function<class_310, class_437> back, boolean turkish) {
        super(class_2561.method_43470(title));
        this.titleText = title;
        this.entries = entries;
        this.self = self;
        this.back = back;
        this.centerLabel = back != null ? (turkish ? "‹ Geri" : "‹ Back") : (turkish ? "Kapat" : "Close");
    }

    /** Space between buttons (GUI pixels). */
    private static final int GAP = 6;
    private static final int BH = 20;

    /**
     * A tidy grid instead of a ring: 1–3 columns of equal-width buttons, sized to the longest label and to the
     * screen, rows spaced so nothing touches; Back / Close sits alone below the grid.
     */
    @Override
    protected void method_25426() {
        int w = field_22789, h = field_22790;
        int n = entries.size();
        int longest = 0;
        for (Entry e : entries) longest = Math.max(longest, field_22793.method_1727(e.label));
        int want = Math.max(110, longest + 24);
        int top = 26, bottomRow = BH + GAP * 2 + 4;
        int availH = h - top - bottomRow;
        int cols = 1;
        // More columns only when the rows would not fit, or when there is room for two comfortably.
        while (cols < 3 && (rows(n, cols) * (BH + GAP) - GAP > availH || (cols == 1 && n > 4 && w >= 2 * want + 3 * GAP))) cols++;
        int bw = Math.min(want, (w - (cols + 1) * GAP) / cols);
        int rows = rows(n, cols);
        int gridW = cols * bw + (cols - 1) * GAP;
        int gridH = rows * (BH + GAP) - GAP;
        int x0 = (w - gridW) / 2;
        CraftXRTools.log("menu '" + titleText + "': " + n + " buttons, " + cols + " columns, screen " + w + "x" + h);
        int y0 = top + Math.max(0, (availH - gridH) / 2);
        for (int i = 0; i < n; i++) {
            // Fill column by column, so related items (listed together in Menus) stay together.
            int col = i / rows, row = i % rows;
            int x = x0 + col * (bw + GAP);
            int y = y0 + row * (BH + GAP);
            Entry e = entries.get(i);
            method_37063(class_4185.method_46430(class_2561.method_43470(e.label), b -> press(e))
                    .method_46434(x, y, bw, BH).method_46431());
        }
        int centerW = Math.max(80, field_22793.method_1727(centerLabel) + 24);
        method_37063(class_4185.method_46430(class_2561.method_43470(centerLabel), b -> {
            if (back != null) field_22787.method_1507(back.apply(field_22787));
            else method_25419();
        }).method_46434(w / 2 - centerW / 2, Math.min(h - BH - 6, y0 + gridH + GAP * 2 + 4), centerW, BH).method_46431());
    }

    private static int rows(int n, int cols) {
        return (n + cols - 1) / cols;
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
        context.method_27534(field_22793, field_22785, field_22789 / 2, 10, 0xFFFFFF);
    }

    /** Keep the world running so changes show at once. */
    @Override
    public boolean method_25421() {
        return false;
    }
}

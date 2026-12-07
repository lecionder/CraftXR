package dev.craftxr.tools;

import dev.craftxr.tools.RadialScreen.Entry;

import net.minecraft.class_1132;
import net.minecraft.class_1294;
import net.minecraft.class_1928;
import net.minecraft.class_2338;
import net.minecraft.class_2561;
import net.minecraft.class_310;
import net.minecraft.class_4208;
import net.minecraft.class_437;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The CraftXR Menu and its submenus. Commands go to the server like typed ones, so the cheat commands (time,
 * weather, effects, game rules, game mode, teleport) need cheats on in singleplayer or operator rights on a server;
 * the server answers in chat either way.
 */
final class Menus {
    // GLFW key codes of the F3 combinations
    private static final int KEY_B = 66, KEY_C = 67, KEY_D = 68, KEY_G = 71, KEY_H = 72, KEY_T = 84;

    private Menus() {}

    private static String t(boolean tr, String english, String turkish) {
        return tr ? turkish : english;
    }

    private static String onOff(boolean tr, boolean on) {
        return on ? t(tr, "On", "Açık") : t(tr, "Off", "Kapalı");
    }

    // ---- Main -------------------------------------------------------------------------------------------

    static class_437 main(class_310 mc) {
        boolean tr = CraftXRTools.turkish(mc);
        Prefs p = Prefs.get();
        boolean hudHidden = mc.field_1690.field_1842;
        List<Entry> e = Arrays.asList(
                Entry.open(t(tr, "F3 menu", "F3 menüsü"), Menus::f3),
                Entry.open(t(tr, "Quick commands", "Hızlı komutlar"), Menus::quick),
                Entry.open(t(tr, "Game rules", "Oyun kuralları"), Menus::rules),
                // Vanilla's F3 + F4 switcher only works while F3 is held down, which VR can't do: this menu sends the
                // same /gamemode command it sends.
                Entry.open(t(tr, "Game mode", "Oyun modu"), c -> gameModes(c, Menus::main)),
                Entry.open(t(tr, "Camera", "Kamera"), Menus::camera),
                Entry.toggle(t(tr, "Coordinates: ", "Koordinatlar: ") + onOff(tr, p.showCoords), c -> p.setShowCoords(!p.showCoords)),
                Entry.toggle(t(tr, "Day counter: ", "Gün sayacı: ") + onOff(tr, p.showDays), c -> p.setShowDays(!p.showDays)),
                Entry.toggle(t(tr, "Wrist panel: ", "Bilek paneli: ") + onOff(tr, p.wristPanel), c -> p.setWristPanel(!p.wristPanel)),
                Entry.run(hudHidden ? t(tr, "Show HUD (F1)", "Arayüzü göster (F1)") : t(tr, "Hide HUD (F1)", "Arayüzü gizle (F1)"),
                        c -> c.field_1690.field_1842 = !c.field_1690.field_1842),
                Entry.run(t(tr, "Last death point", "Son ölüm yeri"), Menus::showDeathPoint));
        return new RadialScreen("CraftXR Menu", e, Menus::main, null, tr);
    }

    // ---- Camera -----------------------------------------------------------------------------------------

    static class_437 camera(class_310 mc) {
        boolean tr = CraftXRTools.turkish(mc);
        Prefs p = Prefs.get();
        if (!FloatCam.available()) {
            return new RadialScreen(t(tr, "Camera", "Kamera"), Arrays.asList(
                    Entry.run(t(tr, "Needs Vivecraft in VR", "VR’da Vivecraft gerekli"), c -> { })), Menus::camera, Menus::main, tr);
        }
        boolean on = FloatCam.visible();
        String[] modes = tr ? new String[]{"Sabit", "Takip", "Selfie", "Sabitlenmiş bakış"}
                : new String[]{"Fixed", "Follow", "Selfie", "Steady view"};
        String[] levels = tr ? new String[]{"Az", "Orta", "Çok"} : new String[]{"Low", "Medium", "High"};
        String[] dists = tr ? new String[]{"Yakın", "Orta", "Uzak"} : new String[]{"Near", "Medium", "Far"};
        int fov = FloatCam.fov();
        int nextFov = FloatCam.FOVS[0];
        for (int k = 0; k < FloatCam.FOVS.length; k++) if (FloatCam.FOVS[k] > fov) {
            nextFov = FloatCam.FOVS[k];
            break;
        }
        int nf = nextFov;
        List<Entry> e = new java.util.ArrayList<>();
        e.add(Entry.toggle(t(tr, "Camera: ", "Kamera: ") + onOff(tr, on), FloatCam::toggle));
        e.add(Entry.toggle(t(tr, "Mode: ", "Mod: ") + modes[Math.max(0, Math.min(3, p.camMode))],
                c -> p.setCam((p.camMode + 1) % 4, p.camSmooth, p.camDist)));
        e.add(Entry.toggle(t(tr, "Smoothing: ", "Yumuşaklık: ") + levels[Math.max(0, Math.min(2, p.camSmooth))],
                c -> p.setCam(p.camMode, (p.camSmooth + 1) % 3, p.camDist)));
        e.add(Entry.toggle(t(tr, "Distance: ", "Mesafe: ") + dists[Math.max(0, Math.min(2, p.camDist))],
                c -> p.setCam(p.camMode, p.camSmooth, (p.camDist + 1) % 3)));
        e.add(Entry.toggle(t(tr, "Field of view: ", "Görüş açısı: ") + fov + "°", c -> FloatCam.setFov(nf)));
        e.add(Entry.toggle(t(tr, "Bring it here", "Önüme getir"), c -> FloatCam.bringHere()));
        e.add(Entry.run(t(tr, "Take a photo", "Fotoğraf çek"), c -> FloatCam.photo()));
        return new RadialScreen(t(tr, "Camera", "Kamera"), e, Menus::camera, Menus::main, tr);
    }

    // ---- F3 ---------------------------------------------------------------------------------------------

    static class_437 f3(class_310 mc) {
        boolean tr = CraftXRTools.turkish(mc);
        List<Entry> e = Arrays.asList(
                Entry.run(t(tr, "Debug screen", "Hata ayıklama ekranı"), c -> c.method_53526().method_53539()),
                Entry.run(t(tr, "Hitboxes", "Çarpışma kutuları"), c -> CraftXRTools.f3(c, KEY_B)),
                Entry.run(t(tr, "Chunk borders", "Chunk sınırları"), c -> CraftXRTools.f3(c, KEY_G)),
                Entry.run(t(tr, "Advanced tooltips", "Gelişmiş ipuçları"), c -> CraftXRTools.f3(c, KEY_H)),
                Entry.run(t(tr, "Reload resources", "Kaynakları yenile"), c -> CraftXRTools.f3(c, KEY_T)),
                Entry.run(t(tr, "Copy coordinates", "Koordinatları kopyala"), c -> CraftXRTools.f3(c, KEY_C)),
                Entry.run(t(tr, "Clear chat", "Sohbeti temizle"), c -> CraftXRTools.f3(c, KEY_D)));
        return new RadialScreen(t(tr, "F3 menu", "F3 menüsü"), e, Menus::f3, Menus::main, tr);
    }

    static class_437 gameModes(class_310 mc, java.util.function.Function<class_310, class_437> back) {
        boolean tr = CraftXRTools.turkish(mc);
        List<Entry> e = Arrays.asList(
                Entry.run(t(tr, "Survival", "Hayatta kalma"), c -> CraftXRTools.command(c, "gamemode survival")),
                Entry.run(t(tr, "Creative", "Yaratıcı"), c -> CraftXRTools.command(c, "gamemode creative")),
                Entry.run(t(tr, "Adventure", "Macera"), c -> CraftXRTools.command(c, "gamemode adventure")),
                Entry.run(t(tr, "Spectator", "İzleyici"), c -> CraftXRTools.command(c, "gamemode spectator")));
        return new RadialScreen(t(tr, "Game mode", "Oyun modu"), e, c -> gameModes(c, back), back, tr);
    }

    // ---- Quick commands ---------------------------------------------------------------------------------

    static class_437 quick(class_310 mc) {
        boolean tr = CraftXRTools.turkish(mc);
        boolean nightVision = mc.field_1724 != null && mc.field_1724.method_6059(class_1294.field_5925);
        List<Entry> e = Arrays.asList(
                Entry.run(t(tr, "Make it day", "Gündüz yap"), c -> CraftXRTools.command(c, "time set day")),
                Entry.run(t(tr, "Make it night", "Gece yap"), c -> CraftXRTools.command(c, "time set night")),
                Entry.run(t(tr, "Clear weather", "Açık hava"), c -> CraftXRTools.command(c, "weather clear")),
                Entry.run(t(tr, "Rain", "Yağmur"), c -> CraftXRTools.command(c, "weather rain")),
                Entry.run(t(tr, "Thunderstorm", "Fırtına"), c -> CraftXRTools.command(c, "weather thunder")),
                Entry.run(t(tr, "Heal and feed", "Can ve açlığı doldur"), c -> {
                    CraftXRTools.command(c, "effect give @s instant_health 1 4 true");
                    CraftXRTools.command(c, "effect give @s saturation 1 9 true");
                }),
                Entry.run(t(tr, "Night vision: ", "Gece görüşü: ") + onOff(tr, nightVision), c -> CraftXRTools.command(c,
                        nightVision ? "effect clear @s night_vision" : "effect give @s night_vision infinite 0 true")),
                Entry.run(t(tr, "Go to last death", "Ölüm yerine ışınlan"), Menus::teleportToDeathPoint));
        return new RadialScreen(t(tr, "Quick commands", "Hızlı komutlar"), e, Menus::quick, Menus::main, tr);
    }

    private static Optional<class_4208> deathPoint(class_310 mc) {
        return mc.field_1724 == null ? Optional.empty() : mc.field_1724.method_43122();
    }

    private static void showDeathPoint(class_310 mc) {
        boolean tr = CraftXRTools.turkish(mc);
        Optional<class_4208> death = deathPoint(mc);
        String msg;
        if (death.isPresent()) {
            class_2338 p = death.get().comp_2208();
            msg = t(tr, "Last death: ", "Son ölüm yeri: ") + p.method_10263() + " " + p.method_10264() + " "
                    + p.method_10260() + " (" + dimensionName(tr, String.valueOf(death.get().comp_2207().method_29177())) + ")";
        } else {
            msg = t(tr, "No death point in this world yet.", "Bu dünyada henüz ölüm yeri yok.");
        }
        chat(mc, msg);
    }

    private static void teleportToDeathPoint(class_310 mc) {
        Optional<class_4208> death = deathPoint(mc);
        if (!death.isPresent()) {
            showDeathPoint(mc);
            return;
        }
        class_2338 p = death.get().comp_2208();
        String dim = String.valueOf(death.get().comp_2207().method_29177());
        if (!dim.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) return;
        CraftXRTools.command(mc, "execute in " + dim + " run tp @s " + p.method_10263() + " " + p.method_10264()
                + " " + p.method_10260());
    }

    private static String dimensionName(boolean tr, String id) {
        switch (id) {
            case "minecraft:overworld": return t(tr, "Overworld", "Dünya");
            case "minecraft:the_nether": return "Nether";
            case "minecraft:the_end": return "End";
            default: return id;
        }
    }

    static void chat(class_310 mc, String msg) {
        if (mc.field_1705 != null) mc.field_1705.method_1743().method_1812(class_2561.method_43470("[CraftXR] " + msg));
    }

    // ---- Game rules -------------------------------------------------------------------------------------

    /** What we just set (the integrated server applies commands a moment later), with the time it was set. */
    private static final Map<String, Object[]> PENDING = new HashMap<>();
    private static final long PENDING_MS = 3000;

    private static final class Rule {
        final class_1928.class_4313<?> key;
        final String name, english, turkish;

        Rule(class_1928.class_4313<?> key, String name, String english, String turkish) {
            this.key = key;
            this.name = name;
            this.english = english;
            this.turkish = turkish;
        }
    }

    private static List<Rule> ruleList() {
        return Arrays.asList(
                new Rule(class_1928.field_19389, "keepInventory", "Keep inventory", "Envanteri koru"),
                new Rule(class_1928.field_19396, "doDaylightCycle", "Daylight cycle", "Gün döngüsü"),
                new Rule(class_1928.field_19406, "doWeatherCycle", "Weather cycle", "Hava döngüsü"),
                new Rule(class_1928.field_19390, "doMobSpawning", "Mob spawning", "Yaratık doğması"),
                new Rule(class_1928.field_19388, "mobGriefing", "Mob griefing", "Yaratık tahribatı"),
                new Rule(class_1928.field_19387, "doFireTick", "Fire spread", "Ateş yayılması"),
                new Rule(class_1928.field_20635, "fallDamage", "Fall damage", "Düşme hasarı"),
                new Rule(class_1928.field_20638, "doImmediateRespawn", "Instant respawn", "Anında yeniden doğma"));
    }

    /** The rule's value in singleplayer, or null on a server (the client doesn't know it there). */
    private static Boolean ruleValue(class_310 mc, Rule r) {
        Object[] p = PENDING.get(r.name);
        if (p != null && System.currentTimeMillis() - (Long) p[1] < PENDING_MS) return (Boolean) p[0];
        class_1132 server = mc.method_1576();
        if (server == null) return null;
        try {
            return server.method_3767().method_8355(r.key);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void setRule(class_310 mc, Rule r, boolean value) {
        PENDING.put(r.name, new Object[]{value, System.currentTimeMillis()});
        CraftXRTools.command(mc, "gamerule " + r.name + " " + value);
    }

    static class_437 rules(class_310 mc) {
        boolean tr = CraftXRTools.turkish(mc);
        List<Entry> e = new java.util.ArrayList<>();
        for (Rule r : ruleList()) {
            String label = tr ? r.turkish : r.english;
            Boolean value = ruleValue(mc, r);
            if (value != null) {
                e.add(Entry.toggle(label + ": " + onOff(tr, value), c -> setRule(c, r, !value)));
            } else {
                e.add(Entry.open(label, c -> ruleChoice(c, r)));
            }
        }
        return new RadialScreen(t(tr, "Game rules", "Oyun kuralları"), e, Menus::rules, Menus::main, tr);
    }

    /** On a server: pick on or off (the current value isn't known). */
    private static class_437 ruleChoice(class_310 mc, Rule r) {
        boolean tr = CraftXRTools.turkish(mc);
        List<Entry> e = Arrays.asList(
                Entry.run(onOff(tr, true), c -> setRule(c, r, true)),
                Entry.run(onOff(tr, false), c -> setRule(c, r, false)));
        return new RadialScreen(tr ? r.turkish : r.english, e, c -> ruleChoice(c, r), Menus::rules, tr);
    }
}

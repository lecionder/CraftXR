package dev.craftxr.launcher;

import android.app.Activity;
import android.content.Intent;
import android.view.View;
import android.widget.TextView;


import java.io.File;
import java.util.Locale;

import dev.craftxr.core.LauncherConfig;
import dev.craftxr.core.PerfProfile;
import dev.craftxr.vr.XrDevice;
import dev.craftxr.launcher.ui.CxDialog;
import dev.craftxr.launcher.ui.CxToast;
import dev.craftxr.launcher.ui.CxSwitch;
import dev.craftxr.launcher.ui.CxSlider;
import dev.craftxr.launcher.ui.CxSegmented;

/** Settings pane of the launcher (layout/screen_settings.xml). Every change is persisted immediately. */
final class SettingsScreen {
    private final Activity a;
    private final View root;
    private final java.util.concurrent.Executor disk;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private int scanGen;

    SettingsScreen(Activity a, View root, java.util.concurrent.Executor disk) {
        this.a = a;
        this.root = root;
        this.disk = disk;
        CraftXRApp app = CraftXRApp.get();
        LauncherConfig c = app.config();

        findViewById(R.id.diagnosticsButton).setOnClickListener(v ->
                a.startActivity(new Intent(a, DiagnosticsActivity.class)));

        TextView memLabel = findViewById(R.id.memoryLabel);
        CxSlider mem = findViewById(R.id.memorySlider);
        mem.setValue(Math.round(c.memoryMb / 256f) * 256f);
        memLabel.setText(getString(R.string.memory) + ": " + c.memoryMb + " MB");
        mem.addOnChangeListener((s, value, fromUser) -> {
            c.memoryMb = (int) value;
            memLabel.setText(getString(R.string.memory) + ": " + c.memoryMb + " MB");
            app.saveConfig();
        });

        findViewById(R.id.clearCacheButton).setOnClickListener(v -> confirmClearCache(app));
        bindLanguage(app, c);
        bindPerformance(app, c);
        bindComfort(app, c);

        bindSwitch(R.id.perfModsSwitch, c.performanceMods, v -> c.performanceMods = v, app);
        bindSwitch(R.id.menuWorldSwitch, c.menuWorld, v -> c.menuWorld = v, app);
        bindSwitch(R.id.craftxrModsSwitch, c.craftxrMods, v -> c.craftxrMods = v, app);
        bindSwitch(R.id.autoBackupSwitch, c.autoBackup, v -> c.autoBackup = v, app);
        findViewById(R.id.showGuideButton).setOnClickListener(v -> {
            if (a instanceof LauncherActivity) ((LauncherActivity) a).showGuide();
        });
        bindSwitch(R.id.devImmersiveSwitch, c.devImmersiveTest, v -> c.devImmersiveTest = v, app);
        bindSwitch(R.id.verboseSwitch, c.verboseLogging, v -> c.verboseLogging = v, app);

        File log = app.logFile();
        ((TextView) findViewById(R.id.aboutText)).setText(
                "CraftXR " + BuildConfig.VERSION_NAME + " (milestone " + BuildConfig.MILESTONE + ")\n"
                        + getString(R.string.about_device, XrDevice.describe()) + "\n"
                        + getString(R.string.about_head_tracking, String.valueOf(XrDevice.hasHeadTracking(a))) + "\n"
                        + (log != null ? getString(R.string.open_logs, log.getAbsolutePath()) + "\n" : "")
                        + getString(R.string.about_data, app.paths().external.getAbsolutePath()) + "\n\n"
                        + getString(R.string.about_disclaimer));
    }

    /** The app language can also be changed in Android's settings: the saved choice follows it. */
    static void syncLanguage(CraftXRApp app) {
        LauncherConfig c = app.config();
        androidx.core.os.LocaleListCompat locales = androidx.appcompat.app.AppCompatDelegate.getApplicationLocales();
        String current = locales.isEmpty() || locales.get(0) == null ? "" : locales.get(0).getLanguage();
        if (!current.equals(c.language) && (current.isEmpty() || current.equals("en") || current.equals("tr"))) {
            c.language = current;
            app.saveConfig();
        }
    }

    /** Launcher language (per-app locale; the activity is recreated) and Minecraft's language at the next start. */
    private void bindLanguage(CraftXRApp app, LauncherConfig c) {
        CxSegmented group = findViewById(R.id.languageGroup);
        syncLanguage(app);
        group.check("tr".equals(c.language) ? R.id.langTurkish : "en".equals(c.language) ? R.id.langEnglish : R.id.langSystem);
        group.addOnButtonCheckedListener((g, id, checked) -> {
            if (!checked) return;
            String lang = id == R.id.langTurkish ? "tr" : id == R.id.langEnglish ? "en" : "";
            if (lang.equals(c.language)) return;
            c.language = lang;
            app.saveConfig();
            androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(lang.isEmpty()
                    ? androidx.core.os.LocaleListCompat.getEmptyLocaleList()
                    : androidx.core.os.LocaleListCompat.forLanguageTags(lang));
        });
    }

    /** Called each time the pane is shown: measures storage in the background. */
    void onShow() {
        CraftXRApp app = CraftXRApp.get();
        int gen = ++scanGen;
        java.util.List<dev.craftxr.minecraft.Instance> instances = new java.util.ArrayList<>(app.instances().list());
        disk.execute(() -> {
            java.util.List<String[]> rows = new java.util.ArrayList<>();
            long total = 0;
            for (dev.craftxr.minecraft.Instance i : instances) {
                long b = dev.craftxr.core.StorageUsage.sizeOf(app.instances().dirOf(i));
                total += b;
                rows.add(new String[]{getString(R.string.storage_instance, i.name), Format.bytes(b)});
            }
            long[] parts = {
                    dev.craftxr.core.StorageUsage.sizeOf(app.paths().minecraftHome()),
                    dev.craftxr.core.StorageUsage.sizeOf(app.paths().runtimesDir()),
                    dev.craftxr.core.StorageUsage.sizeOf(cacheDir(app)),
                    dev.craftxr.core.StorageUsage.sizeOf(app.paths().logDir())
                            + dev.craftxr.core.StorageUsage.sizeOf(app.paths().crashDir())};
            int[] labels = {R.string.storage_game_files, R.string.storage_java, R.string.storage_cache, R.string.storage_logs};
            for (int k = 0; k < parts.length; k++) {
                total += parts[k];
                rows.add(new String[]{getString(labels[k]), Format.bytes(parts[k])});
            }
            long used = total;
            long free = app.paths().external.getUsableSpace();
            main.post(() -> {
                if (gen != scanGen) return;
                ((TextView) findViewById(R.id.storageSummary)).setText(
                        getString(R.string.storage_summary, Format.bytes(used), Format.bytes(free)));
                android.widget.LinearLayout box = findViewById(R.id.storageRows);
                box.removeAllViews();
                for (String[] r : rows) box.addView(storageRow(r[0], r[1]));
                findViewById(R.id.clearCacheButton).setTag(parts[2]);
            });
        });
    }

    private View storageRow(String label, String size) {
        android.widget.LinearLayout row = new android.widget.LinearLayout(a);
        row.setPadding(0, (int) (4 * a.getResources().getDisplayMetrics().density), 0, 0);
        TextView l = new TextView(a);
        l.setTextColor(a.getColor(R.color.cx_text_dim));
        l.setTextSize(13);
        l.setText(label);
        TextView r = new TextView(a);
        r.setTextColor(a.getColor(R.color.cx_text));
        r.setTextSize(13);
        r.setText(size);
        row.addView(l, new android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(r);
        return row;
    }

    private static java.io.File cacheDir(CraftXRApp app) {
        return app.paths().cacheDir();
    }

    private void confirmClearCache(CraftXRApp app) {
        if (app.downloads().isBusy()) {
            CxToast.make(root, R.string.busy_downloading,
                    CxToast.LONG).show();
            return;
        }
        Object size = findViewById(R.id.clearCacheButton).getTag();
        new CxDialog.Builder(a)
                .setTitle(R.string.clear_cache_title)
                .setMessage(getString(R.string.clear_cache_body, Format.bytes(size instanceof Long ? (Long) size : 0)))
                .setDestructive(true)
                .setPositiveButton(R.string.clear_cache, (d, w) -> disk.execute(() -> {
                    dev.craftxr.core.StorageUsage.clearDir(cacheDir(app));
                    main.post(() -> {
                        CxToast.make(root, R.string.cache_cleared,
                                CxToast.SHORT).show();
                        onShow();
                    });
                }))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private <T extends View> T findViewById(int id) {
        return root.findViewById(id);
    }

    private String getString(int id, Object... args) {
        return a.getString(id, args);
    }

    private Runnable reloadPerformance;

    /** Shows the config again after something outside this screen changed it (e.g. a performance suggestion). */
    void reload() {
        if (reloadPerformance != null) reloadPerformance.run();
    }

    /** True while the screen itself moves controls (a profile was picked): do not mark the profile custom. */
    private boolean syncing;

    private void bindPerformance(CraftXRApp app, LauncherConfig c) {
        CxSegmented profiles = findViewById(R.id.profileGroup);
        CxSlider rs = findViewById(R.id.renderScaleSlider);
        CxSlider rd = findViewById(R.id.renderDistanceSlider);
        CxSlider sd = findViewById(R.id.simDistanceSlider);
        CxSegmented hz = findViewById(R.id.refreshGroup);
        CxSwitch cpu = findViewById(R.id.highCpuSwitch);
        CxSwitch particles = findViewById(R.id.particlesSwitch);

        Runnable show = () -> {
            syncing = true;
            rs.setValue(Math.max(0.5f, Math.min(1.5f, Math.round(c.renderScale * 20f) / 20f)));
            rd.setValue(c.renderDistance);
            sd.setValue(c.simulationDistance);
            hz.check(c.refreshRateHz == 72 ? R.id.hz72 : c.refreshRateHz == 120 ? R.id.hz120 : R.id.hz90);
            cpu.setChecked(c.highCpuGpu);
            particles.setChecked(c.reducedParticles);
            showProfile(c);
            syncing = false;
        };
        reloadPerformance = show;
        // Any single change: keep the value, the profile becomes whatever it now matches (usually custom).
        Runnable changed = () -> {
            if (syncing) return;
            c.perfProfile = PerfProfile.match(c);
            app.saveConfig();
            syncing = true;
            showProfile(c);
            syncing = false;
        };
        show.run();

        profiles.addOnButtonCheckedListener((g, id, checked) -> {
            if (!checked || syncing) return;
            PerfProfile.apply(c, id == R.id.profileBattery ? PerfProfile.BATTERY
                    : id == R.id.profileQuality ? PerfProfile.QUALITY : PerfProfile.BALANCED);
            app.saveConfig();
            show.run();
        });
        rs.addOnChangeListener((sl, value, fromUser) -> {
            c.renderScale = value;
            ((TextView) findViewById(R.id.renderScaleLabel)).setText(
                    String.format(Locale.US, "%s: ×%.2f", getString(R.string.render_scale), value));
            changed.run();
        });
        rd.addOnChangeListener((sl, value, fromUser) -> {
            c.renderDistance = (int) value;
            ((TextView) findViewById(R.id.renderDistanceLabel)).setText(getString(R.string.render_distance) + ": " + (int) value + " chunks");
            changed.run();
        });
        sd.addOnChangeListener((sl, value, fromUser) -> {
            c.simulationDistance = (int) value;
            ((TextView) findViewById(R.id.simDistanceLabel)).setText(getString(R.string.simulation_distance) + ": " + (int) value + " chunks");
            changed.run();
        });
        hz.addOnButtonCheckedListener((g, id, checked) -> {
            if (!checked) return;
            c.refreshRateHz = id == R.id.hz72 ? 72 : id == R.id.hz120 ? 120 : 90;
            changed.run();
        });
        cpu.setOnCheckedChangeListener((b, v) -> {
            c.highCpuGpu = v;
            changed.run();
        });
        particles.setOnCheckedChangeListener((b, v) -> {
            c.reducedParticles = v;
            changed.run();
        });
        // Labels for the initial values (the listeners above were attached after show.run()).
        ((TextView) findViewById(R.id.renderScaleLabel)).setText(
                String.format(Locale.US, "%s: ×%.2f", getString(R.string.render_scale), c.renderScale));
        ((TextView) findViewById(R.id.renderDistanceLabel)).setText(getString(R.string.render_distance) + ": " + c.renderDistance + " chunks");
        ((TextView) findViewById(R.id.simDistanceLabel)).setText(getString(R.string.simulation_distance) + ": " + c.simulationDistance + " chunks");
    }

    private void showProfile(LauncherConfig c) {
        CxSegmented profiles = findViewById(R.id.profileGroup);
        TextView desc = findViewById(R.id.profileDesc);
        switch (c.perfProfile) {
            case PerfProfile.BATTERY: profiles.check(R.id.profileBattery); desc.setText(R.string.profile_battery_desc); break;
            case PerfProfile.BALANCED: profiles.check(R.id.profileBalanced); desc.setText(R.string.profile_balanced_desc); break;
            case PerfProfile.QUALITY: profiles.check(R.id.profileQuality); desc.setText(R.string.profile_quality_desc); break;
            default: profiles.clearChecked(); desc.setText(R.string.profile_custom_desc); break;
        }
    }

    private void bindComfort(CraftXRApp app, LauncherConfig c) {
        CxSegmented turn = findViewById(R.id.turnGroup);
        turn.check(c.turnDegrees == 0 ? R.id.turnSmooth : c.turnDegrees == 36 ? R.id.turn36
                : c.turnDegrees == 90 ? R.id.turn90 : R.id.turn45);
        turn.addOnButtonCheckedListener((g, id, checked) -> {
            if (!checked) return;
            c.turnDegrees = id == R.id.turnSmooth ? 0 : id == R.id.turn36 ? 36 : id == R.id.turn90 ? 90 : 45;
            app.saveConfig();
        });
        bindSwitch(R.id.seatedSwitch, c.seated, v -> c.seated = v, app);
        bindSwitch(R.id.freeMoveSwitch, c.freeMoveOnly, v -> c.freeMoveOnly = v, app);
        bindSwitch(R.id.headMoveSwitch, c.moveWithHead, v -> c.moveWithHead = v, app);
        bindSwitch(R.id.vignetteSwitch, c.comfortVignette, v -> c.comfortVignette = v, app);
        bindSwitch(R.id.leftHandSwitch, c.leftHanded, v -> c.leftHanded = v, app);
    }

    private interface BoolSetter { void set(boolean v); }

    private void bindSwitch(int id, boolean initial, BoolSetter setter, CraftXRApp app) {
        CxSwitch sw = findViewById(id);
        sw.setChecked(initial);
        sw.setOnCheckedChangeListener((b, checked) -> {
            setter.set(checked);
            app.saveConfig();
        });
    }
}

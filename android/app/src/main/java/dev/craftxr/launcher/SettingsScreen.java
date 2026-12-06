package dev.craftxr.launcher;

import android.app.Activity;
import android.content.Intent;
import android.view.View;
import android.widget.TextView;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;

import java.io.File;
import java.util.Locale;

import dev.craftxr.core.LauncherConfig;
import dev.craftxr.core.PerfProfile;
import dev.craftxr.vr.XrDevice;

/** Settings pane of the launcher (layout/screen_settings.xml). Every change is persisted immediately. */
final class SettingsScreen {
    private final Activity a;
    private final View root;

    SettingsScreen(Activity a, View root) {
        this.a = a;
        this.root = root;
        CraftXRApp app = CraftXRApp.get();
        LauncherConfig c = app.config();

        findViewById(R.id.diagnosticsButton).setOnClickListener(v ->
                a.startActivity(new Intent(a, DiagnosticsActivity.class)));

        TextView memLabel = findViewById(R.id.memoryLabel);
        Slider mem = findViewById(R.id.memorySlider);
        mem.setValue(Math.round(c.memoryMb / 256f) * 256f);
        memLabel.setText(getString(R.string.memory) + ": " + c.memoryMb + " MB");
        mem.addOnChangeListener((s, value, fromUser) -> {
            c.memoryMb = (int) value;
            memLabel.setText(getString(R.string.memory) + ": " + c.memoryMb + " MB");
            app.saveConfig();
        });

        bindPerformance(app, c);
        bindComfort(app, c);

        bindSwitch(R.id.perfModsSwitch, c.performanceMods, v -> c.performanceMods = v, app);
        bindSwitch(R.id.devImmersiveSwitch, c.devImmersiveTest, v -> c.devImmersiveTest = v, app);
        bindSwitch(R.id.verboseSwitch, c.verboseLogging, v -> c.verboseLogging = v, app);

        File log = app.logFile();
        ((TextView) findViewById(R.id.aboutText)).setText(
                "CraftXR " + BuildConfig.VERSION_NAME + " (milestone " + BuildConfig.MILESTONE + ")\n"
                        + "Device: " + XrDevice.describe() + "\n"
                        + "Head tracking: " + XrDevice.hasHeadTracking(a) + "\n"
                        + (log != null ? getString(R.string.open_logs, log.getAbsolutePath()) + "\n" : "")
                        + "Data: " + app.paths().external.getAbsolutePath() + "\n\n"
                        + "CraftXR is not affiliated with Mojang Studios or Microsoft. "
                        + "Minecraft game files are downloaded from Mojang only for accounts that own the game.");
    }

    private <T extends View> T findViewById(int id) {
        return root.findViewById(id);
    }

    private String getString(int id, Object... args) {
        return a.getString(id, args);
    }

    /** True while the screen itself moves controls (a profile was picked): do not mark the profile custom. */
    private boolean syncing;

    private void bindPerformance(CraftXRApp app, LauncherConfig c) {
        MaterialButtonToggleGroup profiles = findViewById(R.id.profileGroup);
        Slider rs = findViewById(R.id.renderScaleSlider);
        Slider rd = findViewById(R.id.renderDistanceSlider);
        Slider sd = findViewById(R.id.simDistanceSlider);
        MaterialButtonToggleGroup hz = findViewById(R.id.refreshGroup);
        MaterialSwitch cpu = findViewById(R.id.highCpuSwitch);
        MaterialSwitch particles = findViewById(R.id.particlesSwitch);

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
        MaterialButtonToggleGroup profiles = findViewById(R.id.profileGroup);
        TextView desc = findViewById(R.id.profileDesc);
        switch (c.perfProfile) {
            case PerfProfile.BATTERY: profiles.check(R.id.profileBattery); desc.setText(R.string.profile_battery_desc); break;
            case PerfProfile.BALANCED: profiles.check(R.id.profileBalanced); desc.setText(R.string.profile_balanced_desc); break;
            case PerfProfile.QUALITY: profiles.check(R.id.profileQuality); desc.setText(R.string.profile_quality_desc); break;
            default: profiles.clearChecked(); desc.setText(R.string.profile_custom_desc); break;
        }
    }

    private void bindComfort(CraftXRApp app, LauncherConfig c) {
        MaterialButtonToggleGroup turn = findViewById(R.id.turnGroup);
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
        MaterialSwitch sw = findViewById(id);
        sw.setChecked(initial);
        sw.setOnCheckedChangeListener((b, checked) -> {
            setter.set(checked);
            app.saveConfig();
        });
    }
}

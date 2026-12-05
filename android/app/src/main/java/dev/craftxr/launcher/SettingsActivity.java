package dev.craftxr.launcher;

import android.os.Bundle;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;

import java.io.File;
import java.util.Locale;

import dev.craftxr.core.LauncherConfig;
import dev.craftxr.vr.XrDevice;

/** Launcher settings (2D panel). Every change is persisted immediately. */
public final class SettingsActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        CraftXRApp app = CraftXRApp.get();
        LauncherConfig c = app.config();

        findViewById(R.id.backButton).setOnClickListener(v -> finish());
        findViewById(R.id.diagnosticsButton).setOnClickListener(v ->
                startActivity(new android.content.Intent(this, DiagnosticsActivity.class)));

        TextView memLabel = findViewById(R.id.memoryLabel);
        Slider mem = findViewById(R.id.memorySlider);
        mem.setValue(Math.round(c.memoryMb / 256f) * 256f);
        memLabel.setText(getString(R.string.memory) + ": " + c.memoryMb + " MB");
        mem.addOnChangeListener((s, value, fromUser) -> {
            c.memoryMb = (int) value;
            memLabel.setText(getString(R.string.memory) + ": " + c.memoryMb + " MB");
            app.saveConfig();
        });

        TextView rsLabel = findViewById(R.id.renderScaleLabel);
        Slider rs = findViewById(R.id.renderScaleSlider);
        rs.setValue(Math.round(c.renderScale * 20f) / 20f);
        rsLabel.setText(String.format(Locale.US, "%s: ×%.2f", getString(R.string.render_scale), c.renderScale));
        rs.addOnChangeListener((s, value, fromUser) -> {
            c.renderScale = value;
            rsLabel.setText(String.format(Locale.US, "%s: ×%.2f", getString(R.string.render_scale), value));
            app.saveConfig();
        });

        MaterialButtonToggleGroup hz = findViewById(R.id.refreshGroup);
        hz.check(c.refreshRateHz == 72 ? R.id.hz72 : c.refreshRateHz == 120 ? R.id.hz120 : R.id.hz90);
        hz.addOnButtonCheckedListener((g, id, checked) -> {
            if (!checked) return;
            c.refreshRateHz = id == R.id.hz72 ? 72 : id == R.id.hz120 ? 120 : 90;
            app.saveConfig();
        });

        bindSwitch(R.id.perfModsSwitch, c.performanceMods, v -> c.performanceMods = v, app);
        bindSwitch(R.id.devImmersiveSwitch, c.devImmersiveTest, v -> c.devImmersiveTest = v, app);
        bindSwitch(R.id.verboseSwitch, c.verboseLogging, v -> c.verboseLogging = v, app);

        File log = app.logFile();
        ((TextView) findViewById(R.id.aboutText)).setText(
                "CraftXR " + BuildConfig.VERSION_NAME + " (milestone " + BuildConfig.MILESTONE + ")\n"
                        + "Device: " + XrDevice.describe() + "\n"
                        + "Head tracking: " + XrDevice.hasHeadTracking(this) + "\n"
                        + (log != null ? getString(R.string.open_logs, log.getAbsolutePath()) + "\n" : "")
                        + "Data: " + app.paths().external.getAbsolutePath() + "\n\n"
                        + "CraftXR is not affiliated with Mojang Studios or Microsoft. "
                        + "Minecraft game files are downloaded from Mojang only for accounts that own the game.");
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

package dev.craftxr.launcher;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.snackbar.Snackbar;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import dev.craftxr.core.CrashReporter;
import dev.craftxr.core.LaunchContract;
import dev.craftxr.core.LauncherConfig;
import dev.craftxr.core.Log;
import dev.craftxr.minecraft.InstallState;
import dev.craftxr.minecraft.ManifestRepository;
import dev.craftxr.minecraft.SupportedVersions;
import dev.craftxr.minecraft.VersionManifest;
import dev.craftxr.vr.XrDevice;

/**
 * The genuine 2D flatscreen launcher (a Horizon OS panel). Entry point of the app.
 */
public final class LauncherActivity extends AppCompatActivity {
    private static final String TAG = "Launcher";
    private static final String PREF_LAST_CRASH_SEEN = "lastCrashSeen";

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private CraftXRApp app;
    private VersionAdapter adapter;
    private TextView manifestStatus, selectedVersion, installInfo, progressLabel;
    private ProgressBar progress;
    private Button playButton;
    private View playGlow;
    private ValueAnimator glowPulse;
    private VersionManifest manifest;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_launcher);
        app = CraftXRApp.get();

        manifestStatus = findViewById(R.id.manifestStatus);
        selectedVersion = findViewById(R.id.selectedVersion);
        installInfo = findViewById(R.id.installInfo);
        progressLabel = findViewById(R.id.progressLabel);
        progress = findViewById(R.id.progress);
        playButton = findViewById(R.id.playButton);
        playGlow = findViewById(R.id.playGlow);

        ((TextView) findViewById(R.id.buildChip)).setText("v" + BuildConfig.VERSION_NAME);
        ((TextView) findViewById(R.id.footer)).setText(
                "Device: " + XrDevice.describe()
                        + (XrDevice.immersiveSupported(this) ? "  ·  Immersive ready" : "  ·  Immersive unavailable on this device")
                        + "  ·  Not affiliated with Mojang or Microsoft");

        RecyclerView list = findViewById(R.id.versionList);
        list.setLayoutManager(new LinearLayoutManager(this));
        adapter = new VersionAdapter(v -> {
            app.config().selectedVersion = v.id;
            app.saveConfig();
            updateSelection();
        });
        list.setAdapter(adapter);

        ImageButton settings = findViewById(R.id.settingsButton);
        settings.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        findViewById(R.id.refreshButton).setOnClickListener(v -> loadVersions(true));
        findViewById(R.id.signInButton).setOnClickListener(v ->
                Snackbar.make(v, R.string.sign_in_pending, Snackbar.LENGTH_LONG).show());
        playButton.setOnClickListener(v -> onPlay());

        animateIn();
        loadVersions(false);
        showPendingCrashReport();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateSelection();
        startGlow();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (glowPulse != null) glowPulse.cancel();
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    // ---- Versions ---------------------------------------------------------------------

    private void loadVersions(boolean force) {
        manifestStatus.setText("Loading version list…");
        submitRows(); // show curated list immediately, enrich when the manifest arrives
        ManifestRepository repo = new ManifestRepository(app.paths().cacheFile("version_manifest_v2.json"));
        io.execute(() -> {
            try {
                ManifestRepository.Result r = repo.load(force);
                main.post(() -> {
                    manifest = r.manifest;
                    manifestStatus.setText(r.warning != null ? r.warning
                            : "Latest release: " + r.manifest.latest.release + (r.fromCache ? " (cached)" : ""));
                    submitRows();
                });
            } catch (Exception e) {
                Log.w(TAG, "Version list unavailable", e);
                main.post(() -> manifestStatus.setText("Offline - version details unavailable"));
            }
        });
    }

    private void submitRows() {
        List<VersionAdapter.Row> rows = new ArrayList<>();
        for (SupportedVersions.Supported s : SupportedVersions.all()) {
            if (manifest != null && manifest.find(s.id) == null) continue;
            VersionManifest.Entry e = manifest == null ? null : manifest.find(s.id);
            rows.add(new VersionAdapter.Row(s, InstallState.inspect(app.paths(), s.id), e == null ? null : e.releaseTime));
        }
        LauncherConfig c = app.config();
        if (SupportedVersions.find(c.selectedVersion) == null) {
            c.selectedVersion = SupportedVersions.recommended().id;
            app.saveConfig();
        }
        adapter.submit(rows, c.selectedVersion);
        updateSelection();
    }

    private void updateSelection() {
        LauncherConfig c = app.config();
        SupportedVersions.Supported s = SupportedVersions.find(c.selectedVersion);
        if (s == null) return;
        InstallState st = InstallState.inspect(app.paths(), s.id);
        selectedVersion.setText(s.id);
        String installText;
        switch (st.status) {
            case INSTALLED: installText = "Game files installed"; break;
            case PARTIAL: installText = "Installation incomplete"; break;
            default: installText = "Not installed - downloads on first PLAY"; break;
        }
        installInfo.setText("Fabric + Vivecraft (OpenXR)\n" + installText
                + "\nJava " + s.requiredJava() + " runtime: " + (st.javaRuntimePresent ? "installed" : "not installed")
                + "\nMemory " + c.memoryMb + " MB · " + c.refreshRateHz + " Hz · render ×" + String.format(java.util.Locale.US, "%.2f", c.renderScale));
        playButton.setText(c.devImmersiveTest ? "PLAY · TEST" : getString(R.string.play));
    }

    // ---- Play -------------------------------------------------------------------------

    private void onPlay() {
        LauncherConfig c = app.config();
        if (!c.devImmersiveTest) {
            SupportedVersions.Supported s = SupportedVersions.find(c.selectedVersion);
            new AlertDialog.Builder(this)
                    .setTitle(R.string.play_unavailable_title)
                    .setMessage(getString(R.string.play_unavailable_body, BuildConfig.VERSION_NAME,
                            BuildConfig.MILESTONE, c.selectedVersion, s == null ? 21 : s.requiredJava()))
                    .setPositiveButton(R.string.ok, null)
                    .show();
            return;
        }
        LaunchContract.Request req = new LaunchContract.Request();
        req.minecraftVersion = c.selectedVersion;
        req.instanceName = "default-" + c.selectedVersion;
        req.memoryMb = c.memoryMb;
        req.renderScale = c.renderScale;
        req.refreshRateHz = c.refreshRateHz;
        req.transitionTestOnly = true;

        showProgress("Preparing immersive session…", 1000);
        Log.i(TAG, "Starting immersive transition test for " + req.minecraftVersion);
        Intent i = new Intent(this, GameActivity.class)
                .setAction(GameActivity.ACTION_PLAY)
                .putExtra(LaunchContract.EXTRA_REQUEST, LaunchContract.encode(req))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        main.postDelayed(() -> {
            hideProgress();
            startActivity(i);
        }, 350);
    }

    private void showProgress(String label, int value) {
        progressLabel.setText(label);
        progressLabel.setVisibility(View.VISIBLE);
        progress.setVisibility(View.VISIBLE);
        ObjectAnimator.ofInt(progress, "progress", 0, value).setDuration(300).start();
    }

    private void hideProgress() {
        progressLabel.setVisibility(View.GONE);
        progress.setVisibility(View.GONE);
    }

    // ---- Crash reports ------------------------------------------------------------------

    private void showPendingCrashReport() {
        long seen = getPreferences(MODE_PRIVATE).getLong(PREF_LAST_CRASH_SEEN, 0);
        File crash = CrashReporter.latestSince(app.paths().crashDir(), seen);
        if (crash == null) return;
        getPreferences(MODE_PRIVATE).edit().putLong(PREF_LAST_CRASH_SEEN, crash.lastModified()).apply();
        new AlertDialog.Builder(this)
                .setTitle(R.string.crash_title)
                .setMessage(getString(R.string.crash_body, crash.getAbsolutePath()))
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    // ---- Motion -------------------------------------------------------------------------

    private void animateIn() {
        int[] ids = {R.id.versionsCard, R.id.accountCard};
        for (int k = 0; k < ids.length; k++) {
            View v = findViewById(ids[k]);
            v.setAlpha(0f);
            v.setTranslationY(24f * getResources().getDisplayMetrics().density);
            v.animate().alpha(1f).translationY(0f).setStartDelay(80L * k).setDuration(420)
                    .setInterpolator(new DecelerateInterpolator(2f)).start();
        }
    }

    private void startGlow() {
        if (glowPulse != null) glowPulse.cancel();
        glowPulse = ValueAnimator.ofFloat(0.25f, 0.8f);
        glowPulse.setDuration(1600);
        glowPulse.setRepeatMode(ValueAnimator.REVERSE);
        glowPulse.setRepeatCount(ValueAnimator.INFINITE);
        glowPulse.addUpdateListener(a -> playGlow.setAlpha((float) a.getAnimatedValue()));
        glowPulse.start();
    }
}

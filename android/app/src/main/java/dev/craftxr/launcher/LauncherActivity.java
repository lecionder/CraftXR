package dev.craftxr.launcher;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import dev.craftxr.core.download.DownloadTask;
import dev.craftxr.core.runtime.JavaRuntime;
import dev.craftxr.core.runtime.JavaRuntimes;
import dev.craftxr.core.runtime.RuntimeInstaller;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import dev.craftxr.core.CrashReporter;
import dev.craftxr.core.LaunchContract;
import dev.craftxr.core.LauncherConfig;
import dev.craftxr.core.PerfProfile;
import dev.craftxr.minecraft.feed.LauncherFeed;
import dev.craftxr.minecraft.launch.CrashAdvisor;
import dev.craftxr.minecraft.launch.GameTuning;
import dev.craftxr.core.Log;
import dev.craftxr.core.download.DownloadBatch;
import dev.craftxr.core.download.DownloadException;
import dev.craftxr.core.error.UserError;
import dev.craftxr.minecraft.Instance;
import dev.craftxr.minecraft.InstallState;
import dev.craftxr.minecraft.InstanceStore;
import dev.craftxr.minecraft.ManifestRepository;
import dev.craftxr.minecraft.SupportedVersions;
import dev.craftxr.minecraft.VersionManifest;
import dev.craftxr.minecraft.VersionMetadata;
import dev.craftxr.minecraft.Worlds;
import dev.craftxr.minecraft.content.InstalledContent;
import dev.craftxr.minecraft.auth.Account;
import dev.craftxr.minecraft.auth.AuthException;
import dev.craftxr.minecraft.install.FabricMeta;
import dev.craftxr.minecraft.install.InstallPlanner;
import dev.craftxr.minecraft.install.Modrinth;
import dev.craftxr.vr.XrDevice;

/**
 * The genuine 2D flatscreen launcher (a Horizon OS panel). Entry point of the app.
 */
public final class LauncherActivity extends AppCompatActivity implements Downloads.Observer, Accounts.Observer {
    private static final String TAG = "Launcher";
    private static final String PREF_LAST_CRASH_SEEN = "lastCrashSeen";

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    /** File checks, world icons and the game-process query: never on the UI thread, never behind a download. */
    private final ExecutorService disk = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private CraftXRApp app;
    private InstanceStore store;
    private InstanceAdapter adapter;
    private TextView manifestStatus, selectedName, selectedVersion, installInfo, progressLabel, offlineBanner;
    private ProgressBar progress;
    private View downloadControls, downloadRetry, downloadCancel;
    private Button playButton;
    private View playGlow;
    private ValueAnimator glowPulse;
    private VersionManifest manifest;
    private ConnectivityManager connectivity;
    private ConnectivityManager.NetworkCallback netCallback;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_launcher);
        app = CraftXRApp.get();
        store = app.instances();

        manifestStatus = findViewById(R.id.manifestStatus);
        selectedName = findViewById(R.id.selectedName);
        selectedVersion = findViewById(R.id.selectedVersion);
        installInfo = findViewById(R.id.installInfo);
        progressLabel = findViewById(R.id.progressLabel);
        progress = findViewById(R.id.progress);
        offlineBanner = findViewById(R.id.offlineBanner);
        downloadControls = findViewById(R.id.downloadControls);
        downloadRetry = findViewById(R.id.downloadRetry);
        downloadCancel = findViewById(R.id.downloadCancel);
        playButton = findViewById(R.id.playButton);
        playGlow = findViewById(R.id.playGlow);

        Sidebar.setVersion(this);
        ((TextView) findViewById(R.id.footer)).setText(XrDevice.describe()
                + (XrDevice.immersiveSupported(this) ? "" : "  ·  Immersive unavailable on this device")
                + "  ·  Not affiliated with Mojang or Microsoft");
        bindNavigation();
        showNews();

        RecyclerView list = findViewById(R.id.instanceList);
        list.setLayoutManager(new LinearLayoutManager(this));
        adapter = new InstanceAdapter(new InstanceAdapter.Callbacks() {
            @Override public void onSelect(Instance i) {
                app.config().selectedInstanceId = i.id;
                app.saveConfig();
                updateSelection();
            }

            @Override public void onMenu(Instance i, View anchor) { showInstanceMenu(i, anchor); }
        });
        list.setAdapter(adapter);

        findViewById(R.id.refreshButton).setOnClickListener(v -> loadManifest(true));
        findViewById(R.id.newInstanceButton).setOnClickListener(v ->
                InstanceDialogs.create(this, store, app.config().memoryMb, i -> {
                    app.config().selectedInstanceId = i.id;
                    app.saveConfig();
                    refreshInstances();
                }));
        findViewById(R.id.signInButton).setOnClickListener(v -> onAccountButton());
        View.OnClickListener skin = v -> SkinDialog.show(this, app.accounts().current(), app.http(),
                app.paths().cacheFile("skins"), io);
        findViewById(R.id.avatarFrame).setOnClickListener(skin);
        findViewById(R.id.skinButton).setOnClickListener(skin);
        findViewById(R.id.downloadDetails).setOnClickListener(v -> startActivity(new Intent(this, DownloadsActivity.class)));
        downloadCancel.setOnClickListener(v -> {
            if (app.downloads().isBusy()) app.downloads().cancel();
            else app.downloads().dismiss();
        });
        downloadRetry.setOnClickListener(v -> retryDownloads());
        playButton.setOnClickListener(v -> {
            pendingQuickPlay = null;
            pendingQuickPlayServer = null;
            onPlay();
        });

        connectivity = getSystemService(ConnectivityManager.class);
        animateIn();
        refreshInstances();
        loadManifest(false);
        fetchFeed();
        handleDevIntent(getIntent());
        showPendingCrashReport();
    }

    @Override
    protected void onStart() {
        super.onStart();
        app.downloads().addObserver(this);
        app.accounts().addObserver(this);
        onAccountChanged(app.accounts().current());
        registerNetworkCallback();
    }

    @Override
    protected void onStop() {
        // The immersive view took over (VR started): the loading screen has done its job.
        if (loading != null && loading.isShowing()) {
            loading.hide();
            unbindGame();
        }
        main.removeCallbacks(gameWatch); // keeps watching while a paused panel is still visible
        app.downloads().removeObserver(this);
        app.accounts().removeObserver(this);
        if (netCallback != null) {
            try {
                connectivity.unregisterNetworkCallback(netCallback);
            } catch (IllegalArgumentException ignored) {
                // already unregistered
            }
            netCallback = null;
        }
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        SettingsScreen.syncLanguage(app); // Minecraft gets the launcher's language
        refreshInstances(); // settings (default memory) may have changed
        main.removeCallbacks(gameWatch);
        main.post(gameWatch);
        startGlow();
        showProbeResultIfAny();
        showGameResultIfAny();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (glowPulse != null) glowPulse.cancel();
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        disk.shutdownNow();
        if (mods != null) mods.destroy();
        if (serversPane != null) serversPane.destroy();
        unbindGame();
        super.onDestroy();
    }

    /** Snackbars anchored above the footer: at the panel's rounded bottom edge they were clipped on Quest. */
    private void snack(int textRes) {
        snack(getString(textRes));
    }

    // ---- Account ------------------------------------------------------------------------

    private void onAccountButton() {
        Account a = app.accounts().current();
        if (a == null) {
            SignInDialog.show(this, app.accounts(), acc -> snack(getString(R.string.signed_in_as, acc.name)));
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.sign_out)
                .setMessage(getString(R.string.sign_out_confirm, a.name))
                .setPositiveButton(R.string.sign_out, (d, w) -> app.accounts().signOut())
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    @Override
    public void onAccountChanged(Account a) {
        TextView name = findViewById(R.id.accountName);
        TextView detail = findViewById(R.id.accountDetail);
        TextView avatar = findViewById(R.id.avatar);
        ImageView avatarImage = findViewById(R.id.avatarImage);
        Button btn = findViewById(R.id.signInButton);
        ((TextView) findViewById(R.id.statusAccountName)).setText(a == null ? getString(R.string.not_signed_in) : a.name);
        if (a == null) {
            name.setText(R.string.not_signed_in);
            detail.setText(R.string.account_required);
            btn.setText(R.string.sign_in);
            avatar.setText("?");
            avatar.setVisibility(View.VISIBLE);
            avatarImage.setVisibility(View.GONE);
            return;
        }
        name.setText(a.name);
        detail.setText(R.string.account_owned);
        btn.setText(R.string.sign_out);
        avatar.setText(a.name.substring(0, 1).toUpperCase(Locale.ROOT));
        String skin = a.skinUrl;
        int px = Math.round(32 * getResources().getDisplayMetrics().density);
        io.execute(() -> {
            try {
                Bitmap face = SkinFace.load(skin, app.paths().cacheFile("skins"), px);
                if (face != null) main.post(() -> {
                    avatarImage.setImageBitmap(face);
                    avatarImage.setVisibility(View.VISIBLE);
                    avatar.setVisibility(View.GONE);
                });
            } catch (IOException e) {
                Log.w(TAG, "Skin unavailable", e);
            }
        });
    }

    private void snack(String text) {
        Snackbar.make(findViewById(R.id.root), text, Snackbar.LENGTH_LONG).setAnchorView(R.id.footer).show();
    }

    // ---- Instances ----------------------------------------------------------------------

    private Instance selectedInstance() {
        Instance i = store.get(String.valueOf(app.config().selectedInstanceId));
        if (i == null && !store.list().isEmpty()) {
            i = store.list().get(0);
            app.config().selectedInstanceId = i.id;
            app.saveConfig();
        }
        return i;
    }

    private int rowsGen;

    private void refreshInstances() {
        List<Instance> all = new ArrayList<>(store.list());
        // Most recently played first, then newest.
        Collections.sort(all, (a, b) -> Long.compare(Math.max(b.lastPlayedAt, b.createdAt), Math.max(a.lastPlayedAt, a.createdAt)));
        Instance sel = selectedInstance();
        int gen = ++rowsGen;
        disk.execute(() -> {
            List<InstanceAdapter.Row> rows = new ArrayList<>();
            for (Instance i : all) {
                rows.add(new InstanceAdapter.Row(i, InstallState.inspect(app.paths(), i.minecraftVersion),
                        InstalledContent.read(store.dirOf(i)).summary()));
            }
            main.post(() -> {
                if (gen != rowsGen || isDestroyed()) return;
                adapter.submit(rows, sel == null ? null : sel.id, app.config().memoryMb);
            });
        });
        updateSelection();
    }

    private void showInstanceMenu(Instance i, View anchor) {
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add(0, 1, 0, R.string.rename);
        m.getMenu().add(0, 2, 1, R.string.instance_settings);
        m.getMenu().add(0, 3, 2, R.string.delete);
        m.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1: InstanceDialogs.rename(this, store, i, x -> refreshInstances()); return true;
                case 2: InstanceDialogs.settings(this, store, i, app.config(), x -> refreshInstances()); return true;
                case 3: InstanceDialogs.delete(this, store, i, x -> {
                    if (store.list().isEmpty()) {
                        try {
                            store.ensureDefault();
                        } catch (IOException e) {
                            ErrorDialogs.show(this, e, null);
                        }
                    }
                    refreshInstances();
                }); return true;
                default: return false;
            }
        });
        m.show();
    }

    /** What the home card shows that needs disk or binder calls; gathered on {@link #disk}. */
    private static final class Snapshot {
        InstallState st;
        boolean running;
        boolean devImport;
        List<Worlds.World> worlds = Collections.emptyList();
        Bitmap[] icons = new Bitmap[0];
    }

    private int selectionGen;

    /** Refreshes the home card and the worlds pane: reads in the background, newest request wins. */
    private void updateSelection() {
        Instance i = selectedInstance();
        int gen = ++selectionGen;
        if (i != null) {
            selectedName.setText(i.name);
            selectedVersion.setText(i.minecraftVersion);
        }
        disk.execute(() -> {
            Snapshot snap = snapshot(i);
            main.post(() -> {
                if (gen == selectionGen && !isDestroyed()) applySelection(i, snap);
            });
        });
    }

    private Snapshot snapshot(Instance i) {
        Snapshot snap = new Snapshot();
        snap.running = GameProcess.isRunning(this);
        if (i == null) return snap;
        snap.st = InstallState.inspect(app.paths(), i.minecraftVersion);
        snap.devImport = BuildConfig.DEBUG && hasDevImport(i);
        snap.worlds = Worlds.list(store.dirOf(i));
        int n = Math.min(MAX_WORLDS, snap.worlds.size());
        snap.icons = new Bitmap[n];
        for (int k = 0; k < n; k++) {
            File icon = snap.worlds.get(k).icon;
            if (icon != null && icon.length() < 256 * 1024) snap.icons[k] = android.graphics.BitmapFactory.decodeFile(icon.getPath());
        }
        return snap;
    }

    private void applySelection(Instance i, Snapshot snap) {
        LauncherConfig c = i != null ? effectiveConfig(i) : app.config();
        showWorlds(i, snap);
        gameRunning = snap.running;
        if (i == null) {
            selectedName.setText("");
            selectedVersion.setText("—");
            installInfo.setText(R.string.create_instance_to_play);
            playButton.setEnabled(false);
            setStatus(getString(R.string.status_no_instance), R.color.cx_text_faint);
            ((TextView) findViewById(R.id.lastPlayed)).setText(R.string.never);
            return;
        }
        SupportedVersions.Supported s = SupportedVersions.find(i.minecraftVersion);
        int java = s != null ? s.requiredJava() : SupportedVersions.requiredJava(i.minecraftVersion);
        InstallState st = snap.st;
        selectedName.setText(i.name);
        selectedVersion.setText(i.minecraftVersion);
        String installText;
        switch (st.status) {
            case INSTALLED: installText = getString(R.string.install_state_installed); break;
            case METADATA: installText = getString(R.string.install_state_metadata); break;
            case PARTIAL: installText = getString(R.string.status_incomplete); break;
            default: installText = getString(app.accounts().current() == null ? R.string.install_state_sign_in
                    : R.string.install_state_press_play); break;
        }
        boolean running = snap.running;
        // Three short lines: the PLAY button must stay fully visible in the 1024x640 panel.
        installInfo.setText(installText
                + "\nFabric + Vivecraft · Java " + java + (st.javaRuntimePresent ? " ready" : " not installed")
                + "\n" + profileName(c.perfProfile) + " · " + i.effectiveMemoryMb(c.memoryMb) + " MB · " + c.refreshRateHz
                + " Hz · " + c.renderDistance + " chunks");
        installInfo.setVisibility(running ? View.GONE : View.VISIBLE);
        findViewById(R.id.runningChip).setVisibility(running ? View.VISIBLE : View.GONE);
        boolean devReady = BuildConfig.DEBUG && app.accounts().current() == null && snap.devImport;
        if (running) setStatus(getString(R.string.status_running), R.color.cx_ok);
        else if (st.status == InstallState.Status.INSTALLED) setStatus(getString(R.string.status_ready), R.color.cx_purple);
        else if (devReady) setStatus(getString(R.string.status_offline_test), R.color.cx_purple);
        else if (st.status == InstallState.Status.PARTIAL) setStatus(getString(R.string.status_incomplete), R.color.cx_warn);
        else setStatus(getString(R.string.status_not_installed), R.color.cx_warn);
        ((TextView) findViewById(R.id.lastPlayed)).setText(i.lastPlayedAt > 0
                ? Worlds.ago(i.lastPlayedAt, System.currentTimeMillis()) : getString(R.string.never));
        ((com.google.android.material.button.MaterialButton) playButton).setIconResource(running ? R.drawable.ic_stop : R.drawable.ic_play);
        playButton.setEnabled(running || !app.downloads().isBusy());
        playButton.setBackgroundResource(running ? R.drawable.bg_stop : R.drawable.bg_play);
        playButton.setText(running ? getString(R.string.stop_game_caps)
                : c.devImmersiveTest ? "PLAY · TEST" : getString(R.string.play));
    }

    private String profileName(String id) {
        switch (id) {
            case PerfProfile.BATTERY: return getString(R.string.profile_battery);
            case PerfProfile.BALANCED: return getString(R.string.profile_balanced);
            case PerfProfile.QUALITY: return getString(R.string.profile_quality);
            default: return "Custom";
        }
    }

    private static final int MAX_WORLDS = 40;

    private void setStatus(String text, int colorRes) {
        int color = androidx.core.content.ContextCompat.getColor(this, colorRes);
        TextView t = findViewById(R.id.statusText);
        t.setText(text);
        t.setTextColor(colorRes == R.color.cx_purple ? androidx.core.content.ContextCompat.getColor(this, R.color.cx_purple_light) : color);
        findViewById(R.id.statusDot).getBackground().mutate().setTint(color);
    }

    // ---- Navigation -----------------------------------------------------------------------

    /** Sidebar items and their panes, in sidebar order (also the order of the slide directions). */
    private static final int[] NAV = Sidebar.ITEMS;
    private static final int[] PANES = {R.id.paneHome, R.id.paneMods, R.id.paneAccount, R.id.paneVersions,
            R.id.paneWorlds, R.id.paneSettings};
    private static final int MODS = 1, SETTINGS = 5;

    /** Mods and Settings panes, inflated the first time they are opened. */
    private ModsScreen mods;
    private SettingsScreen settings;

    private void bindNavigation() {
        for (int k = 0; k < NAV.length; k++) {
            int pane = PANES[k];
            findViewById(NAV[k]).setOnClickListener(v -> showPane(pane));
        }
        findViewById(R.id.statusAccount).setOnClickListener(v -> showPane(R.id.paneAccount));
        findViewById(R.id.versionPicker).setOnClickListener(this::showInstancePicker);
        findViewById(R.id.newsMore).setOnClickListener(v -> showAllNews());
        bindWorldsTabs();
        View loadingView = getLayoutInflater().inflate(R.layout.view_loading, null);
        addContentView(loadingView, new android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        loading = new LoadingPane(this, loadingView, disk, this::cancelLoading);
        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (loading.isShowing()) return; // Cancel is on the loading screen
                if (visiblePaneIndex() != 0 || paneTarget > 0) {
                    showPane(R.id.paneHome);
                    return;
                }
                setEnabled(false);
                getOnBackPressedDispatcher().onBackPressed();
                setEnabled(true);
            }
        });
        swapPane(0, Integer.MIN_VALUE, true);
    }

    private int visiblePaneIndex() {
        for (int k = 0; k < PANES.length; k++) if (findViewById(PANES[k]).getVisibility() == View.VISIBLE) return k;
        return 0;
    }

    /** Pane the running transition will show (-1: none); a tap while a pane slides out retargets it. */
    private int paneTarget = -1;
    private long paneTargetSince;

    private void showPane(int pane) {
        int target = 0;
        for (int k = 0; k < PANES.length; k++) if (PANES[k] == pane) target = k;
        if (target == MODS && selectedInstance() == null) {
            snack(R.string.create_instance_first);
            return;
        }
        Sidebar.highlight(this, NAV[target]);
        if (paneTarget >= 0 && android.os.SystemClock.uptimeMillis() - paneTargetSince < 600) {
            paneTarget = target; // the pane already sliding out lands on the newest choice
            return;
        }
        int cur = visiblePaneIndex();
        if (target == cur) return;
        View current = findViewById(PANES[cur]);
        paneTarget = target;
        paneTargetSince = android.os.SystemClock.uptimeMillis();
        Sidebar.exit(current, Sidebar.direction(NAV[cur], NAV[target]), () -> {
            int t = paneTarget;
            paneTarget = -1;
            if (t < 0) t = cur;
            swapPane(t, t == cur ? 0 : Sidebar.direction(NAV[cur], NAV[t]), false);
        });
    }

    /** Prepares Mods/Settings before they become visible; leaving Settings refreshes what it affects. */
    private void preparePane(int target, int previous) {
        if (target == MODS) {
            if (mods == null) {
                android.view.ViewGroup box = findViewById(R.id.paneMods);
                mods = new ModsScreen(this, getLayoutInflater().inflate(R.layout.screen_mods, box, true), () -> {
                    showPane(R.id.paneHome);
                    refreshInstances();
                });
            }
            Instance i = selectedInstance();
            if (i != null) mods.open(i);
        } else if (target == SETTINGS) {
            if (settings == null) {
                android.view.ViewGroup box = findViewById(R.id.paneSettings);
                settings = new SettingsScreen(this, getLayoutInflater().inflate(R.layout.screen_settings, box, true), disk);
            }
            settings.onShow();
        }
        if (previous == SETTINGS && target != SETTINGS) refreshInstances(); // memory / performance shown on Home
    }

    /** Without animation: the first pane at startup, or a pane chosen from another screen. */
    private void swapPane(int target, int dir, boolean placeIndicator) {
        preparePane(target, visiblePaneIndex());
        for (int k = 0; k < PANES.length; k++) {
            View p = findViewById(PANES[k]);
            p.setVisibility(k == target ? View.VISIBLE : View.GONE);
        }
        if (placeIndicator) Sidebar.highlight(this, NAV[target], false);
        if (dir != Integer.MIN_VALUE) Sidebar.enter(findViewById(PANES[target]), dir);
    }

    /** Quick switch between instances from the home card; the last entry opens the Versions pane. */
    private void showInstancePicker(View anchor) {
        PopupMenu m = new PopupMenu(this, anchor);
        List<Instance> all = new ArrayList<>(store.list());
        for (int k = 0; k < all.size(); k++) {
            Instance i = all.get(k);
            m.getMenu().add(0, k, k, i.name + "  ·  " + i.minecraftVersion);
        }
        m.getMenu().add(1, -1, all.size(), R.string.manage_instances);
        m.setOnMenuItemClickListener(item -> {
            if (item.getItemId() < 0) {
                showPane(R.id.paneVersions);
                return true;
            }
            app.config().selectedInstanceId = all.get(item.getItemId()).id;
            app.saveConfig();
            refreshInstances();
            return true;
        });
        m.show();
    }

    // ---- News -----------------------------------------------------------------------------

    /** CraftXR's own release notes (res/values/news.xml), "title|body|yyyy-MM-dd", newest first. */
    private String[][] news() {
        String[] raw = getResources().getStringArray(R.array.news);
        // Newer news from the repository (news.json, fetched by fetchFeed) replaces the bundled list.
        File cached = app.paths().cacheFile("news.json");
        if (cached.isFile()) {
            try {
                List<LauncherFeed.Item> items = LauncherFeed.parseNews(new String(
                        java.nio.file.Files.readAllBytes(cached.toPath()), java.nio.charset.StandardCharsets.UTF_8));
                if (!items.isEmpty()) {
                    raw = new String[items.size()];
                    for (int k = 0; k < raw.length; k++) {
                        LauncherFeed.Item it = items.get(k);
                        raw[k] = it.title.replace('|', '/') + "|" + it.body.replace('|', '/') + "|" + it.date;
                    }
                }
            } catch (IOException e) {
                Log.w(TAG, "Cached news unreadable", e);
            }
        }
        String[][] out = new String[raw.length][];
        for (int k = 0; k < raw.length; k++) {
            String[] parts = raw[k].split("\\|", 3);
            String date = parts.length > 2 ? parts[2] : "";
            try {
                date = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM)
                        .format(new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(date));
            } catch (java.text.ParseException ignored) {
                // keep as written
            }
            out[k] = new String[]{parts[0], parts.length > 1 ? parts[1] : "", date};
        }
        return out;
    }

    /** News from the repository and the newest launcher release; both optional (offline = bundled news). */
    private void fetchFeed() {
        io.execute(() -> {
            try {
                String json = LauncherFeed.fetchNewsJson(app.http());
                File f = app.paths().cacheFile("news.json");
                //noinspection ResultOfMethodCallIgnored
                f.getParentFile().mkdirs();
                java.nio.file.Files.write(f.toPath(), json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                main.post(() -> {
                    if (!isDestroyed()) showNews();
                });
            } catch (IOException | RuntimeException e) {
                Log.i(TAG, "News not updated: " + e.getMessage());
            }
            try {
                LauncherFeed.Release r = LauncherFeed.newerRelease(app.http(), BuildConfig.VERSION_NAME);
                if (r != null) main.post(() -> {
                    if (!isDestroyed()) offerUpdate(r);
                });
            } catch (IOException | RuntimeException e) {
                Log.i(TAG, "Update check skipped: " + e.getMessage());
            }
        });
    }

    /** A newer CraftXR release: tell once per version and link to its page (nothing is installed from here). */
    private void offerUpdate(LauncherFeed.Release r) {
        android.content.SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        if (r.version.equals(prefs.getString("updateSeen", null))) return;
        prefs.edit().putString("updateSeen", r.version).apply();
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.update_title, r.version))
                .setMessage(getString(R.string.update_body, BuildConfig.VERSION_NAME)
                        + (r.notes.isEmpty() ? "" : "\n\n" + r.notes))
                .setPositiveButton(R.string.update_open, (d, w) -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(r.pageUrl)));
                    } catch (android.content.ActivityNotFoundException e) {
                        snack(R.string.no_browser);
                    }
                })
                .setNegativeButton(R.string.not_now, null)
                .show();
    }

    private void showNews() {
        String[][] n = news();
        if (n.length == 0) {
            findViewById(R.id.newsCard).setVisibility(View.GONE);
            return;
        }
        ((TextView) findViewById(R.id.newsTitle)).setText(n[0][0]);
        ((TextView) findViewById(R.id.newsBody)).setText(n[0][1]);
        ((TextView) findViewById(R.id.newsDate)).setText(n[0][2]);
    }

    private void showAllNews() {
        StringBuilder sb = new StringBuilder();
        for (String[] item : news()) {
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(item[0]).append("  ·  ").append(item[2]).append('\n').append(item[1]);
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.whats_new)
                .setMessage(sb)
                .setPositiveButton(R.string.close, null)
                .show();
    }

    /** The selected instance's singleplayer worlds, most recently played first. */
    private void showWorlds(Instance i, Snapshot snap) {
        android.widget.LinearLayout list = findViewById(R.id.worldsList);
        list.removeAllViews();
        List<Worlds.World> worlds = snap.worlds;
        long now = System.currentTimeMillis();
        android.view.LayoutInflater inflater = getLayoutInflater();
        for (int n = 0; n < Math.min(MAX_WORLDS, worlds.size()); n++) {
            Worlds.World w = worlds.get(n);
            View row = inflater.inflate(R.layout.item_world, list, false);
            ((TextView) row.findViewById(R.id.worldName)).setText(w.folder);
            ((TextView) row.findViewById(R.id.worldWhen)).setText(Worlds.ago(w.lastPlayed, now));
            ImageView icon = row.findViewById(R.id.worldIcon);
            Bitmap b = n < snap.icons.length ? snap.icons[n] : null;
            if (b != null) icon.setImageBitmap(b);
            else icon.setImageResource(R.drawable.ic_world);
            row.setOnClickListener(v -> askQuickPlay(i, w.folder));
            list.addView(row);
        }
        if (serversTab) {
            serversPane.showIfChanged(i); // a status refresh must not ping every server again
            return;
        }
        ((TextView) findViewById(R.id.worldsLabel)).setText(worlds.isEmpty() ? "" : String.valueOf(worlds.size()));
        findViewById(R.id.worldsEmpty).setVisibility(i != null && worlds.isEmpty() ? View.VISIBLE : View.GONE);
    }

    /** World to open directly on the next launch (set by tapping a world; PLAY itself clears it). */
    private String pendingQuickPlay;
    /** Server to join on the next launch (set by tapping a server). */
    private String pendingQuickPlayServer;
    /** My Worlds → Servers (multiplayer list of the selected instance). */
    private ServersPane serversPane;
    private boolean serversTab;

    private void bindWorldsTabs() {
        serversPane = new ServersPane(this, findViewById(R.id.paneWorlds), disk, new ServersPane.Host() {
            @Override
            public boolean gameRunning() {
                return gameRunning;
            }

            @Override
            public void join(String address) {
                pendingQuickPlay = null;
                pendingQuickPlayServer = address;
                onPlay();
            }
        });
        ((com.google.android.material.button.MaterialButtonToggleGroup) findViewById(R.id.worldsTabs))
                .addOnButtonCheckedListener((g, id, checked) -> {
                    if (!checked) return;
                    serversTab = id == R.id.tabServers;
                    updateWorldsTab();
                    if (serversTab) serversPane.show(selectedInstance());
                });
    }

    private void updateWorldsTab() {
        findViewById(R.id.worldsScroll).setVisibility(serversTab ? View.GONE : View.VISIBLE);
        findViewById(R.id.serversScroll).setVisibility(serversTab ? View.VISIBLE : View.GONE);
        findViewById(R.id.addServerButton).setVisibility(serversTab ? View.VISIBLE : View.GONE);
        if (serversTab) {
            findViewById(R.id.worldsEmpty).setVisibility(View.GONE);
            ((TextView) findViewById(R.id.worldsLabel)).setText("");
        } else {
            findViewById(R.id.serversEmpty).setVisibility(View.GONE);
            updateSelection();
        }
    }

    /** My Worlds: tapping a world starts Minecraft straight into it. */
    private void askQuickPlay(Instance i, String world) {
        if (gameRunning) {
            snack(getString(R.string.quick_play_running));
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.quick_play_title, world))
                .setMessage(getString(R.string.quick_play_body, i.name, i.minecraftVersion))
                .setPositiveButton(R.string.play, (d, w) -> {
                    pendingQuickPlay = world;
                    pendingQuickPlayServer = null;
                    onPlay();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** While the panel is visible: notice the game starting or ending (it runs in another process). */
    private final Runnable gameWatch = new Runnable() {
        private boolean wasRunning;

        @Override
        public void run() {
            disk.execute(() -> {
                boolean running = GameProcess.isRunning(LauncherActivity.this);
                main.post(() -> {
                    if (running == wasRunning || isDestroyed()) return;
                    wasRunning = running;
                    updateSelection();
                    if (!running && loading.isShowing()) {
                        loading.hide(); // ended before VR: the result dialog says why
                        unbindGame();
                    }
                    if (!running) showGameResultIfAny();
                });
            });
            main.postDelayed(this, 2000);
        }
    };

    private void confirmStopGame() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.stop_title)
                .setMessage(R.string.stop_body)
                .setPositiveButton(R.string.stop_game, (d, w) -> {
                    gamePending = false; // a stop is not a crash: no "game ended" dialog
                    GameProcess.stop(this);
                    Log.i(TAG, "Game stopped from the launcher");
                    main.postDelayed(this::updateSelection, 600);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---- Version manifest -----------------------------------------------------------------

    private void loadManifest(boolean force) {
        manifestStatus.setText(R.string.manifest_checking);
        ManifestRepository repo = new ManifestRepository(app.paths().cacheFile("version_manifest_v2.json"));
        io.execute(() -> {
            try {
                ManifestRepository.Result r = repo.load(force);
                main.post(() -> {
                    manifest = r.manifest;
                    manifestStatus.setText(r.warning != null ? r.warning
                            : getString(r.fromCache ? R.string.manifest_latest_cached : R.string.manifest_latest, r.manifest.latest.release));
                });
            } catch (Exception e) {
                Log.w(TAG, "Version list unavailable", e);
                main.post(() -> manifestStatus.setText(getString(R.string.manifest_unavailable, UserError.from(e).title)));
            }
        });
    }

    // ---- Play -------------------------------------------------------------------------

    private void onPlay() {
        if (GameProcess.isRunning(this)) {
            confirmStopGame();
            return;
        }
        Instance inst = selectedInstance();
        if (inst == null) return;
        if (app.downloads().isBusy()) {
            snack(R.string.busy_downloading);
            return;
        }
        if (app.config().devImmersiveTest) {
            launchJvmProbe(inst);
            return;
        }
        if (app.accounts().current() != null && isPlayable(inst)) {
            play(inst);
            return;
        }
        if (BuildConfig.DEBUG && app.accounts().current() == null && hasDevImport(inst)) {
            askDevPlayOffline(inst);
            return;
        }
        prepare(inst);
    }

    /**
     * PLAY: signed in → plan and install every game file. Signed out → fetch only the version
     * metadata (no account needed) and ask the player to sign in to continue.
     */
    private void prepare(Instance inst) {
        if (manifest == null) {
            setProgress(getString(R.string.loading_version_list), -1);
            ManifestRepository repo = new ManifestRepository(app.paths().cacheFile("version_manifest_v2.json"));
            io.execute(() -> {
                try {
                    ManifestRepository.Result r = repo.load(false);
                    main.post(() -> {
                        manifest = r.manifest;
                        hideIdleProgress();
                        prepare(inst);
                    });
                } catch (Exception e) {
                    main.post(() -> {
                        hideIdleProgress();
                        ErrorDialogs.show(this, e, () -> prepare(inst));
                    });
                }
            });
            return;
        }
        VersionManifest.Entry entry = manifest.find(inst.minecraftVersion);
        if (entry == null) {
            ErrorDialogs.show(this, new DownloadException(DownloadException.Kind.HTTP,
                    "Mojang does not list " + inst.minecraftVersion, 404, null), null);
            return;
        }
        if (app.accounts().current() != null) {
            install(inst, entry);
            return;
        }
        try {
            app.downloads().start(getString(R.string.preparing_minecraft, inst.minecraftVersion),
                    Collections.singletonList(VersionMetadata.task(app.paths(), entry)),
                    () -> onPrepared(inst, entry));
            updateSelection();
        } catch (DownloadException e) {
            ErrorDialogs.show(this, e, () -> prepare(inst));
        }
    }

    /** Signed in: refresh the session, plan every file, confirm the size, then download. */
    private void install(Instance inst, VersionManifest.Entry entry) {
        setProgress(getString(R.string.resolving_files), -1);
        playButton.setEnabled(false);
        app.accounts().ensureFresh(new Accounts.Result<Account>() {
            @Override
            public void ok(Account account) {
                boolean perf = app.config().performanceMods;
                InstallPlanner planner = new InstallPlanner(app.paths(), app.http(),
                        new FabricMeta(app.http()), new Modrinth(app.http()));
                io.execute(() -> {
                    try {
                        InstallPlanner.Plan plan = planner.plan(account, inst, entry, perf);
                        main.post(() -> confirmInstall(inst, planner, plan));
                    } catch (Exception e) {
                        main.post(() -> {
                            hideIdleProgress();
                            updateSelection();
                            ErrorDialogs.show(LauncherActivity.this, e, () -> install(inst, entry));
                        });
                    }
                });
            }

            @Override
            public void error(Throwable t) {
                hideIdleProgress();
                updateSelection();
                if (t instanceof AuthException && ((AuthException) t).kind == AuthException.Kind.SESSION_EXPIRED) {
                    SignInDialog.show(LauncherActivity.this, app.accounts(), a -> install(inst, entry));
                } else {
                    ErrorDialogs.show(LauncherActivity.this, t, () -> install(inst, entry));
                }
            }
        });
    }

    private void confirmInstall(Instance inst, InstallPlanner planner, InstallPlanner.Plan plan) {
        hideIdleProgress();
        updateSelection();
        if (isFinishing()) return;
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.install_title, inst.minecraftVersion))
                .setMessage(getString(R.string.install_body, plan.summary(), Format.bytes(plan.knownBytes + runtimeBytes(plan)),
                        plan.tasks.size() + (runtimeBytes(plan) > 0 ? 1 : 0)))
                .setPositiveButton(R.string.install, (d, w) -> startInstall(inst, planner, plan))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** Download size of the Java runtime this plan still needs (0 if installed). */
    private long runtimeBytes(InstallPlanner.Plan plan) {
        JavaRuntime rt = JavaRuntimes.forRequirement(plan.javaMajor);
        return rt != null && !runtimes().isInstalled(rt) ? rt.size : 0;
    }

    private void startInstall(Instance inst, InstallPlanner planner, InstallPlanner.Plan plan) {
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1); // optional: progress notification
        }
        JavaRuntime rt = JavaRuntimes.forRequirement(plan.javaMajor);
        List<DownloadTask> tasks = new ArrayList<>(plan.tasks);
        boolean needRuntime = rt != null && !runtimes().isInstalled(rt);
        if (needRuntime) tasks.add(runtimes().downloadTask(rt));
        try {
            app.downloads().start(getString(R.string.installing_minecraft, inst.minecraftVersion), tasks, () -> io.execute(() -> {
                try {
                    if (needRuntime) runtimes().install(rt);
                    planner.finish(inst, plan);
                    main.post(() -> onInstalled(inst, plan));
                } catch (IOException e) {
                    main.post(() -> ErrorDialogs.show(this, e, null));
                }
            }));
            updateSelection();
        } catch (DownloadException e) {
            ErrorDialogs.show(this, e, () -> startInstall(inst, planner, plan));
        }
    }

    private void onInstalled(Instance inst, InstallPlanner.Plan plan) {
        refreshInstances();
        app.downloads().dismiss();
        if (isFinishing()) return;
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.installed_title, inst.minecraftVersion))
                .setMessage(getString(R.string.installed_body, plan.loaderVersion, plan.mods.size()))
                .setPositiveButton(R.string.play, (d, w) -> play(inst))
                .setNegativeButton(R.string.not_now, null)
                .show();
    }

    /** Installed by CraftXR (marker + complete version files) and its Java runtime is unpacked. */
    private boolean isPlayable(Instance inst) {
        InstallPlanner.InstanceMarker m = InstallPlanner.readMarker(app.paths(), inst);
        if (m == null || m.fabricProfileId == null) return false;
        if (InstallState.inspect(app.paths(), inst.minecraftVersion).status != InstallState.Status.INSTALLED) return false;
        JavaRuntime rt = JavaRuntimes.forRequirement(m.javaMajor);
        return rt != null && runtimes().isInstalled(rt);
    }

    /** Refreshes the Minecraft session (the game process reads it from the encrypted store), then starts the game. */
    private void play(Instance inst) {
        setProgress(getString(R.string.starting_minecraft), -1);
        playButton.setEnabled(false);
        app.accounts().ensureFresh(new Accounts.Result<Account>() {
            @Override
            public void ok(Account account) {
                launchGameProcess(inst, LaunchContract.MODE_GAME);
            }

            @Override
            public void error(Throwable t) {
                hideIdleProgress();
                updateSelection();
                if (t instanceof AuthException && ((AuthException) t).kind == AuthException.Kind.SESSION_EXPIRED) {
                    SignInDialog.show(LauncherActivity.this, app.accounts(), a -> play(inst));
                } else {
                    ErrorDialogs.show(LauncherActivity.this, t, () -> play(inst));
                }
            }
        });
    }

    private void onPrepared(Instance inst, VersionManifest.Entry entry) {
        refreshInstances();
        app.downloads().dismiss();
        if (isFinishing()) return;
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.sign_in_to_install_title)
                .setMessage(getString(R.string.sign_in_to_install_body, inst.minecraftVersion))
                .setPositiveButton(R.string.sign_in, (d, w) -> SignInDialog.show(this, app.accounts(), acc -> {
                    snack(getString(R.string.signed_in_as, acc.name));
                    install(inst, entry);
                }))
                .setNegativeButton(R.string.not_now, null)
                .show();
    }

    private void retryDownloads() {
        try {
            app.downloads().retry();
        } catch (DownloadException e) {
            ErrorDialogs.show(this, e, this::retryDownloads);
        }
    }

    // ---- Java runtime self-test (developer mode) ------------------------------------------

    private RuntimeInstaller runtimes() {
        return new RuntimeInstaller(app.paths().runtimesDir());
    }

    /** PLAY in developer mode: make sure the JRE is installed, then boot it in the game process. */
    private void launchJvmProbe(Instance inst) {
        JavaRuntime rt = JavaRuntimes.JRE_21;
        RuntimeInstaller ri = runtimes();
        if (ri.isInstalled(rt)) {
            launchGameProcess(inst, LaunchContract.MODE_JVM_PROBE);
            return;
        }
        if (ri.archive(rt).isFile()) { // downloaded earlier but not unpacked
            unpackRuntime(rt, () -> launchJvmProbe(inst));
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.runtime_download_title, rt.major))
                .setMessage(getString(R.string.runtime_download_body, rt.major, Format.bytes(rt.size)))
                .setPositiveButton(R.string.download, (d, w) -> {
                    try {
                        app.downloads().start("Java " + rt.major + " runtime", Collections.singletonList(ri.downloadTask(rt)),
                                () -> unpackRuntime(rt, () -> launchJvmProbe(inst)));
                        updateSelection();
                    } catch (DownloadException e) {
                        ErrorDialogs.show(this, e, () -> launchJvmProbe(inst));
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void unpackRuntime(JavaRuntime rt, Runnable then) {
        app.downloads().dismiss();
        setProgress(getString(R.string.runtime_unpacking, rt.major), -1);
        playButton.setEnabled(false);
        io.execute(() -> {
            try {
                runtimes().install(rt);
                Log.i(TAG, rt + " installed");
                main.post(() -> {
                    hideIdleProgress();
                    updateSelection();
                    then.run();
                });
            } catch (IOException e) {
                Log.e(TAG, "Runtime unpack failed", e);
                main.post(() -> {
                    hideIdleProgress();
                    updateSelection();
                    ErrorDialogs.show(this, e, () -> unpackRuntime(rt, then));
                });
            }
        });
    }

    // ---- Loading screen while the game boots in GameService --------------------------------------
    private LoadingPane loading;
    private boolean gameBound;
    /** Binding keeps the booting game process at foreground priority while the panel shows its progress. */
    private final android.content.ServiceConnection gameConnection = new android.content.ServiceConnection() {
        @Override
        public void onServiceConnected(android.content.ComponentName name, android.os.IBinder service) {
        }

        @Override
        public void onServiceDisconnected(android.content.ComponentName name) {
            unbindGame(); // the game process ended: never wait for it to come back
        }
    };

    private void unbindGame() {
        if (!gameBound) return;
        gameBound = false;
        try {
            unbindService(gameConnection);
        } catch (IllegalArgumentException ignored) {
            // not bound
        }
    }

    private void cancelLoading() {
        gamePending = false; // a cancel is not a crash: no "game ended" dialog
        loading.hide();
        unbindGame();
        disk.execute(() -> GameProcess.stop(this));
        Log.i(TAG, "Game start cancelled from the loading screen");
        main.postDelayed(this::updateSelection, 600);
    }

    /** Last known state of the :game process (updated by updateSelection / gameWatch). */
    private boolean gameRunning;
    private boolean probePending;
    private boolean gamePending;

    // ---- Developer: offline test with game files imported from the owner's PC (debug builds only) --------
    // adb shell am start -n dev.craftxr/.launcher.LauncherActivity --es dev_play_offline <PlayerName>
    // Used by tools/dev-import-minecraft.ps1. Mojang files are only verified here, never downloaded.

    static final String EXTRA_DEV_PLAY_OFFLINE = "dev_play_offline";

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleDevIntent(intent);
    }

    static final String EXTRA_DEV_PREPARE_IMPORT = "dev_prepare_import";
    static final String DEV_IMPORT_READY = ".dev-import-ready";

    /**
     * adb cannot create folders inside the app's external storage (Android 11+), but it can write files into
     * folders the app made. So the app creates the folder tree the import needs, then signals the script.
     */
    private void prepareDevImport(Instance inst) {
        InstallPlanner planner = new InstallPlanner(app.paths(), app.http(), new FabricMeta(app.http()), new Modrinth(app.http()));
        io.execute(() -> {
            File ready = new File(app.paths().minecraftHome(), DEV_IMPORT_READY);
            //noinspection ResultOfMethodCallIgnored
            ready.delete();
            try {
                VersionManifest m = manifest != null ? manifest
                        : new ManifestRepository(app.paths().cacheFile("version_manifest_v2.json")).load(false).manifest;
                VersionManifest.Entry entry = m.find(inst.minecraftVersion);
                if (entry == null) throw new IOException("Mojang does not list " + inst.minecraftVersion);
                InstallPlanner.Plan plan = planner.planLocalImport(inst, entry, app.config().performanceMods);
                java.util.Set<File> dirs = new java.util.HashSet<>();
                for (DownloadTask t : plan.localFiles) dirs.add(t.dest.getParentFile());
                for (DownloadTask t : plan.tasks) dirs.add(t.dest.getParentFile());
                for (File d : dirs) {
                    if (d != null && !d.isDirectory() && !d.mkdirs()) throw new IOException("Cannot create " + d);
                }
                java.nio.file.Files.write(ready.toPath(), String.valueOf(dirs.size()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                Log.i(TAG, "DEV: created " + dirs.size() + " folders for the import of " + inst.minecraftVersion);
            } catch (Exception e) {
                Log.e(TAG, "DEV: import preparation failed", e);
                main.post(() -> ErrorDialogs.show(this, e, null));
            }
        });
    }

    private void handleDevIntent(Intent intent) {
        if (!BuildConfig.DEBUG || intent == null) return;
        if (intent.getBooleanExtra(EXTRA_DEV_PREPARE_IMPORT, false)) {
            intent.removeExtra(EXTRA_DEV_PREPARE_IMPORT);
            Instance sel = selectedInstance();
            if (sel != null) prepareDevImport(sel);
            return;
        }
        String name = intent.getStringExtra(EXTRA_DEV_PLAY_OFFLINE);
        intent.removeExtra(EXTRA_DEV_PLAY_OFFLINE);
        if (name == null || !name.matches("[A-Za-z0-9_]{3,16}")) return;
        Instance inst = selectedInstance();
        if (inst == null) return;
        devPlayOffline(inst, name);
    }

    /** Debug builds: the instance's Minecraft version was imported from the PC (tools/dev-import-minecraft.ps1). */
    private boolean hasDevImport(Instance inst) {
        String v = inst.minecraftVersion;
        return new File(app.paths().minecraftHome(), "versions/" + v + "/" + v + ".jar").isFile();
    }

    /** Debug builds, signed out: PLAY offers the offline test with the imported files (or signing in). */
    private void askDevPlayOffline(Instance inst) {
        android.widget.EditText nameField = new android.widget.EditText(this);
        nameField.setSingleLine(true);
        nameField.setText(app.config().devOfflineName);
        nameField.setSelectAllOnFocus(true);
        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        box.setPadding(pad, pad / 3, pad, 0);
        box.addView(nameField);
        new MaterialAlertDialogBuilder(this)
                .setTitle("Developer test: play offline")
                .setMessage("Minecraft " + inst.minecraftVersion + " was imported from your PC. Play it offline"
                        + " (singleplayer only, debug build) with this player name:")
                .setView(box)
                .setPositiveButton("Play offline", (d, w) -> {
                    String name = nameField.getText().toString().trim();
                    if (!name.matches("[A-Za-z0-9_]{3,16}")) {
                        snack("Name: 3–16 letters, digits or _");
                        return;
                    }
                    app.config().devOfflineName = name;
                    app.saveConfig();
                    devPlayOffline(inst, name);
                })
                .setNeutralButton(R.string.sign_in, (d, w) -> prepare(inst))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** Verifies the imported Mojang files (never downloads them), installs Fabric + mods, launches offline. */
    private void devPlayOffline(Instance inst, String name) {
        if (!BuildConfig.DEBUG) return;
        Log.w(TAG, "DEV: offline test of " + inst.minecraftVersion + " as " + name + " (imported game files)");
        setProgress("DEV: verifying imported game files…", -1);
        playButton.setEnabled(false);
        boolean perf = app.config().performanceMods;
        InstallPlanner planner = new InstallPlanner(app.paths(), app.http(), new FabricMeta(app.http()), new Modrinth(app.http()));
        io.execute(() -> {
            try {
                VersionManifest m = manifest != null ? manifest
                        : new ManifestRepository(app.paths().cacheFile("version_manifest_v2.json")).load(false).manifest;
                VersionManifest.Entry entry = m.find(inst.minecraftVersion);
                if (entry == null) throw new IOException("Mojang does not list " + inst.minecraftVersion);
                InstallPlanner.Plan plan = planner.planLocalImport(inst, entry, perf);
                List<DownloadTask> missing = InstallPlanner.missingLocalFiles(plan);
                if (!missing.isEmpty()) {
                    throw new IOException(missing.size() + " of " + plan.localFiles.size() + " imported game files are missing or"
                            + " damaged (first: " + missing.get(0).dest + "). Run tools/dev-import-minecraft.ps1 again.");
                }
                Log.i(TAG, "DEV: " + plan.localFiles.size() + " imported Mojang files verified; " + plan.summary());
                main.post(() -> devInstallAndPlay(inst, planner, plan, name));
            } catch (Exception e) {
                main.post(() -> {
                    hideIdleProgress();
                    updateSelection();
                    ErrorDialogs.show(this, e, null);
                });
            }
        });
    }

    /** Downloads only Fabric, the mods and (if needed) the Java runtime, writes the markers, then launches offline. */
    private void devInstallAndPlay(Instance inst, InstallPlanner planner, InstallPlanner.Plan plan, String name) {
        JavaRuntime rt = JavaRuntimes.forRequirement(plan.javaMajor);
        List<DownloadTask> tasks = new ArrayList<>(plan.tasks);
        boolean needRuntime = rt != null && !runtimes().isInstalled(rt);
        if (needRuntime) tasks.add(runtimes().downloadTask(rt));
        try {
            app.downloads().start("DEV: Fabric + mods for " + inst.minecraftVersion, tasks, () -> io.execute(() -> {
                try {
                    if (needRuntime) runtimes().install(rt);
                    planner.finish(inst, plan);
                    main.post(() -> {
                        refreshInstances();
                        app.downloads().dismiss();
                        launchGameProcess(inst, LaunchContract.MODE_GAME, name);
                    });
                } catch (IOException e) {
                    main.post(() -> ErrorDialogs.show(this, e, null));
                }
            }));
            updateSelection();
        } catch (DownloadException e) {
            ErrorDialogs.show(this, e, null);
        }
    }

    private void launchGameProcess(Instance inst, String mode) {
        launchGameProcess(inst, mode, null);
    }

    /** Launcher settings with this instance's own profile and render distance applied (a copy). */
    private LauncherConfig effectiveConfig(Instance inst) {
        return PerfProfile.forInstance(app.config(), inst.perfProfileOverride, inst.renderDistanceOverride);
    }

    private void launchGameProcess(Instance inst, String mode, String devOfflineName) {
        LauncherConfig c = effectiveConfig(inst);
        LaunchContract.Request req = new LaunchContract.Request();
        req.mode = mode;
        req.minecraftVersion = inst.minecraftVersion;
        req.instanceId = inst.id;
        req.instanceName = inst.name;
        req.memoryMb = inst.effectiveMemoryMb(c.memoryMb);
        req.renderScale = c.renderScale;
        req.refreshRateHz = c.refreshRateHz;
        req.perfLevel = PerfProfile.xrLevel(c);
        req.vivecraft = GameTuning.vivecraft(c);
        req.gameOptions = GameTuning.options(c);
        req.transitionTestOnly = LaunchContract.MODE_TRANSITION.equals(mode);
        req.devOfflineName = BuildConfig.DEBUG ? devOfflineName : null;
        req.quickPlayWorld = pendingQuickPlay;
        req.quickPlayServer = pendingQuickPlay == null ? pendingQuickPlayServer : null;
        pendingQuickPlay = null;
        pendingQuickPlayServer = null;
        try {
            store.markPlayed(inst.id);
        } catch (IOException e) {
            Log.w(TAG, "markPlayed failed", e);
        }
        //noinspection ResultOfMethodCallIgnored
        app.paths().jvmProbeResult().delete();
        //noinspection ResultOfMethodCallIgnored
        app.paths().gameResult().delete();
        probePending = LaunchContract.MODE_JVM_PROBE.equals(mode);
        gamePending = LaunchContract.MODE_GAME.equals(mode);
        Log.i(TAG, "Starting game process (" + mode + ") for " + inst.id + " (" + req.minecraftVersion + ")");
        if (gamePending) {
            // Minecraft boots behind this panel (GameService) with a loading screen; VR opens when it is ready.
            String encoded = LaunchContract.encode(req);
            GameService.start(this, encoded);
            // No BIND_AUTO_CREATE: that would make Android re-create the service (and an empty :game process that
            // looks like a running game) after the game is closed from the Quest menu.
            gameBound = bindService(new Intent(this, GameService.class), gameConnection,
                    android.content.Context.BIND_IMPORTANT);
            loading.show(inst.name + "  ·  Minecraft " + inst.minecraftVersion,
                    new File(store.dirOf(inst), "logs/latest.log"));
            main.removeCallbacks(gameWatch);
            main.post(gameWatch);
            return;
        }
        setProgress(getString(R.string.starting_java), 1000);
        Intent i = new Intent(this, GameActivity.class)
                .setAction(GameActivity.ACTION_PLAY)
                .putExtra(LaunchContract.EXTRA_REQUEST, LaunchContract.encode(req))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        main.postDelayed(() -> {
            hideIdleProgress();
            startActivity(i);
        }, 350);
    }

    /** Called on resume: shows what the JVM self-test reported (or that it never finished). */
    private void showProbeResultIfAny() {
        if (!probePending) return;
        File f = app.paths().jvmProbeResult();
        if (!f.isFile()) return; // still running, or the game process has not ended yet
        probePending = false;
        JsonObject o;
        try {
            o = new Gson().fromJson(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8), JsonObject.class);
        } catch (Exception e) {
            ErrorDialogs.show(this, e, null);
            return;
        }
        boolean ok = o.has("ok") && o.get("ok").getAsBoolean();
        StringBuilder sb = new StringBuilder();
        String[][] rows = {
                {"xrRuntime", "OpenXR runtime"}, {"xrSystem", "Headset"}, {"xrEyeSize", "Eye resolution"},
                {"xrRefreshHz", "Refresh rate (Hz)"}, {"xrFramesRendered", "XR frames rendered"}, {"xrFps", "XR frame rate"},
                {"xrMaxState", "XR session reached"}, {"xrCleanExit", "XR clean exit"}, {"xrError", "XR error"},
                {"java.vm.name", "VM"}, {"java.version", "Version"}, {"os.arch", "Arch"},
                {"processors", "CPU cores"}, {"maxHeapMb", "Max heap (MB)"}, {"threads", "Threads"},
                {"sha256", "SHA-256"}, {"zlib", "zlib"}, {"files", "Files"}, {"https", "HTTPS"},
                {"glVersion", "OpenGL"}, {"glRenderer", "GL renderer"}, {"glslVersion", "GLSL"},
                {"glShaderMs", "GLSL 150 compile (ms)"}, {"glPixel", "Rendered pixel (RGBA)"},
                {"glError", "GL error"}, {"glVertexLog", "Vertex shader log"}, {"glFragmentLog", "Fragment shader log"},
                {"glLinkLog", "Link log"},
                {"lwjglVersion", "LWJGL"}, {"glfwVersion", "GLFW"}, {"lwjgl", "LWJGL window + GL"},
                {"lwjglPixel", "LWJGL pixel (RGB)"}, {"lwjglStbQuads", "stb text quads"},
                {"freetype", "FreeType"}, {"openal", "OpenAL"},
                {"openvr", "OpenVR (Vivecraft path)"}, {"openvrInitMs", "OpenVR init (ms)"},
                {"openvrTexturePixel", "Eye texture via GLES (RGB)"},
                {"failures", "Failed checks"}, {"bootError", "Boot error"}, {"exitCode", "Exit code"},
                {"elapsedMs", "Probe time (ms)"}, {"wallMs", "Total time (ms)"}};
        for (String[] r : rows) {
            if (!o.has(r[0]) || o.get(r[0]).isJsonNull()) continue;
            String v = o.get(r[0]).getAsString();
            if (v.isEmpty()) continue;
            sb.append(r[1]).append(": ").append(v).append('\n');
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(ok ? R.string.jvm_probe_ok : R.string.jvm_probe_failed)
                .setMessage(sb.toString().trim())
                .setPositiveButton(R.string.ok, null)
                .setNeutralButton(R.string.view_log, (d, w) -> startActivity(new Intent(this, DiagnosticsActivity.class)))
                .show();
    }

    /** Called on resume after a game session: quiet on a normal exit, explains a failed start or crash. */
    private void showGameResultIfAny() {
        if (!gamePending) return;
        File f = app.paths().gameResult();
        if (!f.isFile()) return; // the game process is still running
        gamePending = false;
        JsonObject o;
        try {
            o = new Gson().fromJson(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8), JsonObject.class);
        } catch (Exception e) {
            Log.w(TAG, "Unreadable game session result", e);
            return;
        }
        int code = o.has("exitCode") ? o.get("exitCode").getAsInt() : -1;
        if (code == 0) return;
        String error = o.has("error") ? o.get("error").getAsString() : null;
        String body = code == -200 && error != null ? error
                : getString(R.string.game_failed_body, code, error != null ? error : "-");
        Instance inst = o.has("instanceId") ? store.get(o.get("instanceId").getAsString()) : null;
        // Look through the game's logs for a known cause (off the UI thread), then show the result with advice.
        disk.execute(() -> {
            List<CrashAdvisor.Advice> advice = java.util.Collections.emptyList();
            java.util.Map<String, File> modFiles = java.util.Collections.emptyMap();
            if (inst != null) {
                File dir = store.dirOf(inst);
                StringBuilder text = new StringBuilder(error != null ? error : "").append('\n');
                text.append(CrashAdvisor.tail(new File(dir, "logs/latest.log"), 256 * 1024)).append('\n');
                File crash = newestCrashReport(new File(dir, "crash-reports"));
                if (crash != null) text.append(CrashAdvisor.tail(crash, 128 * 1024)).append('\n');
                text.append(CrashAdvisor.tail(new File(app.paths().logDir(), "game/latest.log"), 128 * 1024));
                advice = CrashAdvisor.analyze(text.toString(), code);
                modFiles = CrashAdvisor.modFiles(new File(dir, "mods"));
            }
            List<CrashAdvisor.Advice> found = advice;
            java.util.Map<String, File> mods = modFiles;
            main.post(() -> {
                if (!isDestroyed()) showGameFailure(body, inst, found, mods);
            });
        });
    }

    /** Newest crash report written in the last 30 minutes, if any. */
    private static File newestCrashReport(File dir) {
        File[] files = dir.listFiles((d, n) -> n.endsWith(".txt"));
        File best = null;
        if (files != null) for (File f : files) if (best == null || f.lastModified() > best.lastModified()) best = f;
        return best != null && System.currentTimeMillis() - best.lastModified() < 30 * 60_000L ? best : null;
    }

    private void showGameFailure(String body, Instance inst, List<CrashAdvisor.Advice> advice, java.util.Map<String, File> mods) {
        StringBuilder msg = new StringBuilder(body);
        Runnable action = null;
        String actionLabel = null;
        if (!advice.isEmpty()) msg.append("\n\n").append(getString(R.string.crash_help_header));
        for (CrashAdvisor.Advice a : advice) {
            File jar = a.modId != null ? mods.get(a.modId) : null;
            String line;
            Runnable act = null;
            String label = null;
            switch (a.kind) {
                case MISSING_DEPENDENCY:
                    line = getString(R.string.crash_missing_dep, a.modId, a.other);
                    String dep = a.other;
                    act = () -> searchMods(dep);
                    label = getString(R.string.crash_find_mod, dep);
                    break;
                case INCOMPATIBLE_MOD:
                    line = getString(R.string.crash_incompatible, a.modId, a.other);
                    break;
                case MIXIN_FAILURE:
                    line = getString(R.string.crash_mixin, a.modId);
                    break;
                case DUPLICATE_MOD: line = getString(R.string.crash_duplicate); break;
                case OUT_OF_MEMORY: line = getString(R.string.crash_oom); break;
                case KILLED: line = getString(R.string.crash_killed); break;
                case GRAPHICS: line = getString(R.string.crash_graphics); break;
                case DISK_FULL:
                    line = getString(R.string.crash_disk);
                    act = () -> showPane(R.id.paneSettings);
                    label = getString(R.string.settings);
                    break;
                default: line = getString(R.string.crash_corrupt); break;
            }
            if (jar != null && (a.kind == CrashAdvisor.Kind.INCOMPATIBLE_MOD || a.kind == CrashAdvisor.Kind.MIXIN_FAILURE)) {
                act = () -> disableMod(jar);
                label = getString(R.string.crash_disable_mod, a.modId);
            }
            if (inst != null && act == null && (a.kind == CrashAdvisor.Kind.OUT_OF_MEMORY || a.kind == CrashAdvisor.Kind.KILLED
                    || a.kind == CrashAdvisor.Kind.GRAPHICS)) {
                act = () -> InstanceDialogs.settings(this, store, inst, app.config(), x -> refreshInstances());
                label = getString(R.string.instance_settings);
            }
            msg.append("\n• ").append(line);
            if (action == null && act != null) {
                action = act;
                actionLabel = label;
            }
        }
        MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.game_failed_title)
                .setMessage(msg)
                .setNeutralButton(R.string.view_log, (d, w) -> startActivity(new Intent(this, DiagnosticsActivity.class)));
        if (action != null) {
            Runnable run = action;
            b.setPositiveButton(actionLabel, (d, w) -> run.run()).setNegativeButton(R.string.close, null);
        } else {
            b.setPositiveButton(R.string.ok, null);
        }
        b.show();
    }

    /** Crash help: the mod is renamed to *.jar.disabled (Fabric skips it; renaming it back restores it). */
    private void disableMod(File jar) {
        disk.execute(() -> {
            try {
                CrashAdvisor.disable(jar);
                main.post(() -> snack(getString(R.string.crash_mod_disabled, jar.getName())));
            } catch (IOException e) {
                main.post(() -> ErrorDialogs.show(this, e, null));
            }
        });
    }

    /** Opens Mods with a search, e.g. for a missing dependency. */
    private void searchMods(String query) {
        showPane(R.id.paneMods);
        if (mods != null) mods.searchFor(query);
    }

    // ---- Download progress ----------------------------------------------------------------

    @Override
    public void onDownloadUpdate(DownloadBatch batch, DownloadBatch.Snapshot s, boolean finished) {
        if (batch == null || s == null) {
            hideIdleProgress();
            updateSelection();
            return;
        }
        progressLabel.setVisibility(View.VISIBLE);
        progress.setVisibility(View.VISIBLE);
        downloadControls.setVisibility(View.VISIBLE);
        progress.setProgress((int) (s.fraction() * 1000));
        String bytes = s.totalBytes > 0 ? " · " + Format.bytes(s.doneBytes) + " / " + Format.bytes(s.totalBytes)
                : s.doneBytes > 0 ? " · " + Format.bytes(s.doneBytes) : "";
        switch (s.state) {
            case RUNNING:
                progressLabel.setText(batch.name + " · " + s.filesDone + "/" + s.filesTotal + " files" + bytes);
                downloadRetry.setVisibility(View.GONE);
                ((Button) downloadCancel).setText(R.string.cancel);
                break;
            case FAILED:
                progressLabel.setText(batch.name + " · " + s.filesFailed + " failed");
                downloadRetry.setVisibility(View.VISIBLE);
                ((Button) downloadCancel).setText(R.string.dismiss);
                if (finished) ErrorDialogs.show(this, s.firstError, this::retryDownloads);
                break;
            case CANCELLED:
                progressLabel.setText(batch.name + " · cancelled (resumes on retry)");
                downloadRetry.setVisibility(View.VISIBLE);
                ((Button) downloadCancel).setText(R.string.dismiss);
                break;
            case DONE:
                progressLabel.setText(batch.name + " · done" + bytes);
                downloadRetry.setVisibility(View.GONE);
                ((Button) downloadCancel).setText(R.string.dismiss);
                break;
        }
        if (finished) refreshInstances();
        playButton.setEnabled(!app.downloads().isBusy());
    }

    private void setProgress(String label, int value) {
        progressLabel.setText(label);
        progressLabel.setVisibility(View.VISIBLE);
        progress.setVisibility(View.VISIBLE);
        progress.setIndeterminate(value < 0);
        if (value >= 0) ObjectAnimator.ofInt(progress, "progress", 0, value).setDuration(300).start();
    }

    private void hideIdleProgress() {
        if (app.downloads().current() != null) return;
        progress.setIndeterminate(false);
        progressLabel.setVisibility(View.GONE);
        progress.setVisibility(View.GONE);
        downloadControls.setVisibility(View.GONE);
    }

    // ---- Connectivity ---------------------------------------------------------------------

    private void registerNetworkCallback() {
        if (connectivity == null || netCallback != null) return;
        offlineBanner.setVisibility(isOnline() ? View.GONE : View.VISIBLE);
        netCallback = new ConnectivityManager.NetworkCallback() {
            @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities caps) { postBanner(); }
            @Override public void onLost(Network n) { postBanner(); }
            @Override public void onAvailable(Network n) { postBanner(); }
        };
        try {
            connectivity.registerDefaultNetworkCallback(netCallback);
        } catch (RuntimeException e) {
            Log.w(TAG, "Network callback unavailable", e);
            netCallback = null;
        }
    }

    private void postBanner() {
        main.post(() -> {
            boolean online = isOnline();
            boolean shown = offlineBanner.getVisibility() == View.VISIBLE;
            if (online == !shown) return;
            offlineBanner.setVisibility(online ? View.GONE : View.VISIBLE);
            if (online && manifest == null) loadManifest(false);
        });
    }

    private boolean isOnline() {
        if (connectivity == null) return true;
        Network n = connectivity.getActiveNetwork();
        NetworkCapabilities caps = n == null ? null : connectivity.getNetworkCapabilities(n);
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    // ---- Crash reports ------------------------------------------------------------------

    private void showPendingCrashReport() {
        long seen = getPreferences(MODE_PRIVATE).getLong(PREF_LAST_CRASH_SEEN, 0);
        File crash = CrashReporter.latestSince(app.paths().crashDir(), seen);
        if (crash == null) return;
        getPreferences(MODE_PRIVATE).edit().putLong(PREF_LAST_CRASH_SEEN, crash.lastModified()).apply();
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.crash_title)
                .setMessage(getString(R.string.crash_body, crash.getName()))
                .setPositiveButton(R.string.view_log, (d, w) -> startActivity(
                        new Intent(this, DiagnosticsActivity.class).putExtra(DiagnosticsActivity.EXTRA_FILE, crash.getAbsolutePath())))
                .setNegativeButton(R.string.close, null)
                .show();
    }

    // ---- Motion -------------------------------------------------------------------------

    private void animateIn() {
        int[] ids = {R.id.playCard, R.id.statusCard, R.id.newsCard};
        View[] cards = new View[ids.length];
        for (int k = 0; k < ids.length; k++) {
            cards[k] = findViewById(ids[k]);
            cards[k].setAlpha(0f);
            cards[k].setTranslationY(24f * getResources().getDisplayMetrics().density);
        }
        // The panel's first frame inflates and lays out everything; start on the next one so no part is skipped.
        Sidebar.afterFirstFrame(cards[0], () -> {
            for (int k = 0; k < cards.length; k++) {
                cards[k].animate().alpha(1f).translationY(0f).setStartDelay(80L * k).setDuration(420)
                        .setInterpolator(new DecelerateInterpolator(2f)).withLayer().start();
            }
        });
    }

    private void startGlow() {
        if (glowPulse != null) glowPulse.cancel();
        glowPulse = ValueAnimator.ofFloat(0.25f, 0.8f);
        glowPulse.setDuration(1600);
        glowPulse.setRepeatMode(ValueAnimator.REVERSE);
        glowPulse.setRepeatCount(ValueAnimator.INFINITE);
        glowPulse.addUpdateListener(a -> playGlow.setAlpha(playButton.isEnabled() && !gameRunning
                ? (float) a.getAnimatedValue() : 0f));
        glowPulse.start();
    }
}

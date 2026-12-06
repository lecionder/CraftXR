package dev.craftxr.launcher;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import dev.craftxr.core.Log;
import dev.craftxr.core.download.DownloadException;
import dev.craftxr.core.download.DownloadTask;
import dev.craftxr.minecraft.Instance;
import dev.craftxr.minecraft.SupportedVersions;
import dev.craftxr.minecraft.content.ContentFile;
import dev.craftxr.minecraft.content.ContentInstaller;
import dev.craftxr.minecraft.content.ContentProject;
import dev.craftxr.minecraft.content.ContentSource;
import dev.craftxr.minecraft.content.ContentType;
import dev.craftxr.minecraft.content.CurseForgeContent;
import dev.craftxr.minecraft.content.ContentUpdates;
import dev.craftxr.minecraft.content.InstalledContent;
import dev.craftxr.minecraft.content.ModrinthContent;
import dev.craftxr.minecraft.content.Modpacks;
import dev.craftxr.minecraft.install.InstallPlanner;

/**
 * Content browser: finds Fabric mods, modpacks and resource packs on Modrinth and CurseForge for the selected
 * instance and installs them through the app's download coordinator. Modpacks become a new instance.
 */
final class ModsScreen {
    private static final String TAG = "Content";
    private static final int PAGE = 20;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final IconLoader icons = new IconLoader();
    private final Adapter adapter = new Adapter();

    private final Activity a;
    private final View root;
    /** A modpack became the selected instance: the launcher goes home and refreshes. */
    private final Runnable onModpackReady;
    private final CraftXRApp app;
    private Instance instance;
    private ContentSource modrinth, curseForge, source;
    private ContentType type = ContentType.MOD;
    private boolean showInstalled;
    private EditText searchField;
    private TextView status;
    private int offset;
    private boolean loading, endReached;
    private int generation; // ignores results of superseded searches

    ModsScreen(Activity a, View root, Runnable onModpackReady) {
        this.a = a;
        this.root = root;
        this.onModpackReady = onModpackReady;
        app = CraftXRApp.get();
        modrinth = new ModrinthContent(app.http());
        curseForge = new CurseForgeContent(app.http(), BuildConfig.CURSEFORGE_API_KEY);
        source = modrinth;

        status = findViewById(R.id.status);
        searchField = findViewById(R.id.searchField);
        RecyclerView list = findViewById(R.id.results);
        LinearLayoutManager lm = new LinearLayoutManager(a);
        list.setLayoutManager(lm);
        list.setAdapter(adapter);
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (!showInstalled && !loading && !endReached && lm.findLastVisibleItemPosition() >= adapter.getItemCount() - 4) {
                    search(false);
                }
            }
        });

        findViewById(R.id.searchButton).setOnClickListener(v -> search(true));
        searchField.setOnEditorActionListener((v, actionId, ev) -> {
            boolean enter = ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER && ev.getAction() == KeyEvent.ACTION_DOWN;
            if (actionId == EditorInfo.IME_ACTION_SEARCH || enter) {
                search(true);
                return true;
            }
            return false;
        });

        MaterialButtonToggleGroup sources = findViewById(R.id.sourceGroup);
        if (!curseForge.available()) findViewById(R.id.sourceCurseForge).setAlpha(0.5f);
        sources.addOnButtonCheckedListener((g, id, checked) -> {
            if (!checked) return;
            if (id == R.id.sourceCurseForge && !curseForge.available()) {
                g.check(R.id.sourceModrinth);
                new MaterialAlertDialogBuilder(a)
                        .setTitle("CurseForge needs an API key")
                        .setMessage("CurseForge only lets apps use its API with a key. This build has none, so only"
                                + " Modrinth is available. Developers: get a key at console.curseforge.com and set"
                                + " craftxr.curseforgeApiKey in android/secrets.properties.")
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
                return;
            }
            source = id == R.id.sourceCurseForge ? curseForge : modrinth;
            search(true);
        });
        ((MaterialButtonToggleGroup) findViewById(R.id.typeGroup)).addOnButtonCheckedListener((g, id, checked) -> {
            if (!checked) return;
            showInstalled = id == R.id.typeInstalled;
            type = id == R.id.typeModpacks ? ContentType.MODPACK
                    : id == R.id.typeResourcePacks ? ContentType.RESOURCE_PACK : ContentType.MOD;
            search(true);
        });
    }

    /** Shows the browser for {@code i}; a different instance than last time starts a fresh search. */
    void open(Instance i) {
        boolean changed = instance == null || !instance.id.equals(i.id);
        instance = i;
        ((TextView) findViewById(R.id.instanceLabel)).setText(String.format(Locale.US, "Adds to %s · Minecraft %s · Fabric",
                instance.name, instance.minecraftVersion));
        if (changed || adapter.getItemCount() == 0) search(true);
    }

    /** Mods tab of the browser, searching for {@code query} (e.g. a missing dependency). */
    void searchFor(String query) {
        ((MaterialButtonToggleGroup) findViewById(R.id.typeGroup)).check(R.id.typeMods);
        searchField.setText(query);
        search(true);
    }

    void destroy() {
        io.shutdownNow();
        icons.shutdown();
    }

    private <T extends View> T findViewById(int id) {
        return root.findViewById(id);
    }

    private File instanceDir() {
        return app.instances().dirOf(instance);
    }

    private static List<String> supportedVersions() {
        List<String> out = new ArrayList<>();
        for (SupportedVersions.Supported s : SupportedVersions.all()) out.add(s.id);
        return out;
    }

    // ---- Search / installed list ------------------------------------------------------------

    private void search(boolean fresh) {
        if (fresh) {
            generation++;
            offset = 0;
            endReached = false;
            adapter.clear();
        }
        if (showInstalled) {
            showInstalledList();
            return;
        }
        findViewById(R.id.updatesButton).setVisibility(View.GONE);
        int gen = generation;
        loading = true;
        status.setText(fresh ? "Searching " + source.displayName() + "…" : "Loading more…");
        String query = searchField.getText().toString();
        ContentSource src = source;
        ContentType t = type;
        int from = offset;
        io.execute(() -> {
            try {
                List<ContentProject> hits = src.search(t, query, instance.minecraftVersion, supportedVersions(), from, PAGE);
                main.post(() -> {
                    if (gen != generation) return;
                    loading = false;
                    offset += hits.size();
                    if (hits.size() < PAGE) endReached = true;
                    adapter.addProjects(hits);
                    status.setText(adapter.getItemCount() == 0 ? "Nothing found for Minecraft " + instance.minecraftVersion + "."
                            : t == ContentType.MODPACK ? "Modpacks create a new instance (Fabric, supported Minecraft versions)."
                            : adapter.getItemCount() + " results · " + src.displayName());
                });
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "Search failed", e);
                main.post(() -> {
                    if (gen != generation) return;
                    loading = false;
                    status.setText("Search failed: " + e.getMessage());
                });
            }
        });
    }

    private void showInstalledList() {
        showInstalledList(true);
    }

    private void showInstalledList(boolean lookUpIcons) {
        InstalledContent c = InstalledContent.read(instanceDir());
        if (lookUpIcons) {
            int gen = generation;
            List<ContentSource> sources = new ArrayList<>();
            sources.add(modrinth);
            sources.add(curseForge);
            io.execute(() -> {
                if (InstalledContent.fillIcons(instanceDir(), sources)) {
                    main.post(() -> {
                        if (gen == generation && showInstalled) showInstalledList(false);
                    });
                }
            });
        }
        View updates = findViewById(R.id.updatesButton);
        updates.setVisibility(c.entries.isEmpty() ? View.GONE : View.VISIBLE);
        updates.setOnClickListener(v -> checkUpdates());
        adapter.setInstalled(c.entries);
        String pack = c.modpack != null ? "From modpack " + c.modpack.title + " " + nz(c.modpack.versionName) + " · " : "";
        status.setText(pack + (c.entries.isEmpty() ? "Nothing added through the browser yet."
                : c.entries.size() + " added · CraftXR's own Vivecraft/Sodium are managed separately"));
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    // ---- Install ------------------------------------------------------------------------------

    private Set<String> managedProjects() {
        Set<String> out = new HashSet<>(InstallPlanner.modsFor(true));
        InstallPlanner.InstanceMarker m = InstallPlanner.readMarker(app.paths(), instance);
        if (m != null && m.managedProjects != null) out.addAll(m.managedProjects);
        return out;
    }

    private boolean ensureIdle() {
        if (app.downloads().isBusy()) {
            snack("Another download is running. Try again when it is done.");
            return false;
        }
        return true;
    }

    private void install(ContentProject p) {
        if (!ensureIdle()) return;
        if (p.type == ContentType.MODPACK) {
            prepareModpack(p);
            return;
        }
        ContentSource src = sourceOf(p);
        status.setText("Resolving " + p.title + "…");
        io.execute(() -> {
            try {
                ContentInstaller.Plan plan = ContentInstaller.planAdd(src, p, instanceDir(), instance.minecraftVersion, managedProjects());
                main.post(() -> startAdd(p, plan));
            } catch (IOException | RuntimeException e) {
                main.post(() -> ErrorDialogs.show(a, e, null));
            }
        });
    }

    private void startAdd(ContentProject p, ContentInstaller.Plan plan) {
        if (plan.tasks.isEmpty()) {
            websiteOnly(p, plan.unavailable);
            status.setText("");
            return;
        }
        int deps = plan.tasks.size() - 1;
        try {
            app.downloads().start(p.title + (deps > 0 ? " + " + deps + " required" : ""), plan.tasks, () -> io.execute(() -> {
                try {
                    ContentInstaller.commit(instanceDir(), plan);
                    main.post(() -> {
                        app.downloads().dismiss();
                        String extra = plan.unavailable.isEmpty() ? "" : " (not downloadable here: " + String.join(", ", plan.unavailable) + ")";
                        snack(p.title + " installed" + extra);
                        status.setText("");
                        adapter.refreshInstalledState();
                    });
                } catch (IOException e) {
                    main.post(() -> ErrorDialogs.show(a, e, null));
                }
            }));
            status.setText("Downloading " + p.title + "…");
        } catch (DownloadException | IllegalStateException e) {
            ErrorDialogs.show(a, e, null);
        }
    }

    // ---- Updates ------------------------------------------------------------------------------

    private void checkUpdates() {
        if (!ensureIdle()) return;
        findViewById(R.id.updatesButton).setEnabled(false);
        status.setText("Checking for updates…");
        List<ContentSource> sources = new ArrayList<>();
        sources.add(modrinth);
        sources.add(curseForge);
        io.execute(() -> {
            ContentInstaller.Plan plan = ContentUpdates.plan(sources, instanceDir(), instance.minecraftVersion);
            main.post(() -> {
                findViewById(R.id.updatesButton).setEnabled(true);
                showInstalledList();
                if (plan.tasks.isEmpty()) {
                    status.setText(plan.unavailable.isEmpty() ? "Everything is up to date."
                            : "Up to date, except: " + String.join(", ", plan.unavailable) + " (could not check or download here)");
                    return;
                }
                StringBuilder names = new StringBuilder();
                for (InstalledContent.Entry e : plan.entries) names.append("• ").append(e.title).append('\n');
                new MaterialAlertDialogBuilder(a)
                        .setTitle(plan.entries.size() == 1 ? "1 update available" : plan.entries.size() + " updates available")
                        .setMessage(names + (plan.knownBytes > 0 ? "\n" + Format.bytes(plan.knownBytes) : "")
                                + (plan.unavailable.isEmpty() ? "" : "\nNot updatable here: " + String.join(", ", plan.unavailable)))
                        .setPositiveButton("Update all", (d, w) -> startUpdate(plan))
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            });
        });
    }

    private void startUpdate(ContentInstaller.Plan plan) {
        if (!ensureIdle()) return;
        try {
            app.downloads().start("Updating " + plan.tasks.size() + (plan.tasks.size() == 1 ? " item" : " items"), plan.tasks,
                    () -> io.execute(() -> {
                        try {
                            ContentInstaller.commit(instanceDir(), plan);
                            main.post(() -> {
                                app.downloads().dismiss();
                                snack(plan.entries.size() == 1 ? "1 item updated" : plan.entries.size() + " items updated");
                                if (showInstalled) showInstalledList();
                            });
                        } catch (IOException e) {
                            main.post(() -> ErrorDialogs.show(a, e, null));
                        }
                    }));
            status.setText("Updating…");
        } catch (DownloadException | IllegalStateException e) {
            ErrorDialogs.show(a, e, null);
        }
    }

    private void websiteOnly(ContentProject p, List<String> what) {
        new MaterialAlertDialogBuilder(a)
                .setTitle(p.title + " can't be downloaded here")
                .setMessage("The author only allows downloads from the website"
                        + (p.pageUrl != null ? " (" + p.pageUrl + ")" : "") + ". CraftXR respects that and does not fetch it"
                        + " another way." + (what.isEmpty() ? "" : "\n\nAffected: " + String.join(", ", what)))
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void remove(InstalledContent.Entry e) {
        new MaterialAlertDialogBuilder(a)
                .setTitle("Remove " + e.title + "?")
                .setMessage("Deletes its file from " + instance.name + ". Other mods that need it may stop working.")
                .setPositiveButton(R.string.remove, (d, w) -> io.execute(() -> {
                    try {
                        InstalledContent c = InstalledContent.read(instanceDir());
                        c.remove(instanceDir(), e.source, e.projectId);
                        c.write(instanceDir());
                        main.post(this::showInstalledList);
                    } catch (IOException ex) {
                        main.post(() -> ErrorDialogs.show(a, ex, null));
                    }
                }))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private ContentSource sourceOf(ContentProject p) {
        return CurseForgeContent.ID.equals(p.source) ? curseForge : modrinth;
    }

    // ---- Modpacks -----------------------------------------------------------------------------

    private void prepareModpack(ContentProject p) {
        ContentSource src = sourceOf(p);
        status.setText("Checking " + p.title + "…");
        io.execute(() -> {
            try {
                ContentFile f = src.latestFile(p.id, ContentType.MODPACK, instance.minecraftVersion, supportedVersions());
                main.post(() -> {
                    status.setText("");
                    if (f == null) {
                        snack(p.title + " has no Fabric version for a Minecraft version CraftXR supports");
                        return;
                    }
                    if (f.url == null) {
                        websiteOnly(p, Collections.<String>emptyList());
                        return;
                    }
                    String mc = null;
                    for (String v : f.gameVersions) if (SupportedVersions.find(v) != null) mc = v;
                    new MaterialAlertDialogBuilder(a)
                            .setTitle("Install modpack " + p.title + "?")
                            .setMessage("Creates a new instance \"" + instanceName(p.title) + "\" (Minecraft " + (mc != null ? mc : "?")
                                    + ", version " + nz(f.versionName) + "). CraftXR adds Vivecraft for VR unless the pack has it."
                                    + " Large packs can be slow on the headset.")
                            .setPositiveButton(R.string.install, (d, w) -> downloadModpack(p, f))
                            .setNegativeButton(android.R.string.cancel, null)
                            .show();
                });
            } catch (IOException | RuntimeException e) {
                main.post(() -> ErrorDialogs.show(a, e, null));
            }
        });
    }

    private String instanceName(String title) {
        String base = title.trim();
        if (base.length() > 28) base = base.substring(0, 28).trim();
        String name = base;
        for (int i = 2; i < 100; i++) {
            try {
                app.instances().validateName(name, null);
                return name;
            } catch (IllegalArgumentException e) {
                name = base + " " + i;
            }
        }
        return base + " " + System.currentTimeMillis() % 1000;
    }

    private void downloadModpack(ContentProject p, ContentFile f) {
        if (!ensureIdle()) return;
        if (!dev.craftxr.minecraft.content.ContentPaths.isPlainFileName(f.fileName)) {
            snack("Unexpected modpack file name");
            return;
        }
        File archive = new File(app.paths().cacheFile("modpacks"), f.fileName);
        List<DownloadTask> tasks = Collections.singletonList(new DownloadTask(f.url, archive, f.sha1, f.size, p.title));
        try {
            app.downloads().start("Modpack " + p.title, tasks, () -> io.execute(() -> createFromModpack(p, f, archive)));
            status.setText("Downloading " + p.title + "…");
        } catch (DownloadException | IllegalStateException e) {
            ErrorDialogs.show(a, e, null);
        }
    }

    /** IO thread: read the pack, create the instance, then download its files. */
    private void createFromModpack(ContentProject p, ContentFile f, File archive) {
        try {
            Modpacks.Pack pack = Modpacks.read(archive);
            if (!"fabric".equals(pack.loader)) {
                throw new IOException(p.title + " uses " + (pack.loader == null ? "no mod loader" : pack.loader)
                        + "; CraftXR runs Fabric packs only (Vivecraft for VR is a Fabric mod here)");
            }
            if (SupportedVersions.find(pack.minecraftVersion) == null) {
                throw new IOException(p.title + " is for Minecraft " + pack.minecraftVersion + ", which CraftXR does not support yet");
            }
            Instance inst = app.instances().create(instanceName(p.title), pack.minecraftVersion, null);
            File dir = app.instances().dirOf(inst);
            InstalledContent c = InstalledContent.read(dir);
            c.modpack = new InstalledContent.Modpack();
            c.modpack.source = p.source;
            c.modpack.projectId = p.id;
            c.modpack.versionId = f.versionId;
            c.modpack.title = p.title;
            c.modpack.versionName = f.versionName;
            c.modpack.modrinthProjects = ContentInstaller.modrinthProjectsOf(pack);
            c.write(dir);
            ContentInstaller.Plan plan = ContentInstaller.planModpackFiles(pack, dir, curseForge);
            Log.i(TAG, "Modpack " + p.title + " -> instance " + inst.id + ": " + plan.tasks.size() + " files, "
                    + plan.unavailable.size() + " unavailable");
            main.post(() -> {
                app.downloads().dismiss();
                try {
                    app.downloads().start("Modpack " + p.title + " files", plan.tasks, () -> io.execute(() -> finishModpack(p, pack, archive, inst, plan)));
                    status.setText("Downloading " + plan.tasks.size() + " files of " + p.title + "…");
                } catch (DownloadException | IllegalStateException e) {
                    ErrorDialogs.show(a, e, null);
                }
            });
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Modpack install failed", e);
            main.post(() -> ErrorDialogs.show(a, e, null));
        }
    }

    private void finishModpack(ContentProject p, Modpacks.Pack pack, File archive, Instance inst, ContentInstaller.Plan plan) {
        try {
            int n = Modpacks.extractOverrides(archive, pack, app.instances().dirOf(inst));
            //noinspection ResultOfMethodCallIgnored
            archive.delete();
            Log.i(TAG, "Modpack " + p.title + ": " + n + " override files");
            app.config().selectedInstanceId = inst.id;
            app.saveConfig();
            main.post(() -> {
                app.downloads().dismiss();
                String missing = plan.unavailable.isEmpty() ? "" : "\n\n" + plan.unavailable.size()
                        + " files could not be downloaded here (author allows website downloads only): "
                        + String.join(", ", plan.unavailable.subList(0, Math.min(5, plan.unavailable.size())));
                new MaterialAlertDialogBuilder(a)
                        .setTitle(p.title + " is ready")
                        .setMessage("New instance \"" + inst.name + "\" is selected. Press PLAY to install Minecraft "
                                + inst.minecraftVersion + ", Fabric and Vivecraft and start it." + missing)
                        .setPositiveButton(android.R.string.ok, (d, w) -> onModpackReady.run())
                        .show();
            });
        } catch (IOException | RuntimeException e) {
            main.post(() -> ErrorDialogs.show(a, e, null));
        }
    }

    private void snack(String text) {
        Snackbar.make(root, text, Snackbar.LENGTH_LONG).show();
    }

    // ---- List -----------------------------------------------------------------------------------

    private final class Adapter extends RecyclerView.Adapter<Adapter.H> {
        private final List<ContentProject> projects = new ArrayList<>();
        private final List<InstalledContent.Entry> installed = new ArrayList<>();
        private boolean installedMode;
        private InstalledContent cached;

        void clear() {
            projects.clear();
            installed.clear();
            cached = null;
            notifyDataSetChanged();
        }

        void addProjects(List<ContentProject> more) {
            installedMode = false;
            int start = projects.size();
            projects.addAll(more);
            notifyItemRangeInserted(start, more.size());
        }

        void setInstalled(List<InstalledContent.Entry> entries) {
            installedMode = true;
            projects.clear();
            installed.clear();
            installed.addAll(entries);
            notifyDataSetChanged();
        }

        /** After an install: re-read what the instance has. */
        void refreshInstalledState() {
            cached = null;
            notifyDataSetChanged();
        }

        private boolean isInstalled(ContentProject p) {
            if (cached == null) cached = InstalledContent.read(instanceDir());
            return cached.find(p.source, p.id) != null;
        }

        @NonNull
        @Override
        public H onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new H(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_content, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull H h, int pos) {
            if (installedMode) {
                InstalledContent.Entry e = installed.get(pos);
                h.title.setText(e.title);
                h.meta.setText((CurseForgeContent.ID.equals(e.source) ? "CurseForge" : "Modrinth") + " · "
                        + (e.type == null ? "" : e.type.label) + (e.dependency ? " · required by another mod" : ""));
                h.description.setText(e.files.isEmpty() ? "" : String.join(", ", e.files));
                icons.load(e.iconUrl, h.icon);
                h.action.setText(R.string.remove);
                h.action.setEnabled(true);
                h.action.setOnClickListener(v -> remove(e));
                return;
            }
            ContentProject p = projects.get(pos);
            h.title.setText(p.title);
            h.meta.setText((p.author != null ? "by " + p.author + " · " : "") + Format.count(p.downloads) + " downloads");
            h.description.setText(p.description);
            icons.load(p.iconUrl, h.icon);
            boolean have = p.type != ContentType.MODPACK && isInstalled(p);
            h.action.setText(have ? R.string.installed : R.string.install);
            h.action.setEnabled(!have);
            h.action.setOnClickListener(v -> install(p));
        }

        @Override
        public int getItemCount() {
            return installedMode ? installed.size() : projects.size();
        }

        final class H extends RecyclerView.ViewHolder {
            final ImageView icon;
            final TextView title, meta, description;
            final MaterialButton action;

            H(View v) {
                super(v);
                icon = v.findViewById(R.id.icon);
                title = v.findViewById(R.id.title);
                meta = v.findViewById(R.id.meta);
                description = v.findViewById(R.id.description);
                action = v.findViewById(R.id.action);
            }
        }
    }
}

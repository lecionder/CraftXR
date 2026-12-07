package dev.craftxr.launcher;

import dev.craftxr.launcher.ui.Motion;
import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;


import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import dev.craftxr.core.Log;
import dev.craftxr.minecraft.Instance;
import dev.craftxr.minecraft.servers.ServerList;
import dev.craftxr.minecraft.servers.PingHistory;
import dev.craftxr.minecraft.servers.ServerPing;
import dev.craftxr.launcher.ui.CxPingChart;
import dev.craftxr.launcher.ui.CxDialog;
import dev.craftxr.launcher.ui.CxToast;
import dev.craftxr.launcher.ui.CxMenu;
import dev.craftxr.launcher.ui.CxTextField;

/**
 * My Worlds → Servers: the instance's multiplayer list (Minecraft's servers.dat) with live status from a Server List
 * Ping, add / edit / remove, and tap to join through Quick Play.
 */
final class ServersPane {
    private static final String TAG = "Servers";
    private static final int PING_TIMEOUT_MS = 4000;

    interface Host {
        boolean gameRunning();

        void join(String address);
    }

    private final Activity a;
    private final View pane;
    private final Executor disk;
    private final Host host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService pings = Executors.newFixedThreadPool(4);
    private Instance instance;
    private List<ServerList.Server> servers = new ArrayList<>();
    private int gen;
    /** Ping history of {@link #instance}; touched only on {@link #disk}. */
    private PingHistory history;
    private File historyDir;
    private final java.util.Map<String, ServerPing.Status> last = new java.util.HashMap<>();
    private final java.util.Map<String, Bitmap> icons = new java.util.HashMap<>();

    ServersPane(Activity a, View pane, Executor disk, Host host) {
        this.a = a;
        this.pane = pane;
        this.disk = disk;
        this.host = host;
        pane.findViewById(R.id.addServerButton).setOnClickListener(v -> edit(null));
    }

    void destroy() {
        pings.shutdownNow();
    }

    void showIfChanged(Instance i) {
        String now = i == null ? null : i.id, before = instance == null ? null : instance.id;
        if (now == null ? before != null : !now.equals(before)) show(i);
    }

    /** Reads the list of {@code i} and pings every server. */
    void show(Instance i) {
        instance = i;
        int g = ++gen;
        if (i == null) {
            render(new ArrayList<>(), g);
            return;
        }
        File dir = CraftXRApp.get().instances().dirOf(i);
        disk.execute(() -> {
            List<ServerList.Server> list;
            try {
                list = ServerList.read(dir);
            } catch (IOException e) {
                Log.w(TAG, "servers.dat unreadable", e);
                list = new ArrayList<>();
            }
            historyDir = dir;
            history = PingHistory.read(dir);
            List<String> addresses = new ArrayList<>();
            for (ServerList.Server s : list) addresses.add(s.address);
            history.retain(addresses);
            List<ServerList.Server> result = list;
            main.post(() -> {
                if (g == gen && !a.isDestroyed()) render(result, g);
            });
        });
    }

    private void render(List<ServerList.Server> list, int g) {
        servers = list;
        LinearLayout box = pane.findViewById(R.id.serversList);
        box.removeAllViews();
        LayoutInflater inflater = a.getLayoutInflater();
        int k = 0;
        for (ServerList.Server s : list) {
            View row = inflater.inflate(R.layout.item_server, box, false);
            ((TextView) row.findViewById(R.id.serverName)).setText(s.name);
            ((TextView) row.findViewById(R.id.serverMotd)).setText(s.address);
            TextView ping = row.findViewById(R.id.serverPing);
            ping.setText(R.string.server_pinging);
            ImageView icon = row.findViewById(R.id.serverIcon);
            Bitmap cached = decode(s.iconBase64);
            if (cached != null) icon.setImageBitmap(cached);
            else icon.setImageResource(R.drawable.ic_nav_worlds);
            row.setOnClickListener(v -> card(s));
            row.setOnLongClickListener(v -> {
                menu(s, v);
                return true;
            });
            box.addView(row);
            Motion.enter(row, k++);
            pingInto(s, row, g);
        }
        pane.findViewById(R.id.serversEmpty).setVisibility(list.isEmpty() && instance != null ? View.VISIBLE : View.GONE);
    }

    private void pingInto(ServerList.Server s, View row, int g) {
        ServerList.HostPort hp;
        try {
            hp = ServerList.parse(s.address);
        } catch (IllegalArgumentException e) {
            showOffline(row);
            return;
        }
        pings.execute(() -> {
            ServerPing.Status st;
            try {
                st = ServerPing.ping(hp, PING_TIMEOUT_MS);
            } catch (IOException | RuntimeException e) {
                st = null;
            }
            ServerPing.Status result = st;
            Bitmap icon = st != null ? decode(st.faviconBase64) : null;
            record(s.address, result);
            main.post(() -> {
                if (g != gen || a.isDestroyed()) return;
                last.put(s.address, result);
                if (icon != null) icons.put(s.address, icon);
                if (result == null) {
                    showOffline(row);
                    return;
                }
                if (!result.motd.isEmpty()) ((TextView) row.findViewById(R.id.serverMotd)).setText(result.motd);
                ((TextView) row.findViewById(R.id.serverPlayers)).setText(a.getString(R.string.server_players, result.online, result.max));
                TextView ping = row.findViewById(R.id.serverPing);
                if (result.pingMs > 0) {
                    ping.setText(a.getString(R.string.server_ping_ms, (int) result.pingMs));
                    ping.setTextColor(ContextCompat.getColor(a, result.pingMs < 120 ? R.color.cx_ok
                            : result.pingMs < 300 ? R.color.cx_warn : R.color.cx_error));
                } else {
                    ping.setText("");
                }
                if (icon != null) ((ImageView) row.findViewById(R.id.serverIcon)).setImageBitmap(icon);
            });
        });
    }

    /** Disk thread: adds the result to the history file. */
    private void record(String address, ServerPing.Status st) {
        long now = System.currentTimeMillis();
        disk.execute(() -> {
            if (history == null || historyDir == null) return;
            history.record(address, st, now);
            try {
                history.write(historyDir);
            } catch (IOException e) {
                Log.w(TAG, "Ping history not saved", e);
            }
        });
    }

    /** The status card: live status, latency/players chart, reachability; Join or Refresh from here. */
    private void card(ServerList.Server s) {
        View v = a.getLayoutInflater().inflate(R.layout.dialog_server, null);
        ((TextView) v.findViewById(R.id.cardAddress)).setText(s.address);
        Bitmap ic = icons.get(s.address);
        if (ic == null) ic = decode(s.iconBase64);
        if (ic != null) ((ImageView) v.findViewById(R.id.cardIcon)).setImageBitmap(ic);
        else ((ImageView) v.findViewById(R.id.cardIcon)).setImageResource(R.drawable.ic_nav_worlds);
        fillCard(v, s, last.get(s.address), last.containsKey(s.address));
        CxDialog d = new CxDialog.Builder(a)
                .setTitle(s.name)
                .setView(v)
                .setPositiveButton(R.string.server_join, (dd, w) -> {
                    if (host.gameRunning()) snack(a.getString(R.string.quick_play_running));
                    else host.join(s.address);
                })
                .setNeutralButton(R.string.server_refresh, null)
                .setNegativeButton(R.string.close, null)
                .show();
        // Refresh keeps the card open.
        d.getButton(CxDialog.BUTTON_NEUTRAL).setOnClickListener(b -> refreshCard(v, s, b));
        if (!last.containsKey(s.address)) refreshCard(v, s, d.getButton(CxDialog.BUTTON_NEUTRAL));
        Motion.enterChildren(v.findViewById(R.id.cardStats));
    }

    private void refreshCard(View v, ServerList.Server s, View button) {
        ServerList.HostPort hp;
        try {
            hp = ServerList.parse(s.address);
        } catch (IllegalArgumentException e) {
            fillCard(v, s, null, true);
            return;
        }
        button.setEnabled(false);
        ((TextView) v.findViewById(R.id.statPing)).setText(R.string.server_pinging);
        pings.execute(() -> {
            ServerPing.Status st;
            try {
                st = ServerPing.ping(hp, PING_TIMEOUT_MS);
            } catch (IOException | RuntimeException e) {
                st = null;
            }
            ServerPing.Status result = st;
            Bitmap icon = st != null ? decode(st.faviconBase64) : null;
            record(s.address, result);
            // Read the history after the record above (same single-thread executor).
            disk.execute(() -> main.post(() -> {
                if (a.isDestroyed()) return;
                last.put(s.address, result);
                if (icon != null) {
                    icons.put(s.address, icon);
                    ((ImageView) v.findViewById(R.id.cardIcon)).setImageBitmap(icon);
                }
                button.setEnabled(true);
                fillCard(v, s, result, true);
                Motion.pop(v.findViewById(R.id.statPing));
            }));
        });
    }

    private void fillCard(View v, ServerList.Server s, ServerPing.Status st, boolean known) {
        TextView motd = v.findViewById(R.id.cardMotd);
        TextView ping = v.findViewById(R.id.statPing);
        TextView players = v.findViewById(R.id.statPlayers);
        TextView version = v.findViewById(R.id.statVersion);
        TextView who = v.findViewById(R.id.cardPlayers);
        if (st == null) {
            motd.setText(known ? a.getString(R.string.server_offline) : "");
            ping.setText(known ? a.getString(R.string.server_offline) : a.getString(R.string.server_pinging));
            ping.setTextColor(ContextCompat.getColor(a, known ? R.color.cx_error : R.color.cx_text_dim));
            players.setText(a.getString(R.string.card_players, "–"));
            version.setText(a.getString(R.string.card_version, "–"));
            who.setVisibility(View.GONE);
        } else {
            motd.setText(st.motd.isEmpty() ? s.name : st.motd);
            ping.setText(a.getString(R.string.card_ping, st.pingMs > 0 ? a.getString(R.string.server_ping_ms, (int) st.pingMs) : "–"));
            ping.setTextColor(ContextCompat.getColor(a, st.pingMs < 0 ? R.color.cx_text_dim : st.pingMs < 120 ? R.color.cx_ok
                    : st.pingMs < 300 ? R.color.cx_warn : R.color.cx_error));
            players.setText(a.getString(R.string.card_players, st.online + " / " + st.max));
            version.setText(a.getString(R.string.card_version, st.versionName != null ? st.versionName : "?"));
            if (st.sample.isEmpty()) {
                who.setVisibility(View.GONE);
            } else {
                who.setVisibility(View.VISIBLE);
                who.setText(a.getString(R.string.card_who, String.join(", ", st.sample)));
            }
        }
        disk.execute(() -> {
            List<PingHistory.Sample> samples = history != null ? history.samples(s.address) : new ArrayList<>();
            main.post(() -> {
                PingHistory.Summary sum = PingHistory.summarize(samples);
                List<Integer> ms = new ArrayList<>(), on = new ArrayList<>();
                for (PingHistory.Sample x : samples) {
                    ms.add(x.ms);
                    on.add(x.online);
                }
                ((CxPingChart) v.findViewById(R.id.cardChart)).setData(ms, on);
                ((TextView) v.findViewById(R.id.statUptime)).setText(a.getString(R.string.card_uptime,
                        sum.samples == 0 ? "–" : sum.uptimePercent() + "%"));
                TextView hist = v.findViewById(R.id.cardHistory);
                hist.setText(sum.samples < 2 ? a.getString(R.string.card_history_new)
                        : a.getString(R.string.card_history, sum.samples,
                        android.text.format.DateUtils.getRelativeTimeSpanString(sum.since).toString(),
                        sum.medianMs >= 0 ? sum.medianMs + " ms" : "–", sum.peakPlayers));
            });
        });
    }

    private void showOffline(View row) {
        TextView ping = row.findViewById(R.id.serverPing);
        ping.setText(R.string.server_offline);
        ping.setTextColor(ContextCompat.getColor(a, R.color.cx_text_faint));
    }

    private static Bitmap decode(String base64) {
        if (base64 == null || base64.isEmpty() || base64.length() > 200_000) return null;
        try {
            byte[] png = Base64.decode(base64, Base64.DEFAULT);
            return BitmapFactory.decodeByteArray(png, 0, png.length);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void askJoin(ServerList.Server s) {
        if (host.gameRunning()) {
            snack(a.getString(R.string.quick_play_running));
            return;
        }
        String body = a.getString(R.string.server_join_body, s.address)
                + (CraftXRApp.get().accounts().current() == null ? "\n\n" + a.getString(R.string.server_join_signed_out) : "");
        new CxDialog.Builder(a)
                .setTitle(a.getString(R.string.server_join_title, s.name))
                .setMessage(body)
                .setPositiveButton(R.string.server_join, (d, w) -> host.join(s.address))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void menu(ServerList.Server s, View anchor) {
        CxMenu m = new CxMenu(a, anchor)
                .add(1, R.string.server_edit)
                .add(2, a.getText(R.string.remove), true);
        m.setOnItemClickListener(id -> {
            if (id == 1) edit(s);
            else confirmRemove(s);
        });
        m.show();
    }

    /** Add ({@code s} null) or edit a server. */
    private void edit(ServerList.Server s) {
        if (instance == null) return;
        if (host.gameRunning()) {
            snack(a.getString(R.string.server_game_running));
            return;
        }
        int pad = (int) (24 * a.getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 3, pad, 0);
        CxTextField nameField = CxTextField.create(a, a.getText(R.string.server_name));
        CxTextField addressField = CxTextField.create(a, a.getText(R.string.server_address));
        EditText name = nameField.getEditText();
        name.setSingleLine(true);
        EditText address = addressField.getEditText();
        address.setSingleLine(true);
        address.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        if (s != null) {
            name.setText(s.name);
            address.setText(s.address);
        }
        box.addView(nameField);
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        gap.topMargin = pad / 2;
        box.addView(addressField, gap);
        CxDialog dialog = new CxDialog.Builder(a)
                .setTitle(s == null ? R.string.server_add_title : R.string.server_edit_title)
                .setView(box)
                .setPositiveButton(R.string.save, null)
                .setNegativeButton(R.string.cancel, null)
                .show();
        // Validate before closing: a bad address keeps the dialog open.
        dialog.getButton(CxDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String addr = address.getText().toString().trim();
            try {
                ServerList.parse(addr);
            } catch (IllegalArgumentException e) {
                addressField.setError(a.getString(R.string.server_bad_address));
                return;
            }
            String n = name.getText().toString().trim();
            if (n.isEmpty()) n = addr;
            if (n.length() > 64) n = n.substring(0, 64);
            String finalName = n;
            dialog.dismiss();
            change(list -> {
                if (s == null) {
                    list.add(new ServerList.Server(finalName, addr));
                    return;
                }
                for (ServerList.Server x : list) {
                    if (x.address.equals(s.address) && x.name.equals(s.name)) {
                        x.name = finalName;
                        x.address = addr;
                        return;
                    }
                }
            });
        });
    }

    private void confirmRemove(ServerList.Server s) {
        if (host.gameRunning()) {
            snack(a.getString(R.string.server_game_running));
            return;
        }
        new CxDialog.Builder(a)
                .setTitle(a.getString(R.string.server_delete_title, s.name))
                .setDestructive(true)
                .setPositiveButton(R.string.remove, (d, w) -> change(list -> {
                    for (int k = 0; k < list.size(); k++) {
                        ServerList.Server x = list.get(k);
                        if (x.address.equals(s.address) && x.name.equals(s.name)) {
                            list.remove(k);
                            return;
                        }
                    }
                }))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private interface Change {
        void apply(List<ServerList.Server> list);
    }

    /** Re-reads servers.dat, applies the change and writes it back (the game may have edited it meanwhile). */
    private void change(Change c) {
        Instance i = instance;
        File dir = CraftXRApp.get().instances().dirOf(i);
        disk.execute(() -> {
            try {
                List<ServerList.Server> list = ServerList.read(dir);
                c.apply(list);
                ServerList.write(dir, list);
                main.post(() -> show(i));
            } catch (IOException e) {
                main.post(() -> ErrorDialogs.show(a, e, null));
            }
        });
    }

    private void snack(String text) {
        CxToast.make(pane, text, CxToast.LONG).show();
    }

    int count() {
        return servers.size();
    }
}

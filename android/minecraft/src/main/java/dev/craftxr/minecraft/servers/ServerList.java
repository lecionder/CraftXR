package dev.craftxr.minecraft.servers;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The instance's multiplayer server list: Minecraft's own servers.dat, so servers added here show up in the game's
 * Multiplayer screen and the other way round. Unknown fields (e.g. acceptTextures) are kept.
 */
public final class ServerList {
    public static final String FILE = "servers.dat";
    public static final int DEFAULT_PORT = 25565;
    private static final Pattern HOST = Pattern.compile("[A-Za-z0-9.-]{1,253}|\\[[0-9A-Fa-f:.]{2,45}\\]|[0-9A-Fa-f:]{2,45}");

    public static final class Server {
        public String name;
        public String address;     // "host", "host:port" or "[v6]:port", as Minecraft stores it
        public String iconBase64;  // PNG the game cached from the last ping; may be null
        final Nbt.Compound raw;

        public Server(String name, String address) {
            this(name, address, new Nbt.Compound());
        }

        Server(String name, String address, Nbt.Compound raw) {
            this.name = name;
            this.address = address;
            this.raw = raw;
        }
    }

    /** Host and port of an address; the port defaults to 25565. */
    public static final class HostPort {
        public final String host;
        public final int port;

        HostPort(String host, int port) {
            this.host = host;
            this.port = port;
        }

        @Override
        public String toString() {
            return (host.contains(":") ? "[" + host + "]" : host) + ":" + port;
        }
    }

    private ServerList() {}

    public static List<Server> read(File gameDir) throws IOException {
        File f = new File(gameDir, FILE);
        List<Server> out = new ArrayList<>();
        if (!f.isFile()) return out;
        Nbt.Compound root;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f)))) {
            root = Nbt.readRoot(in);
        }
        Nbt.ListTag list = root.getList("servers");
        if (list == null || list.elementType != Nbt.COMPOUND) return out;
        for (Object o : list.items) {
            Nbt.Compound c = (Nbt.Compound) o;
            String ip = c.getString("ip");
            if (ip == null) continue;
            Server s = new Server(c.getString("name") != null ? c.getString("name") : ip, ip, c);
            s.iconBase64 = c.getString("icon");
            out.add(s);
        }
        return out;
    }

    /** Writes the list (atomically, via a temporary file). */
    public static void write(File gameDir, List<Server> servers) throws IOException {
        Nbt.ListTag list = new Nbt.ListTag(Nbt.COMPOUND);
        for (Server s : servers) {
            s.raw.putString("name", s.name);
            s.raw.putString("ip", s.address);
            s.raw.putString("icon", s.iconBase64);
            list.items.add(s.raw);
        }
        Nbt.Compound root = new Nbt.Compound();
        root.tags.put("servers", new Nbt.Tag(Nbt.LIST, list));
        if (!gameDir.isDirectory() && !gameDir.mkdirs()) throw new IOException("Cannot create " + gameDir);
        File tmp = new File(gameDir, FILE + ".tmp");
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))) {
            Nbt.writeRoot(out, root);
        }
        Files.move(tmp.toPath(), new File(gameDir, FILE).toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    /** Parses and checks an address typed by the player; throws IllegalArgumentException if it is not usable. */
    public static HostPort parse(String address) {
        String a = address == null ? "" : address.trim();
        if (a.isEmpty() || a.length() > 260) throw new IllegalArgumentException("Empty or too long address");
        String host = a;
        int port = DEFAULT_PORT;
        if (a.startsWith("[")) {
            int close = a.indexOf(']');
            if (close < 0) throw new IllegalArgumentException("Bad IPv6 address");
            host = a.substring(1, close);
            String rest = a.substring(close + 1);
            if (!rest.isEmpty()) {
                if (!rest.startsWith(":")) throw new IllegalArgumentException("Bad address");
                port = port(rest.substring(1));
            }
        } else if (a.indexOf(':') >= 0 && a.indexOf(':') == a.lastIndexOf(':')) {
            host = a.substring(0, a.indexOf(':'));
            port = port(a.substring(a.indexOf(':') + 1));
        }
        if (!HOST.matcher(host).matches() || host.startsWith("-") || host.startsWith(".")) {
            throw new IllegalArgumentException("Bad host name");
        }
        return new HostPort(host.toLowerCase(Locale.ROOT), port);
    }

    private static int port(String s) {
        try {
            int p = Integer.parseInt(s);
            if (p < 1 || p > 65535) throw new IllegalArgumentException("Bad port");
            return p;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Bad port");
        }
    }
}

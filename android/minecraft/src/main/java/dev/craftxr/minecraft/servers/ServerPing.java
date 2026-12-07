package dev.craftxr.minecraft.servers;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Minecraft's Server List Ping (the same status query as the game's Multiplayer screen): version, players, MOTD,
 * icon and round-trip time. Read-only; no login, no account needed.
 */
public final class ServerPing {
    /** Protocol number sent in the handshake; servers answer status queries for any version. */
    public static final int PROTOCOL_1_21_1 = 767;
    private static final int MAX_PACKET = 1 << 21;

    private ServerPing() {}

    public static final class Status {
        public String versionName;
        public int protocol;
        public int online, max;
        public String motd = "";
        public String faviconBase64; // PNG without the "data:" prefix; null if none
        public long pingMs = -1;
        /** Names the server chose to show (players.sample); often empty or hidden. */
        public final java.util.List<String> sample = new java.util.ArrayList<>();
    }

    public static Status ping(ServerList.HostPort hp, int timeoutMs) throws IOException {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(hp.host, hp.port), timeoutMs);
            s.setSoTimeout(timeoutMs);
            DataOutputStream out = new DataOutputStream(s.getOutputStream());
            DataInputStream in = new DataInputStream(s.getInputStream());

            ByteArrayOutputStream hs = new ByteArrayOutputStream();
            writeVarInt(hs, 0x00);
            writeVarInt(hs, PROTOCOL_1_21_1);
            writeString(hs, hp.host);
            hs.write((hp.port >> 8) & 0xFF);
            hs.write(hp.port & 0xFF);
            writeVarInt(hs, 1); // next state: status
            sendPacket(out, hs.toByteArray());
            sendPacket(out, new byte[]{0x00}); // status request

            byte[] resp = readPacket(in);
            DataInputStream r = new DataInputStream(new java.io.ByteArrayInputStream(resp));
            if (readVarInt(r) != 0x00) throw new IOException("Unexpected status packet");
            Status st = parseStatus(readString(r));

            long t0 = System.nanoTime();
            ByteArrayOutputStream ping = new ByteArrayOutputStream();
            writeVarInt(ping, 0x01);
            new DataOutputStream(ping).writeLong(t0);
            sendPacket(out, ping.toByteArray());
            try {
                readPacket(in);
                st.pingMs = Math.max(1, (System.nanoTime() - t0) / 1_000_000);
            } catch (IOException e) {
                st.pingMs = -1; // some servers close right after the status; the status itself is still valid
            }
            return st;
        }
    }

    static Status parseStatus(String json) throws IOException {
        JsonObject o;
        try {
            o = JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IOException("Bad status JSON");
        }
        Status st = new Status();
        if (o.has("version") && o.get("version").isJsonObject()) {
            JsonObject v = o.getAsJsonObject("version");
            st.versionName = v.has("name") ? stripFormatting(v.get("name").getAsString()) : null;
            st.protocol = v.has("protocol") ? v.get("protocol").getAsInt() : 0;
        }
        if (o.has("players") && o.get("players").isJsonObject()) {
            JsonObject p = o.getAsJsonObject("players");
            st.online = p.has("online") ? p.get("online").getAsInt() : 0;
            st.max = p.has("max") ? p.get("max").getAsInt() : 0;
            if (p.has("sample") && p.get("sample").isJsonArray()) {
                for (JsonElement e : p.getAsJsonArray("sample")) {
                    if (!e.isJsonObject() || !e.getAsJsonObject().has("name")) continue;
                    String n = stripFormatting(e.getAsJsonObject().get("name").getAsString()).trim();
                    if (!n.isEmpty() && st.sample.size() < 12) st.sample.add(n);
                }
            }
        }
        if (o.has("description")) st.motd = stripFormatting(flatten(o.get("description"))).trim();
        if (o.has("favicon") && o.get("favicon").isJsonPrimitive()) {
            String f = o.get("favicon").getAsString();
            int comma = f.indexOf(',');
            if (f.startsWith("data:image/png;base64,") && comma > 0) st.faviconBase64 = f.substring(comma + 1).replace("\n", "");
        }
        return st;
    }

    /** Plain text of a chat component (string, {"text","extra"} or an array). */
    static String flatten(JsonElement e) {
        if (e == null || e.isJsonNull()) return "";
        if (e.isJsonPrimitive()) return e.getAsString();
        StringBuilder sb = new StringBuilder();
        if (e.isJsonArray()) {
            for (JsonElement x : (JsonArray) e) sb.append(flatten(x));
        } else if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            if (o.has("text")) sb.append(flatten(o.get("text")));
            if (o.has("translate") && !o.has("text")) sb.append(o.get("translate").getAsString());
            if (o.has("extra")) sb.append(flatten(o.get("extra")));
        }
        return sb.toString();
    }

    /** Removes legacy "§x" colour/format codes. */
    static String stripFormatting(String s) {
        return s == null ? "" : s.replaceAll("§.", "");
    }

    // ---- wire format ----

    private static void sendPacket(DataOutputStream out, byte[] payload) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        writeVarInt(b, payload.length);
        b.write(payload);
        out.write(b.toByteArray());
        out.flush();
    }

    private static byte[] readPacket(DataInputStream in) throws IOException {
        int len = readVarInt(in);
        if (len <= 0 || len > MAX_PACKET) throw new IOException("Bad packet length " + len);
        byte[] b = new byte[len];
        in.readFully(b);
        return b;
    }

    static void writeVarInt(OutputStream out, int v) throws IOException {
        while ((v & ~0x7F) != 0) {
            out.write((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        out.write(v);
    }

    static int readVarInt(InputStream in) throws IOException {
        int value = 0, shift = 0;
        while (true) {
            int b = in.read();
            if (b < 0) throw new IOException("Connection closed");
            value |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) return value;
            shift += 7;
            if (shift > 28) throw new IOException("VarInt too long");
        }
    }

    private static void writeString(OutputStream out, String s) throws IOException {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        writeVarInt(out, b.length);
        out.write(b);
    }

    private static String readString(DataInputStream in) throws IOException {
        int len = readVarInt(in);
        if (len < 0 || len > MAX_PACKET) throw new IOException("Bad string length");
        byte[] b = new byte[len];
        in.readFully(b);
        return new String(b, StandardCharsets.UTF_8);
    }
}

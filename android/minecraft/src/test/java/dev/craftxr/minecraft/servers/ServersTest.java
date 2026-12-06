package dev.craftxr.minecraft.servers;

import static org.junit.Assert.*;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class ServersTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void roundTripsServersDatAndKeepsUnknownFields() throws Exception {
        File dir = tmp.newFolder("inst");
        assertTrue(ServerList.read(dir).isEmpty());

        ServerList.Server a = new ServerList.Server("Hypixel", "mc.hypixel.net");
        ServerList.Server b = new ServerList.Server("Local", "192.168.1.20:25570");
        b.raw.tags.put("acceptTextures", new Nbt.Tag(Nbt.BYTE, (byte) 1));
        ServerList.write(dir, java.util.Arrays.asList(a, b));

        List<ServerList.Server> back = ServerList.read(dir);
        assertEquals(2, back.size());
        assertEquals("Hypixel", back.get(0).name);
        assertEquals("192.168.1.20:25570", back.get(1).address);
        back.get(1).name = "LAN";
        ServerList.write(dir, back);
        List<ServerList.Server> again = ServerList.read(dir);
        assertEquals("LAN", again.get(1).name);
        assertEquals((byte) 1, again.get(1).raw.tags.get("acceptTextures").value);
    }

    @Test public void parsesAndChecksAddresses() {
        assertEquals("mc.example.org:25565", ServerList.parse(" mc.Example.org ").toString());
        assertEquals(25570, ServerList.parse("10.0.0.2:25570").port);
        assertEquals("[::1]:25566", ServerList.parse("[::1]:25566").toString());
        for (String bad : new String[]{"", "host:0", "host:99999", "-x", "a b", "x:y", "[::1"}) {
            try {
                ServerList.parse(bad);
                fail("accepted " + bad);
            } catch (IllegalArgumentException expected) {
                // ok
            }
        }
    }

    @Test public void readsStatusFromAServer() throws Exception {
        String json = "{\"version\":{\"name\":\"Paper 1.21.1\",\"protocol\":767},\"players\":{\"max\":20,\"online\":3},"
                + "\"description\":{\"text\":\"§aHello \",\"extra\":[{\"text\":\"world\"}]},"
                + "\"favicon\":\"data:image/png;base64,QUJD\"}";
        try (ServerSocket server = new ServerSocket(0)) {
            Thread t = new Thread(() -> {
                try (Socket c = server.accept()) {
                    DataInputStream in = new DataInputStream(c.getInputStream());
                    DataOutputStream out = new DataOutputStream(c.getOutputStream());
                    skipPacket(in); // handshake
                    skipPacket(in); // status request
                    ByteArrayOutputStream p = new ByteArrayOutputStream();
                    ServerPing.writeVarInt(p, 0);
                    byte[] j = json.getBytes(StandardCharsets.UTF_8);
                    ServerPing.writeVarInt(p, j.length);
                    p.write(j);
                    send(out, p.toByteArray());
                    byte[] ping = readPacket(in);
                    send(out, ping); // pong echoes the payload
                } catch (Exception ignored) {
                    // test fails on the client side
                }
            });
            t.start();
            ServerPing.Status st = ServerPing.ping(ServerList.parse("127.0.0.1:" + server.getLocalPort()), 3000);
            t.join(3000);
            assertEquals("Paper 1.21.1", st.versionName);
            assertEquals(3, st.online);
            assertEquals(20, st.max);
            assertEquals("Hello world", st.motd);
            assertEquals("QUJD", st.faviconBase64);
            assertTrue(st.pingMs >= 1);
        }
    }

    private static void skipPacket(DataInputStream in) throws Exception {
        readPacket(in);
    }

    private static byte[] readPacket(DataInputStream in) throws Exception {
        int len = ServerPing.readVarInt(in);
        byte[] b = new byte[len];
        in.readFully(b);
        return b;
    }

    private static void send(DataOutputStream out, byte[] payload) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        ServerPing.writeVarInt(b, payload.length);
        b.write(payload);
        out.write(b.toByteArray());
        out.flush();
    }
}

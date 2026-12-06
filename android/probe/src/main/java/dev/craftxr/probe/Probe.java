package dev.craftxr.probe;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Runs inside HotSpot on the headset (":game" process) and checks the pieces Minecraft relies
 * on: system properties, threads, JIT-heavy work, file I/O, zlib, JCA and TLS networking.
 * Writes a flat JSON result to args[0]. Prints progress to stdout (forwarded to the game log).
 */
public final class Probe {
    private static final Map<String, Object> out = new LinkedHashMap<>();

    public static void main(String[] args) throws Exception {
        long t0 = System.nanoTime();
        String resultPath = args.length > 0 ? args[0] : null;
        List<String> flags = java.util.Arrays.asList(args).subList(Math.min(1, args.length), args.length);
        boolean network = flags.contains("net");
        boolean lwjgl = flags.contains("lwjgl");
        put("ok", false);
        for (String p : new String[]{"java.version", "java.vm.name", "java.vm.version", "os.name", "os.arch", "java.home"}) {
            put(p, System.getProperty(p));
        }
        Runtime rt = Runtime.getRuntime();
        put("processors", rt.availableProcessors());
        put("maxHeapMb", rt.maxMemory() / (1024 * 1024));

        List<String> failures = new ArrayList<>();
        check("threads", failures, Probe::threads);
        check("sha256", failures, Probe::hashing);
        check("zlib", failures, Probe::zlib);
        check("files", failures, Probe::files);
        if (network) check("https", failures, Probe::https);
        if (lwjgl) check("lwjgl", failures, () -> LwjglProbe.run(out));
        if (flags.contains("freetype")) check("freetype", failures, () -> MediaProbe.freetype(out));
        if (flags.contains("openal")) check("openal", failures, () -> MediaProbe.openal(out));
        if (flags.contains("openvr")) check("openvr", failures, () -> OpenVrProbe.run(out, 4));

        put("failures", String.join(", ", failures));
        put("ok", failures.isEmpty());
        put("elapsedMs", (System.nanoTime() - t0) / 1_000_000);
        System.out.println("[probe] " + (failures.isEmpty() ? "all checks passed" : "failed: " + failures));
        if (resultPath != null) write(new File(resultPath));
    }

    private interface Check { Object run() throws Exception; }

    private static void check(String name, List<String> failures, Check c) {
        long t = System.nanoTime();
        try {
            Object v = c.run();
            put(name, v);
            System.out.println("[probe] " + name + ": " + v + " (" + (System.nanoTime() - t) / 1_000_000 + " ms)");
        } catch (Throwable e) {
            failures.add(name);
            put(name, "FAILED " + e);
            System.out.println("[probe] " + name + " FAILED: " + e);
            e.printStackTrace(System.out);
        }
    }

    private static Object threads() throws Exception {
        int n = Math.max(2, Runtime.getRuntime().availableProcessors());
        ExecutorService pool = Executors.newFixedThreadPool(n);
        try {
            List<Future<Long>> fs = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                final int seed = i;
                fs.add(pool.submit(() -> {
                    long x = seed;
                    for (int k = 0; k < 20_000_000; k++) x = x * 6364136223846793005L + 1442695040888963407L;
                    return x;
                }));
            }
            long acc = 0;
            for (Future<Long> f : fs) acc ^= f.get();
            return n + " threads, checksum " + Long.toHexString(acc);
        } finally {
            pool.shutdownNow();
        }
    }

    private static Object hashing() throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] block = new byte[1 << 20];
        for (int i = 0; i < 32; i++) md.update(block);
        byte[] d = md.digest();
        return String.format("%02x%02x%02x%02x… over 32 MB", d[0], d[1], d[2], d[3]);
    }

    private static Object zlib() throws Exception {
        byte[] src = new byte[256 * 1024];
        for (int i = 0; i < src.length; i++) src[i] = (byte) (i % 61);
        Deflater def = new Deflater();
        def.setInput(src);
        def.finish();
        byte[] buf = new byte[src.length];
        int clen = def.deflate(buf);
        def.end();
        Inflater inf = new Inflater();
        inf.setInput(buf, 0, clen);
        byte[] back = new byte[src.length];
        int n = inf.inflate(back);
        inf.end();
        if (n != src.length || !java.util.Arrays.equals(src, back)) throw new IllegalStateException("round trip mismatch");
        return src.length + " -> " + clen + " bytes";
    }

    private static Object files() throws Exception {
        File dir = new File(System.getProperty("java.io.tmpdir"));
        File f = File.createTempFile("probe", ".bin", dir);
        try {
            byte[] data = new byte[4 << 20];
            Files.write(f.toPath(), data);
            if (Files.size(f.toPath()) != data.length) throw new IllegalStateException("size mismatch");
            return "4 MB write/read in " + dir;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    private static Object https() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json").openConnection();
        c.setRequestMethod("HEAD");
        c.setConnectTimeout(10_000);
        c.setReadTimeout(10_000);
        try {
            return "HTTP " + c.getResponseCode() + " from piston-meta.mojang.com";
        } finally {
            c.disconnect();
        }
    }

    private static void put(String k, Object v) {
        out.put(k, v);
    }

    private static void write(File f) throws Exception {
        StringBuilder sb = new StringBuilder("{");
        for (Map.Entry<String, Object> e : out.entrySet()) {
            if (sb.length() > 1) sb.append(',');
            sb.append('"').append(e.getKey()).append("\":");
            Object v = e.getValue();
            if (v instanceof Number || v instanceof Boolean) sb.append(v);
            else if (v == null) sb.append("null");
            else sb.append('"').append(v.toString().replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")).append('"');
        }
        sb.append('}');
        File tmp = new File(f.getPath() + ".tmp");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            w.write(sb.toString());
        }
        if (!tmp.renameTo(f)) throw new IllegalStateException("cannot write " + f);
    }
}

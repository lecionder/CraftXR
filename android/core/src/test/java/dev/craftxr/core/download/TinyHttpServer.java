package dev.craftxr.core.download;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Minimal HTTP/1.0 server for unit tests (com.sun.net.httpserver is not on Android's test classpath). */
final class TinyHttpServer implements AutoCloseable {
    interface Handler { void handle(Request req, Response res) throws IOException; }

    static final class Request {
        String path;
        final Map<String, String> headers = new HashMap<>();
        String header(String name) { return headers.get(name.toLowerCase(java.util.Locale.ROOT)); }
    }

    static final class Response {
        private final OutputStream out;
        private boolean headersSent;

        Response(OutputStream out) { this.out = out; }

        void status(int code, long length, String... extraHeaders) throws IOException {
            StringBuilder sb = new StringBuilder("HTTP/1.1 ").append(code).append(" X\r\nConnection: close\r\n");
            if (length >= 0) sb.append("Content-Length: ").append(length).append("\r\n");
            for (String h : extraHeaders) sb.append(h).append("\r\n");
            sb.append("\r\n");
            out.write(sb.toString().getBytes(StandardCharsets.US_ASCII));
            headersSent = true;
        }

        OutputStream body() { return out; }
    }

    private final ServerSocket socket;
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final Map<String, Handler> routes = new HashMap<>();

    TinyHttpServer() throws IOException {
        socket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        pool.execute(this::acceptLoop);
    }

    void route(String path, Handler h) { routes.put(path, h); }

    String base() { return "http://127.0.0.1:" + socket.getLocalPort(); }

    private void acceptLoop() {
        while (!socket.isClosed()) {
            try {
                Socket s = socket.accept();
                pool.execute(() -> serve(s));
            } catch (IOException e) {
                return;
            }
        }
    }

    private void serve(Socket s) {
        try (Socket c = s) {
            BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.US_ASCII));
            String line = in.readLine();
            if (line == null) return;
            Request req = new Request();
            req.path = line.split(" ")[1];
            while ((line = in.readLine()) != null && !line.isEmpty()) {
                int i = line.indexOf(':');
                if (i > 0) req.headers.put(line.substring(0, i).trim().toLowerCase(java.util.Locale.ROOT), line.substring(i + 1).trim());
            }
            Response res = new Response(c.getOutputStream());
            Handler h = routes.get(req.path);
            if (h == null) res.status(404, 0);
            else h.handle(req, res);
            if (!res.headersSent) res.status(500, 0);
            c.getOutputStream().flush();
        } catch (IOException ignored) {
            // client went away (e.g. cancel test)
        }
    }

    @Override
    public void close() throws IOException {
        socket.close();
        pool.shutdownNow();
    }
}

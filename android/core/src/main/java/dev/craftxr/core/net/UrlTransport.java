package dev.craftxr.core.net;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;

/** {@link Transport} over HttpURLConnection. Never logs bodies (they may contain tokens). */
public final class UrlTransport implements Transport {
    private final String userAgent;

    public UrlTransport(String userAgent) {
        this.userAgent = userAgent;
    }

    @Override
    public Response get(String url, Map<String, String> headers) throws IOException {
        return send("GET", url, null, null, headers);
    }

    @Override
    public Response postForm(String url, Map<String, String> form, Map<String, String> headers) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : form.entrySet()) {
            if (sb.length() > 0) sb.append('&');
            sb.append(URLEncoder.encode(e.getKey(), "UTF-8")).append('=').append(URLEncoder.encode(e.getValue(), "UTF-8"));
        }
        return send("POST", url, sb.toString().getBytes(StandardCharsets.UTF_8), "application/x-www-form-urlencoded", headers);
    }

    @Override
    public Response postJson(String url, String json, Map<String, String> headers) throws IOException {
        return send("POST", url, json.getBytes(StandardCharsets.UTF_8), "application/json", headers);
    }

    private Response send(String method, String url, byte[] body, String contentType, Map<String, String> headers) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod(method);
            c.setConnectTimeout(15_000);
            c.setReadTimeout(30_000);
            c.setRequestProperty("User-Agent", userAgent);
            c.setRequestProperty("Accept", "application/json");
            for (Map.Entry<String, String> h : (headers == null ? Collections.<String, String>emptyMap() : headers).entrySet()) {
                c.setRequestProperty(h.getKey(), h.getValue());
            }
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", contentType);
                c.setFixedLengthStreamingMode(body.length);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(body);
                }
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            return new Response(code, in == null ? "" : read(in));
        } finally {
            c.disconnect();
        }
    }

    private static String read(InputStream in) throws IOException {
        try (InputStream i = in) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = i.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toString("UTF-8");
        }
    }
}

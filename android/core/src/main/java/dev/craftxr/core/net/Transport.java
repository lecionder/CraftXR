package dev.craftxr.core.net;

import java.io.IOException;
import java.util.Map;

/**
 * Minimal HTTP abstraction for JSON/form APIs (Microsoft, Xbox, Minecraft services, Fabric meta,
 * Modrinth). Implementations must not throw on non-2xx: callers inspect {@link Response#code}.
 * Tests use an in-memory fake.
 */
public interface Transport {
    Response get(String url, Map<String, String> headers) throws IOException;

    Response postForm(String url, Map<String, String> form, Map<String, String> headers) throws IOException;

    Response postJson(String url, String json, Map<String, String> headers) throws IOException;

    final class Response {
        public final int code;
        public final String body;

        public Response(int code, String body) {
            this.code = code;
            this.body = body == null ? "" : body;
        }

        public boolean ok() { return code >= 200 && code < 300; }

        @Override
        public String toString() {
            return "HTTP " + code + ": " + (body.length() > 300 ? body.substring(0, 300) + "…" : body);
        }
    }
}

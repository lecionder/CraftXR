package dev.craftxr.minecraft;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import dev.craftxr.core.net.Transport;

/** Scripted HTTP: responses queued per URL prefix (longest prefix wins); records every request. */
public final class FakeTransport implements Transport {
    public static final class Call {
        public final String method, url, body;
        public final Map<String, String> headers;

        Call(String method, String url, String body, Map<String, String> headers) {
            this.method = method;
            this.url = url;
            this.body = body;
            this.headers = headers == null ? new HashMap<>() : headers;
        }
    }

    private final Map<String, Deque<Response>> routes = new HashMap<>();
    public final List<Call> calls = new ArrayList<>();

    /** Queue responses; the last one repeats once the queue is drained. */
    public FakeTransport on(String urlPrefix, int code, String body) {
        routes.computeIfAbsent(urlPrefix, k -> new ArrayDeque<>()).add(new Response(code, body));
        return this;
    }

    /** Replace any queued responses for exactly this prefix. */
    public FakeTransport set(String urlPrefix, int code, String body) {
        routes.remove(urlPrefix);
        return on(urlPrefix, code, body);
    }

    private Response respond(String method, String url, String body, Map<String, String> headers) {
        calls.add(new Call(method, url, body, headers));
        String best = null;
        for (String p : routes.keySet()) if (url.startsWith(p) && (best == null || p.length() > best.length())) best = p;
        if (best == null) return new Response(404, "{\"error\":\"no route " + url + "\"}");
        Deque<Response> q = routes.get(best);
        return q.size() > 1 ? q.poll() : q.peek();
    }

    public int count(String urlPrefix) {
        int n = 0;
        for (Call c : calls) if (c.url.startsWith(urlPrefix)) n++;
        return n;
    }

    @Override public Response get(String url, Map<String, String> h) { return respond("GET", url, null, h); }

    @Override
    public Response postForm(String url, Map<String, String> form, Map<String, String> h) {
        return respond("POST", url, form.toString(), h);
    }

    @Override public Response postJson(String url, String json, Map<String, String> h) { return respond("POST", url, json, h); }
}

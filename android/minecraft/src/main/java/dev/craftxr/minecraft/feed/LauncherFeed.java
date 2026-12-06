package dev.craftxr.minecraft.feed;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import dev.craftxr.core.Version;
import dev.craftxr.core.net.Transport;

/**
 * CraftXR's own news (news.json in the GitHub repository) and the newest launcher release (GitHub Releases).
 * Read-only and anonymous; nothing is downloaded or installed from here: an update only links to its page.
 */
public final class LauncherFeed {
    public static final String REPO = "lecionder/CraftXR";
    public static final String NEWS_URL = "https://raw.githubusercontent.com/" + REPO + "/main/news.json";
    public static final String RELEASE_URL = "https://api.github.com/repos/" + REPO + "/releases/latest";
    private static final String PAGE_PREFIX = "https://github.com/" + REPO + "/releases/";
    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final int MAX_ITEMS = 20;

    private LauncherFeed() {}

    public static final class Item {
        public final String title, body, date; // date: yyyy-MM-dd

        public Item(String title, String body, String date) {
            this.title = title;
            this.body = body;
            this.date = date;
        }
    }

    public static final class Release {
        public String version;  // "0.5.0" (tag without a leading v)
        public String name;
        public String pageUrl;  // always a github.com/lecionder/CraftXR/releases/ page
        public String notes;
    }

    /** {"items":[{"title","body","date"}]}, newest first; malformed items are skipped. */
    public static List<Item> parseNews(String json) {
        List<Item> out = new ArrayList<>();
        try {
            JsonElement root = JsonParser.parseString(json);
            JsonArray items = root.isJsonObject() && root.getAsJsonObject().has("items")
                    ? root.getAsJsonObject().getAsJsonArray("items") : null;
            if (items == null) return out;
            for (JsonElement e : items) {
                if (out.size() >= MAX_ITEMS || !e.isJsonObject()) continue;
                JsonObject o = e.getAsJsonObject();
                String title = text(o, "title", 80), body = text(o, "body", 400), date = text(o, "date", 10);
                if (title.isEmpty() || !DATE.matcher(date).matches()) continue;
                out.add(new Item(title, body, date));
            }
        } catch (RuntimeException e) {
            return Collections.emptyList();
        }
        return out;
    }

    public static String fetchNewsJson(Transport http) throws IOException {
        Transport.Response r = http.get(NEWS_URL, headers());
        if (!r.ok()) throw new IOException("News: " + r);
        if (parseNews(r.body).isEmpty()) throw new IOException("News: no items");
        return r.body;
    }

    /** The latest release if it is newer than {@code current}; null when there is none (or no release yet). */
    public static Release newerRelease(Transport http, String current) throws IOException {
        Transport.Response r = http.get(RELEASE_URL, headers());
        if (r.code == 404) return null;
        if (!r.ok()) throw new IOException("Releases: " + r);
        return newerRelease(r.body, current);
    }

    static Release newerRelease(String json, String current) {
        JsonObject o;
        try {
            o = JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException e) {
            return null;
        }
        if (bool(o, "draft") || bool(o, "prerelease")) return null;
        String tag = text(o, "tag_name", 40);
        if (tag.startsWith("v") || tag.startsWith("V")) tag = tag.substring(1);
        Version latest = Version.tryParse(tag), mine = Version.tryParse(current);
        if (latest == null || mine == null || latest.compareTo(mine) <= 0) return null;
        String page = text(o, "html_url", 300);
        if (!page.startsWith(PAGE_PREFIX)) return null;
        Release rel = new Release();
        rel.version = tag;
        rel.name = text(o, "name", 80);
        rel.pageUrl = page;
        rel.notes = text(o, "body", 600);
        return rel;
    }

    private static Map<String, String> headers() {
        Map<String, String> h = new HashMap<>();
        h.put("Accept", "application/vnd.github+json, application/json");
        h.put("User-Agent", "CraftXR-launcher");
        return h;
    }

    private static boolean bool(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsBoolean();
    }

    private static String text(JsonObject o, String k, int max) {
        if (!o.has(k) || !o.get(k).isJsonPrimitive()) return "";
        String s = o.get(k).getAsString().trim();
        return s.length() > max ? s.substring(0, max).trim() + "…" : s;
    }
}

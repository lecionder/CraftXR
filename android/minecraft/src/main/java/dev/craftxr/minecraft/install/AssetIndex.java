package dev.craftxr.minecraft.install;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;

import java.util.LinkedHashMap;
import java.util.Map;

/** Mojang asset index: logical path -> content-addressed object. */
public final class AssetIndex {
    public static final String RESOURCES = "https://resources.download.minecraft.net/";

    public static final class Obj {
        public String hash;
        public long size;
    }

    public Map<String, Obj> objects = new LinkedHashMap<>();

    public static AssetIndex parse(String json) {
        try {
            AssetIndex a = new Gson().fromJson(json, AssetIndex.class);
            if (a == null || a.objects == null) throw new IllegalArgumentException("Asset index has no objects");
            return a;
        } catch (JsonParseException e) {
            throw new IllegalArgumentException("Malformed asset index", e);
        }
    }

    public static String objectPath(String hash) {
        return hash.substring(0, 2) + "/" + hash;
    }
}

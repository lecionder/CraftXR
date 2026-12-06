package dev.craftxr.minecraft.install;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Subset of Mojang's per-version JSON (and Fabric's profile JSON, same schema) that CraftXR needs
 * to install and launch.
 */
public final class VersionJson {
    public String id;
    public String type;
    public String inheritsFrom;   // Fabric profiles: the vanilla version they extend
    public String mainClass;
    public Arguments arguments;   // 1.13+
    public String minecraftArguments; // pre-1.13 (space separated)
    public String assets;
    public AssetIndexRef assetIndex;
    public Map<String, Download> downloads;
    public List<Library> libraries = new ArrayList<>();
    public JavaVersion javaVersion;
    public Logging logging;

    public static final class Download {
        public String sha1;
        public long size;
        public String url;
        public String path; // libraries only
    }

    /** Each entry is a string or {"rules": [...], "value": string | [string]}. */
    public static final class Arguments {
        public List<JsonElement> game = new ArrayList<>();
        public List<JsonElement> jvm = new ArrayList<>();
    }

    public static final class AssetIndexRef {
        public String id;
        public String sha1;
        public long size;
        public long totalSize;
        public String url;
    }

    public static final class Library {
        public String name;
        public String url;    // Fabric-style libraries: maven repository base
        public LibDownloads downloads;
        public List<Rule> rules;
        public Map<String, String> natives; // legacy (<1.19) native classifiers
    }

    public static final class LibDownloads {
        public Download artifact;
        public Map<String, Download> classifiers;
    }

    public static final class Rule {
        public String action;  // allow | disallow
        public Os os;
        public Map<String, Boolean> features;
    }

    public static final class Os {
        public String name;
        public String arch;
    }

    public static final class JavaVersion {
        public String component;
        public int majorVersion;
    }

    public static final class Logging {
        public LoggingEntry client;
    }

    public static final class LoggingEntry {
        public String argument;
        public LogFile file;
        public String type;
    }

    public static final class LogFile {
        public String id;
        public String sha1;
        public long size;
        public String url;
    }

    public static VersionJson parse(String json) {
        try {
            VersionJson v = new Gson().fromJson(json, VersionJson.class);
            if (v == null || v.id == null) throw new IllegalArgumentException("Version JSON has no id");
            if (v.libraries == null) v.libraries = new ArrayList<>();
            return v;
        } catch (JsonParseException e) {
            throw new IllegalArgumentException("Malformed version JSON", e);
        }
    }

    public Download client() {
        return downloads == null ? null : downloads.get("client");
    }
}

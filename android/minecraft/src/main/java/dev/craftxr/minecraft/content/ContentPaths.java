package dev.craftxr.minecraft.content;

import java.io.File;
import java.io.IOException;

/** Path checks for files named by modpacks and APIs: they must stay inside the instance folder. */
public final class ContentPaths {
    private ContentPaths() {}

    /**
     * The file {@code rel} (forward slashes) inside {@code root}, or null if it is absolute, contains "..",
     * or would otherwise resolve outside the root.
     */
    public static File resolveInside(File root, String rel) {
        if (rel == null || rel.isEmpty()) return null;
        String p = rel.replace('\\', '/');
        if (p.startsWith("/") || p.contains(":") || p.contains("\u0000")) return null;
        for (String part : p.split("/")) {
            if (part.equals("..")) return null;
        }
        File f = new File(root, p);
        try {
            String r = root.getCanonicalPath() + File.separator;
            return f.getCanonicalPath().startsWith(r) ? f : null;
        } catch (IOException e) {
            return null;
        }
    }

    /** Content the browser may delete again: files in mods/ or resourcepacks/ only. */
    static boolean isRemovable(String rel) {
        String p = rel.replace('\\', '/');
        return (p.startsWith("mods/") || p.startsWith("resourcepacks/")) && p.indexOf('/', p.indexOf('/') + 1) < 0;
    }

    /** A file name from an API is used as is only if it is a plain name. */
    public static boolean isPlainFileName(String name) {
        return name != null && !name.isEmpty() && !name.contains("/") && !name.contains("\\")
                && !name.equals(".") && !name.equals("..") && !name.contains(":");
    }
}

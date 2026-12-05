package dev.craftxr.minecraft.install;

/** Maven coordinate helpers ("group:artifact:version[:classifier]"). */
public final class Maven {
    private Maven() {}

    public static String path(String coordinate) {
        String[] p = coordinate.split(":");
        if (p.length < 3) throw new IllegalArgumentException("Bad maven coordinate: " + coordinate);
        String classifier = p.length > 3 ? "-" + p[3] : "";
        String ext = "jar";
        String version = p[2];
        int at = version.indexOf('@');
        if (at > 0) {
            ext = version.substring(at + 1);
            version = version.substring(0, at);
        }
        return p[0].replace('.', '/') + "/" + p[1] + "/" + version + "/" + p[1] + "-" + version + classifier + "." + ext;
    }

    public static String url(String repoBase, String coordinate) {
        String base = repoBase.endsWith("/") ? repoBase : repoBase + "/";
        return base + path(coordinate);
    }
}

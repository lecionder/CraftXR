package dev.craftxr.minecraft.content;

/** One search result: a project on Modrinth or CurseForge. */
public final class ContentProject {
    public String source;      // ContentSource#id()
    public String id;          // project id on that source
    public String slug;
    public String title;
    public String author;
    public String description;
    public String iconUrl;
    public long downloads;
    public ContentType type;
    /** Web page, for the "open on website" hint when a file cannot be downloaded by third parties. */
    public String pageUrl;
}

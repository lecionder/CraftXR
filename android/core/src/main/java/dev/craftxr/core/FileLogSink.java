package dev.craftxr.core;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Appends log lines to {@code latest.log}. On start the previous session's log moves to {@code history/}
 * (kept for {@link LogRetention#MAX_AGE_MS}, then deleted).
 */
public final class FileLogSink implements Log.Sink {
    // The game process also receives the JVM's stdout/stderr (Minecraft's log4j XML is verbose), so leave
    // room: the line that explains a crash comes last.
    private static final long MAX_BYTES = 32L * 1024 * 1024;
    private final File file;
    private final SimpleDateFormat fmt = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);
    private Writer writer;
    private long written;

    public FileLogSink(File logDir) throws IOException {
        if (!logDir.isDirectory() && !logDir.mkdirs()) throw new IOException("Cannot create " + logDir);
        file = new File(logDir, "latest.log");
        // Older builds kept one previous.log: move it to the history as well.
        LogRetention.archive(new File(logDir, "previous.log"), "session");
        LogRetention.archive(file, "session");
        LogRetention.prune(new File(logDir, LogRetention.HISTORY), "", LogRetention.MAX_AGE_MS, System.currentTimeMillis());
        writer = new OutputStreamWriter(new FileOutputStream(file, false), StandardCharsets.UTF_8);
    }

    public File file() { return file; }

    /** Stops writing (tests; the processes keep their sink until they end). */
    public synchronized void close() {
        if (writer == null) return;
        try {
            writer.close();
        } catch (IOException ignored) {
            // nothing to do
        }
        writer = null;
    }

    @Override
    public synchronized void write(Log.Level level, String tag, String message, Throwable error) {
        if (writer == null || written > MAX_BYTES) return;
        StringBuilder sb = new StringBuilder()
                .append(fmt.format(new Date())).append(' ')
                .append(level.name().charAt(0)).append('/').append(tag).append(": ")
                .append(message).append('\n');
        if (error != null) sb.append(Log.stackTrace(error));
        try {
            writer.write(sb.toString());
            writer.flush();
            written += sb.length();
        } catch (IOException e) {
            writer = null;
        }
    }
}

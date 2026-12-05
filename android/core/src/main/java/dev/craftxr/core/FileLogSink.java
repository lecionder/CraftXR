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

/** Appends log lines to {@code latest.log}, rotating the previous file to {@code previous.log}. */
public final class FileLogSink implements Log.Sink {
    private static final long MAX_BYTES = 4L * 1024 * 1024;
    private final File file;
    private final SimpleDateFormat fmt = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);
    private Writer writer;
    private long written;

    public FileLogSink(File logDir) throws IOException {
        if (!logDir.isDirectory() && !logDir.mkdirs()) throw new IOException("Cannot create " + logDir);
        file = new File(logDir, "latest.log");
        File previous = new File(logDir, "previous.log");
        if (file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            previous.delete();
            //noinspection ResultOfMethodCallIgnored
            file.renameTo(previous);
        }
        writer = new OutputStreamWriter(new FileOutputStream(file, false), StandardCharsets.UTF_8);
    }

    public File file() { return file; }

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

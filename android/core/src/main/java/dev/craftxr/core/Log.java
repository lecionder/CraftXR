package dev.craftxr.core;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * CraftXR logging facade. Modules log through this class; sinks (logcat, file,
 * in-app console) are attached at startup by the app. Pure Java so that
 * core logic stays unit-testable off-device.
 */
public final class Log {
    public enum Level { VERBOSE, DEBUG, INFO, WARN, ERROR }

    public interface Sink {
        void write(Level level, String tag, String message, Throwable error);
    }

    private static final CopyOnWriteArrayList<Sink> SINKS = new CopyOnWriteArrayList<>();
    private static volatile Level minLevel = Level.DEBUG;

    private Log() {}

    public static void addSink(Sink sink) { SINKS.addIfAbsent(sink); }
    public static void removeSink(Sink sink) { SINKS.remove(sink); }
    public static void setMinLevel(Level level) { minLevel = level; }

    public static void d(String tag, String msg) { log(Level.DEBUG, tag, msg, null); }
    public static void i(String tag, String msg) { log(Level.INFO, tag, msg, null); }
    public static void w(String tag, String msg) { log(Level.WARN, tag, msg, null); }
    public static void w(String tag, String msg, Throwable t) { log(Level.WARN, tag, msg, t); }
    public static void e(String tag, String msg, Throwable t) { log(Level.ERROR, tag, msg, t); }

    public static void log(Level level, String tag, String msg, Throwable t) {
        if (level.ordinal() < minLevel.ordinal()) return;
        for (Sink s : SINKS) {
            try {
                s.write(level, tag, msg, t);
            } catch (RuntimeException ignored) {
                // A broken sink must never take the launcher down.
            }
        }
    }

    public static String stackTrace(Throwable t) {
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }
}

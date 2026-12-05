package dev.craftxr.launcher;

import dev.craftxr.core.Log;

/** Forwards CraftXR logs to Android logcat with a "CraftXR/" tag prefix. */
final class LogcatSink implements Log.Sink {
    @Override
    public void write(Log.Level level, String tag, String message, Throwable error) {
        String t = "CraftXR/" + tag; // tag length limit was lifted in API 26
        switch (level) {
            case VERBOSE: android.util.Log.v(t, message, error); break;
            case DEBUG: android.util.Log.d(t, message, error); break;
            case INFO: android.util.Log.i(t, message, error); break;
            case WARN: android.util.Log.w(t, message, error); break;
            default: android.util.Log.e(t, message, error); break;
        }
    }
}

package com.boltz.engine;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Small local logger used for startup and backend diagnostics.
 * Writes to Logcat and to app-private files/boltz.log.
 */
public final class BoltzLog {
    private static final String ROOT_TAG = "Boltz";
    private static final Object LOCK = new Object();

    private static File logFile;

    private BoltzLog() {
    }

    public static void init(Context context) {
        synchronized (LOCK) {
            if (logFile == null) {
                logFile = new File(context.getFilesDir(), "boltz.log");
            }
        }
    }

    public static void i(String tag, String message) {
        write("I", tag, message, null);
    }

    public static void w(String tag, String message) {
        write("W", tag, message, null);
    }

    public static void e(String tag, String message, Throwable error) {
        write("E", tag, message, error);
    }

    private static void write(String level, String tag, String message, Throwable error) {
        String line = timestamp() + " " + level + "/" + tag + ": " + message;
        if ("E".equals(level)) {
            Log.e(ROOT_TAG + "/" + tag, message, error);
        } else if ("W".equals(level)) {
            Log.w(ROOT_TAG + "/" + tag, message);
        } else {
            Log.i(ROOT_TAG + "/" + tag, message);
        }

        synchronized (LOCK) {
            if (logFile == null) {
                return;
            }
            try (FileWriter writer = new FileWriter(logFile, true)) {
                writer.write(line);
                writer.write('\n');
                if (error != null) {
                    writer.write(Log.getStackTraceString(error));
                    writer.write('\n');
                }
            } catch (Throwable ignored) {
                // Logging must never crash the app.
            }
        }
    }

    private static String timestamp() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
    }
}

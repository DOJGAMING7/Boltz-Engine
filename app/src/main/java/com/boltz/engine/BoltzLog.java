package com.boltz.engine;

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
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

    public static long getLogSize(Context context) {
        init(context);
        synchronized (LOCK) {
            return logFile != null && logFile.exists() ? logFile.length() : 0L;
        }
    }

    public static String readAll(Context context) {
        init(context);
        synchronized (LOCK) {
            if (logFile == null || !logFile.exists()) {
                return "No logs yet.";
            }
            try {
                String tail = readTail(logFile, 256 * 1024);
                return tail == null || tail.isEmpty() ? "No logs yet." : tail;
            } catch (Throwable error) {
                return "Could not read log: " + error.getMessage();
            }
        }
    }

    private static String readTail(File file, int maxBytes) throws Exception {
        long length = file.length();
        if (length <= maxBytes) {
            StringBuilder result = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    result.append(line).append('\n');
                }
            }
            return result.toString();
        }
        long start = length - maxBytes;
        try (RandomAccessFile random = new RandomAccessFile(file, "r")) {
            random.seek(start);
            byte[] buffer = new byte[maxBytes];
            int read = random.read(buffer);
            String text = new String(buffer, 0, Math.max(0, read), StandardCharsets.UTF_8);
            int firstNewline = text.indexOf('\n');
            if (firstNewline >= 0 && firstNewline + 1 < text.length()) {
                text = text.substring(firstNewline + 1);
            }
            return "[... earlier log omitted, showing last "
                    + (maxBytes / 1024) + " KB ...]\n" + text;
        }
    }

    public static void clear(Context context) {
        init(context);
        synchronized (LOCK) {
            if (logFile != null) {
                //noinspection ResultOfMethodCallIgnored
                logFile.delete();
            }
        }
    }

    public static String readDirectory(Context context, String dirName) {
        File dir = new File(context.getFilesDir(), dirName);
        if (dir == null || !dir.exists()) {
            return "";
        }
        File[] files = dir.listFiles();
        if (files == null) {
            return "";
        }
        // Newest crash first, and only the latest few files, so the Crash
        // Logs view stays light and scrollable.
        java.util.Arrays.sort(files, (a, b) ->
                Long.compare(b.lastModified(), a.lastModified()));
        StringBuilder result = new StringBuilder();
        int shown = 0;
        for (File file : files) {
            if (file == null || file.isDirectory()) {
                continue;
            }
            if (shown >= 10) {
                break;
            }
            shown++;
            result.append("=== ").append(file.getName()).append(" ===\n");
            String content = readFile(file);
            result.append(content == null ? "(could not read)" : content);
            result.append('\n');
        }
        return result.toString();
    }

    private static String readFile(File file) {
        try {
            if (file.length() > 128 * 1024) {
                String tail = readTail(file, 128 * 1024);
                return tail == null || tail.isEmpty() ? "(empty crash log)" : tail;
            }
            StringBuilder result = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    result.append(line).append('\n');
                }
            }
            return result.length() == 0 ? "(empty crash log)" : result.toString();
        } catch (Throwable error) {
            return "(could not read crash log: " + error.getMessage() + ")";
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

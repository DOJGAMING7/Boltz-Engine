package com.boltz.engine;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Stores user-uploaded MENU HTML files in app-private storage.
 * Layout: files/menu_html/global.html and files/menu_html/&lt;package&gt;.html
 */
public final class MenuHtmlStore {
    public static final int SAVE_OK = 0;
    public static final int SAVE_TOO_LARGE = 1;
    public static final int SAVE_INVALID = 2;
    public static final int SAVE_FAILED = 3;

    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final String DIR_NAME = "menu_html";

    private MenuHtmlStore() {
    }

    private static File dir(Context context) {
        File dir = new File(context.getFilesDir(), DIR_NAME);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    public static File globalFile(Context context) {
        return new File(dir(context), "global.html");
    }

    public static File appFile(Context context, String packageName) {
        return new File(dir(context), sanitize(packageName) + ".html");
    }

    private static String sanitize(String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return "unknown";
        }
        return packageName.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    /**
     * Copies the picked HTML into the target file via a temp file.
     * The previous valid file is kept if the new file is rejected.
     */
    public static int saveHtml(Context context, Uri uri, File targetFile) {
        File tempFile = null;
        try {
            tempFile = new File(dir(context), targetFile.getName() + ".tmp");
            int total = 0;
            try (InputStream input = context.getContentResolver().openInputStream(uri);
                 OutputStream output = new FileOutputStream(tempFile)) {
                if (input == null) {
                    return SAVE_FAILED;
                }
                byte[] buffer = new byte[8192];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    total += read;
                    if (total > MAX_BYTES) {
                        return SAVE_TOO_LARGE;
                    }
                    output.write(buffer, 0, read);
                }
            } catch (Throwable error) {
                BoltzLog.e("FLOAT", "saveHtml copy failed", error);
                return SAVE_FAILED;
            } finally {
                if (total > MAX_BYTES) {
                    // temp file cleaned up below
                }
            }

            if (!looksLikeHtml(tempFile)) {
                return SAVE_INVALID;
            }

            //noinspection ResultOfMethodCallIgnored
            targetFile.delete();
            if (!tempFile.renameTo(targetFile)) {
                // Fall back to a plain copy if rename fails.
                try (InputStream input = new FileInputStream(tempFile);
                     OutputStream output = new FileOutputStream(targetFile)) {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = input.read(buffer)) != -1) {
                        output.write(buffer, 0, read);
                    }
                }
            }
            return SAVE_OK;
        } catch (Throwable error) {
            BoltzLog.e("FLOAT", "saveHtml failed", error);
            return SAVE_FAILED;
        } finally {
            if (tempFile != null && tempFile.exists()
                    && (tempFile.length() == 0 || !tempFile.getName().equals(targetFile.getName()))) {
                // Only delete the temp leftover, never the renamed target.
                if (!tempFile.equals(targetFile)) {
                    //noinspection ResultOfMethodCallIgnored
                    tempFile.delete();
                }
            }
        }
    }

    private static boolean looksLikeHtml(File file) {
        if (file == null || !file.exists() || file.length() == 0) {
            return false;
        }
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[8192];
            int read = input.read(buffer);
            if (read <= 0) {
                return false;
            }
            String text = new String(buffer, 0, read, StandardCharsets.UTF_8).toLowerCase();
            return text.contains("<html")
                    || text.contains("<body")
                    || text.contains("<div")
                    || text.contains("<style")
                    || text.contains("<a ")
                    || text.contains("<a>")
                    || text.contains("<p")
                    || text.contains("<span")
                    || text.contains("<button");
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean deleteGlobal(Context context) {
        File file = globalFile(context);
        boolean deleted = !file.exists() || file.delete();
        return deleted;
    }

    public static boolean deleteApp(Context context, String packageName) {
        File file = appFile(context, packageName);
        return !file.exists() || file.delete();
    }

    public static String readHtml(File file) {
        if (file == null || !file.exists() || file.length() == 0 || file.length() > MAX_BYTES) {
            return null;
        }
        try (FileInputStream input = new FileInputStream(file)) {
            ByteArrayOutputStreamHolder holder = new ByteArrayOutputStreamHolder(input);
            return holder.text;
        } catch (Throwable error) {
            BoltzLog.w("FLOAT", "readHtml failed: " + error.getMessage());
            return null;
        }
    }

    /** Best HTML for a guest package: per-app file first, then global. */
    public static String readBestHtml(Context context, String packageName) {
        String perApp = readHtml(appFile(context, packageName));
        if (perApp != null && !perApp.trim().isEmpty()) {
            return perApp;
        }
        return readHtml(globalFile(context));
    }

    public static boolean hasHtml(File file) {
        return file != null && file.exists() && file.length() > 0 && file.length() <= MAX_BYTES;
    }

    public static String sourceForPackage(Context context, String packageName) {
        if (hasHtml(appFile(context, packageName))) {
            return "APP HTML";
        }
        if (hasHtml(globalFile(context))) {
            return "GLOBAL HTML";
        }
        return "NATIVE";
    }

    // Small helper kept private to avoid a large direct read in readHtml.
    private static final class ByteArrayOutputStreamHolder {
        final String text;

        ByteArrayOutputStreamHolder(InputStream input) throws Exception {
            java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
            text = new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}

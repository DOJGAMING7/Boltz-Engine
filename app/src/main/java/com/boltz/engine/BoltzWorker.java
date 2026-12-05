package com.boltz.engine;

import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.json.JSONObject;

/** Cloudflare Worker HTTP bridge. Health check + state snapshot POST. */
public final class BoltzWorker {
    private static final String TAG = "WORKER";

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private BoltzWorker() {
    }

    public interface Callback {
        void onResult(boolean success, int statusCode, String body, String message);
    }

    public static void testHealth(String baseUrl, Callback callback) {
        String normalized = BoltzSettings.normalizeWorkerUrl(baseUrl);
        if (normalized == null) {
            post(callback, false, -1, "", "Invalid Worker URL. Use https://your-worker.example");
            return;
        }
        String healthUrl = normalized + "/health";
        EXECUTOR.execute(() -> {
            HttpURLConnection connection = null;
            boolean success = false;
            int statusCode = -1;
            String body = "";
            String message;
            try {
                connection = (HttpURLConnection) new URL(healthUrl).openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(10000);
                connection.setRequestProperty("Accept", "application/json");
                connection.setRequestProperty("User-Agent", "BoltzEngine/0.1");

                statusCode = connection.getResponseCode();
                InputStream stream = statusCode >= 200 && statusCode < 300
                        ? connection.getInputStream()
                        : connection.getErrorStream();
                body = readBody(stream);
                success = statusCode >= 200 && statusCode < 300;
                message = success
                        ? "Connection OK (" + statusCode + ")"
                        : "Connection failed (" + statusCode + ")";
                BoltzLog.i(TAG, "GET " + healthUrl + " -> " + statusCode + " body=" + body.trim());
            } catch (Throwable error) {
                BoltzLog.e(TAG, "GET " + healthUrl + " failed", error);
                success = false;
                body = "";
                message = "Connection failed: " + error.getMessage();
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
            post(callback, success, statusCode, body, message);
        });
    }

    /** POSTs a snapshot JSON body to {baseUrl}/state. */
    public static void postState(String baseUrl, JSONObject payload, Callback callback) {
        String normalized = BoltzSettings.normalizeWorkerUrl(baseUrl);
        if (normalized == null) {
            post(callback, false, -1, "", "Invalid Worker URL. Use https://your-worker.example");
            return;
        }
        String stateUrl = normalized + "/state";
        byte[] bodyBytes = payload == null
                ? new byte[0]
                : payload.toString().getBytes(StandardCharsets.UTF_8);
        EXECUTOR.execute(() -> {
            HttpURLConnection connection = null;
            boolean success = false;
            int statusCode = -1;
            String body = "";
            String message;
            try {
                connection = (HttpURLConnection) new URL(stateUrl).openConnection();
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(10000);
                connection.setRequestProperty("Accept", "application/json");
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setRequestProperty("User-Agent", "BoltzEngine/0.1");
                connection.setFixedLengthStreamingMode(bodyBytes.length);

                try (OutputStream output = connection.getOutputStream()) {
                    output.write(bodyBytes);
                }

                statusCode = connection.getResponseCode();
                InputStream stream = statusCode >= 200 && statusCode < 300
                        ? connection.getInputStream()
                        : connection.getErrorStream();
                body = readBody(stream);
                success = statusCode >= 200 && statusCode < 300;
                message = success
                        ? "Snapshot sent (" + statusCode + ")"
                        : "Snapshot failed (" + statusCode + ")";
                BoltzLog.i(TAG, "POST " + stateUrl + " bytes=" + bodyBytes.length
                        + " -> " + statusCode + " body=" + body.trim());
            } catch (Throwable error) {
                BoltzLog.e(TAG, "POST " + stateUrl + " failed", error);
                success = false;
                body = "";
                message = "Snapshot failed: " + error.getMessage();
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
            post(callback, success, statusCode, body, message);
        });
    }

    private static String readBody(InputStream stream) {
        if (stream == null) {
            return "";
        }
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int total = 0;
            int read;
            while ((read = stream.read(buffer)) != -1) {
                total += read;
                if (total > 16384) {
                    break;
                }
                output.write(buffer, 0, read);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable error) {
            return "";
        }
    }

    private static void post(Callback callback, boolean success, int statusCode,
                             String body, String message) {
        if (callback == null) {
            return;
        }
        MAIN.post(() -> callback.onResult(success, statusCode, body, message));
    }
}

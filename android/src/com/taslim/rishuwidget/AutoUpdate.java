package com.taslim.rishuwidget;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * TRexiBook-style auto-update: on app open, check version.json online;
 * if a newer APK exists, download it in the background and open the
 * Android install screen (one Install tap — silent install is not
 * possible for a normal app). Content/settings already update online
 * via content.json; this covers the APK shell itself.
 *
 * Anti-nag rules: check at most once per 6 hours, never re-download a
 * version already downloaded complete, install prompt at most once
 * per day per version. Offline/failure is silent, app use never blocks.
 */
public final class AutoUpdate {

    public interface Status {
        void onStatus(String text);
    }

    private static final String PAGES_URL =
            "https://taslimrishu-17.github.io/rishu-widget/version.json";
    private static final String RAW_URL =
            "https://raw.githubusercontent.com/taslimrishu-17/rishu-widget/main/version.json";
    private static final long CHECK_EVERY_MS = 6L * 60 * 60 * 1000;
    private static final long PROMPT_EVERY_MS = 24L * 60 * 60 * 1000;

    private static volatile boolean running;

    private AutoUpdate() {}

    // ---- pure logic (unit-tested) ----

    static boolean shouldCheck(long now, long lastCheck) {
        return lastCheck <= 0 || now - lastCheck >= CHECK_EVERY_MS;
    }

    static boolean isNewer(int remoteCode, int currentCode) {
        return remoteCode > currentCode;
    }

    static boolean shouldPrompt(long now, long lastPrompt,
                                int code, int promptedCode) {
        if (code != promptedCode) return true;
        return lastPrompt <= 0 || now - lastPrompt >= PROMPT_EVERY_MS;
    }

    // ---- entry point ----

    public static void check(final Activity activity, final Status status) {
        if (running) return;
        final SharedPreferences prefs =
                activity.getSharedPreferences("auto_update", Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        if (!shouldCheck(now, prefs.getLong("last_check_ms", 0L))) return;
        prefs.edit().putLong("last_check_ms", now).apply();
        running = true;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    runCheck(activity, prefs, status);
                } catch (Exception ignored) {
                    // silent: offline or bad data never blocks the app
                } finally {
                    running = false;
                }
            }
        }).start();
    }

    private static void runCheck(final Activity activity,
                                 final SharedPreferences prefs,
                                 final Status status) throws Exception {
        String bust = "?t=" + System.currentTimeMillis();
        String json = downloadText(PAGES_URL + bust);
        JSONObject root = parse(json);
        if (root == null) root = parse(downloadText(RAW_URL + bust));
        if (root == null) return;
        final int remoteCode = root.optInt("versionCode", 0);
        final String apkUrl = root.optString("apkUrl", "").trim();
        final long remoteSize = root.optLong("size", 0L);
        final String remoteSha = root.optString("sha256", "").trim();
        if (remoteCode <= 0 || apkUrl.isEmpty()) return;
        if (!isNewer(remoteCode, currentVersionCode(activity))) return;

        File dir = updatesDir(activity);
        if (dir == null) return;
        final File apk = new File(dir, "Rishu-Widget-v" + remoteCode + ".apk");
        boolean complete = apk.isFile() && apk.length() > 0
                && prefs.getInt("downloaded_code", 0) == remoteCode
                && (remoteSize <= 0 || apk.length() == remoteSize)
                && (remoteSha.isEmpty() || remoteSha.equalsIgnoreCase(sha256(apk)));
        if (!complete) {
            post(status, "Downloading new version…");
            File part = new File(dir, apk.getName() + ".part");
            if (!downloadFile(apkUrl, part)) { post(status, ""); return; }
            if (remoteSize > 0 && part.length() != remoteSize) {
                part.delete(); post(status, ""); return;
            }
            if (!remoteSha.isEmpty()
                    && !remoteSha.equalsIgnoreCase(sha256(part))) {
                part.delete(); post(status, ""); return;
            }
            if (apk.exists()) apk.delete();
            if (!part.renameTo(apk)) { post(status, ""); return; }
            prefs.edit().putInt("downloaded_code", remoteCode).apply();
        }

        long now = System.currentTimeMillis();
        if (!shouldPrompt(now, prefs.getLong("last_prompt_ms", 0L),
                remoteCode, prefs.getInt("prompted_code", 0))) {
            post(status, "New version ready");
            return;
        }
        prefs.edit()
                .putLong("last_prompt_ms", now)
                .putInt("prompted_code", remoteCode)
                .apply();
        post(status, "New version ready");
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override public void run() {
                if (!activity.isFinishing()) promptInstall(activity, apk);
            }
        });
    }

    private static void promptInstall(final Activity activity, final File apk) {
        if (Build.VERSION.SDK_INT >= 26
                && !activity.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(activity)
                    .setMessage("A new version is available. Allow install once, "
                            + "then it installs when you open the app.")
                    .setPositiveButton("Allow",
                            new DialogInterface.OnClickListener() {
                                @Override public void onClick(
                                        DialogInterface d, int w) {
                                    try {
                                        activity.startActivity(new Intent(
                                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                                Uri.parse("package:"
                                                        + activity.getPackageName())));
                                    } catch (Exception ignored) {}
                                }
                            })
                    .setNegativeButton("Later", null)
                    .show();
            return;
        }
        Uri uri = Uri.parse("content://com.taslim.rishuwidget.fileprovider/"
                + apk.getName());
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            activity.startActivity(intent);
        } catch (Exception ignored) {}
    }

    // ---- helpers ----

    static File updatesDir(Context ctx) {
        File base = ctx.getExternalFilesDir(null);
        if (base == null) base = ctx.getCacheDir();
        if (base == null) return null;
        File dir = new File(base, "updates");
        if (!dir.exists()) dir.mkdirs();
        return dir.isDirectory() ? dir : null;
    }

    private static int currentVersionCode(Context ctx) {
        try {
            PackageInfo info = ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= 28) {
                return (int) info.getLongVersionCode();
            }
            return info.versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return Integer.MAX_VALUE; // never prompt on unknown state
        }
    }

    private static JSONObject parse(String json) {
        if (json == null) return null;
        try {
            return new JSONObject(json);
        } catch (Exception e) {
            return null;
        }
    }

    private static void post(final Status status, final String text) {
        if (status == null) return;
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override public void run() { status.onStatus(text); }
        });
    }

    private static String downloadText(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("Cache-Control", "no-cache");
            conn.setRequestProperty("User-Agent", "RishuWidget");
            if (conn.getResponseCode() != 200) return null;
            BufferedReader reader = new BufferedReader(new InputStreamReader(
                    conn.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            char[] buf = new char[4096];
            int n;
            while ((n = reader.read(buf)) > 0) {
                b.append(buf, 0, n);
                if (b.length() > 256 * 1024) return null;
            }
            reader.close();
            return b.toString();
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static boolean downloadFile(String urlStr, File dest) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(60000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "RishuWidget");
            if (conn.getResponseCode() != 200) return false;
            InputStream in = conn.getInputStream();
            FileOutputStream out = new FileOutputStream(dest);
            byte[] buf = new byte[16384];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                total += n;
                if (total > 100L * 1024 * 1024) {
                    out.close(); in.close(); dest.delete();
                    return false;
                }
            }
            out.close();
            in.close();
            return total > 0;
        } catch (Exception e) {
            dest.delete();
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String sha256(File file) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            InputStream in = new FileInputStream(file);
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            in.close();
            StringBuilder b = new StringBuilder();
            for (byte v : md.digest()) b.append(String.format("%02x", v));
            return b.toString();
        } catch (Exception e) {
            return "";
        }
    }
}

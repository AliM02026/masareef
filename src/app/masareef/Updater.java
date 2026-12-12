package app.masareef;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/**
 * Checks the app's GitHub repository for a newer version and installs it.
 * This is the ONLY network access in the app: it downloads two files from GitHub and sends nothing about you.
 * Android only accepts the update if it is signed with the same key as the installed app.
 */
public class Updater {
    static final String REPO_RAW = "https://raw.githubusercontent.com/AliM02026/masareef/main/";
    static final String LATEST = REPO_RAW + "releases/latest.json";

    public static int currentCode(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode; } catch (Exception e) { return 0; }
    }

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(30000);
        h.setUseCaches(false);
        h.setRequestProperty("Cache-Control", "no-cache");
        return h;
    }

    /** Returns the latest.json object if it is newer than the installed version, or null. Throws on network errors. */
    public static JSONObject check(Context c) throws Exception {
        HttpURLConnection h = open(LATEST + "?t=" + System.currentTimeMillis());
        try {
            if (h.getResponseCode() != 200) throw new Exception("HTTP " + h.getResponseCode());
            InputStream in = h.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0 && bo.size() < 100000) bo.write(buf, 0, n);
            JSONObject o = new JSONObject(bo.toString("UTF-8"));
            String apk = o.optString("apk");
            if (!apk.startsWith(REPO_RAW)) throw new Exception("Unexpected download address");
            return o.optInt("versionCode") > currentCode(c) ? o : null;
        } finally {
            h.disconnect();
        }
    }

    public interface Progress { void on(int percent); }

    /** Downloads the APK, checks its SHA-256 against latest.json, and opens Android's installer. */
    public static void downloadAndInstall(Context c, JSONObject o, Progress p) throws Exception {
        String apk = o.getString("apk");
        if (!apk.startsWith(REPO_RAW)) throw new Exception("Unexpected download address");
        File dir = new File(c.getCacheDir(), "updates");
        dir.mkdirs();
        File f = new File(dir, "masareef.apk");
        HttpURLConnection h = open(apk);
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try {
            if (h.getResponseCode() != 200) throw new Exception("HTTP " + h.getResponseCode());
            int len = h.getContentLength();
            InputStream in = h.getInputStream();
            FileOutputStream out = new FileOutputStream(f);
            byte[] buf = new byte[16384];
            int n, got = 0, last = -1;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                md.update(buf, 0, n);
                got += n;
                int pct = len > 0 ? got * 100 / len : -1;
                if (pct != last) { last = pct; p.on(pct); }
            }
            out.close();
        } finally {
            h.disconnect();
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : md.digest()) hex.append(String.format("%02x", b));
        String want = o.optString("sha256");
        if (want.length() > 0 && !want.equalsIgnoreCase(hex.toString())) {
            f.delete();
            throw new Exception("Download was damaged, please try again");
        }
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(Uri.parse("content://" + ApkProvider.AUTHORITY + "/masareef.apk"), "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
    }
}

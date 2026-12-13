package app.masareef;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int REQ_SMS = 1;
    private static final int REQ_EXPORT = 2;

    private WebView web;
    private Repo repo;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        repo = new Repo(this);
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#F3F5FB"));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowContentAccess(false);
        s.setBlockNetworkLoads(true); // belt and braces: the app has no INTERNET permission anyway
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                return !url.startsWith("file:///android_asset/");
            }
        });
        web.setWebChromeClient(new WebChromeClient());
        web.addJavascriptInterface(new Bridge(), "Android");
        web.loadUrl("file:///android_asset/index.html");
        setContentView(web);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.evaluateJavascript("window.onResumeApp && onResumeApp()", null);
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.goBack ? goBack() : false", new android.webkit.ValueCallback<String>() {
            public void onReceiveValue(String handled) {
                if (!"true".equals(handled)) MainActivity.super.onBackPressed();
            }
        });
    }

    boolean hasSmsPermission() {
        return Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code == REQ_SMS) web.evaluateJavascript("onPermission(" + hasSmsPermission() + ")", null);
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        if (code == REQ_EXPORT && result == RESULT_OK && data != null && data.getData() != null) {
            final Uri uri = data.getData();
            new Thread(new Runnable() {
                public void run() {
                    boolean ok = false;
                    try {
                        OutputStream os = getContentResolver().openOutputStream(uri);
                        os.write(repo.csv().getBytes("UTF-8"));
                        os.close();
                        ok = true;
                    } catch (Exception ignored) { }
                    final boolean done = ok;
                    ui.post(new Runnable() {
                        public void run() { web.evaluateJavascript("toast(" + JSONObject.quote(done ? "Exported" : "Export failed") + ")", null); }
                    });
                }
            }).start();
        }
    }

    private void js(final String code) {
        ui.post(new Runnable() {
            public void run() { web.evaluateJavascript(code, null); }
        });
    }

    /** Methods the HTML interface calls. Everything stays inside this app's private storage. */
    class Bridge {
        @JavascriptInterface
        public boolean hasPermission() { return hasSmsPermission(); }

        @JavascriptInterface
        public void requestPermission() {
            ui.post(new Runnable() {
                public void run() {
                    if (Build.VERSION.SDK_INT >= 23)
                        requestPermissions(new String[]{Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS}, REQ_SMS);
                }
            });
        }

        @JavascriptInterface
        public void openAppSettings() {
            ui.post(new Runnable() {
                public void run() {
                    Intent i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()));
                    startActivity(i);
                }
            });
        }

        /** Runs the inbox scan in the background and calls onSynced(count) in the page. */
        @JavascriptInterface
        public void sync(final boolean full) {
            new Thread(new Runnable() {
                public void run() {
                    int n;
                    if (full) { repo.rescanAll(); n = -1; } else n = repo.sync().size();
                    js("onSynced(" + n + ")");
                }
            }).start();
        }

        @JavascriptInterface
        public String transactions() { return repo.allTx(); }

        @JavascriptInterface
        public String categories() { return repo.categories(); }

        @JavascriptInterface
        public void addCategory(String name, String kind, String color) { repo.addCategory(name, kind, color); }

        @JavascriptInterface
        public String rules() { return repo.rulesJson(); }

        @JavascriptInterface
        public void deleteRule(long id) { repo.deleteRule(id); }

        @JavascriptInterface
        public int setCategory(long id, String cat, boolean all) { return repo.setCategory(id, cat, all); }

        @JavascriptInterface
        public void setNote(long id, String note) { repo.setNote(id, note); }

        @JavascriptInterface
        public int setAlias(long id, String name, boolean all) { return repo.setAlias(id, name, all); }

        @JavascriptInterface
        public String senders() { return repo.db().getSetting("senders", "BSF"); }

        @JavascriptInterface
        public void setSenders(String s) {
            repo.db().setSetting("senders", s);
            sync(true);
        }

        @JavascriptInterface
        public String getSetting(String k, String def) { return repo.db().getSetting(k, def); }

        @JavascriptInterface
        public void setSetting(String k, String v) { repo.db().setSetting(k, v); }

        @JavascriptInterface
        public void exportCsv() {
            ui.post(new Runnable() {
                public void run() {
                    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("text/csv");
                    i.putExtra(Intent.EXTRA_TITLE, "masareef-" + new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()) + ".csv");
                    try { startActivityForResult(i, REQ_EXPORT); } catch (Exception e) { js("toast('No file picker available')"); }
                }
            });
        }

        private JSONObject pending;

        /** Checks GitHub for a newer version; calls onUpdate(info or null, manual, error) in the page. */
        @JavascriptInterface
        public void checkUpdate(final boolean manual) {
            if (!manual) {
                long last = 0;
                try { last = Long.parseLong(repo.db().getSetting("update_checked", "0")); } catch (Exception ignored) { }
                if (System.currentTimeMillis() - last < 6 * 3600 * 1000L) return;
            }
            new Thread(new Runnable() {
                public void run() {
                    String info = "null", err = "null";
                    try {
                        JSONObject o = Updater.check(MainActivity.this);
                        repo.db().setSetting("update_checked", String.valueOf(System.currentTimeMillis()));
                        pending = o;
                        if (o != null) info = o.toString();
                    } catch (Exception e) {
                        err = JSONObject.quote(String.valueOf(e.getMessage()));
                    }
                    js("onUpdate(" + info + "," + manual + "," + err + ")");
                }
            }).start();
        }

        @JavascriptInterface
        public void installUpdate() {
            final JSONObject o = pending;
            if (o == null) return;
            new Thread(new Runnable() {
                public void run() {
                    try {
                        Updater.downloadAndInstall(MainActivity.this, o, new Updater.Progress() {
                            public void on(int pct) { js("onUpdateProgress(" + pct + ")"); }
                        });
                        js("onUpdateProgress(101)");
                    } catch (Exception e) {
                        js("onUpdateProgress(-1);toast(" + JSONObject.quote("Update failed: " + e.getMessage()) + ")");
                    }
                }
            }).start();
        }

        @JavascriptInterface
        public void shareReport() {
            new Thread(new Runnable() {
                public void run() {
                    final String text = repo.report(version());
                    ui.post(new Runnable() {
                        public void run() {
                            Intent i = new Intent(Intent.ACTION_SEND);
                            i.setType("text/plain");
                            i.putExtra(Intent.EXTRA_SUBJECT, "Masareef report");
                            i.putExtra(Intent.EXTRA_TEXT, text);
                            startActivity(Intent.createChooser(i, "Send report to Claude"));
                        }
                    });
                }
            }).start();
        }

        @JavascriptInterface
        public String version() {
            try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
        }
    }
}

package com.mahmoud.daftari;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.provider.Settings;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Insets;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.common.api.Scope;

import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.GetCredentialException;
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * دفتري — the whole app (HTML/JS in assets/www) runs inside this WebView.
 * The page talks to Android through window.DaftariNative (class Bridge below).
 */
public class MainActivity extends Activity {

    static final String HOST = "appassets.androidplatform.net";
    static final String START = "https://" + HOST + "/www/index.html";
    static final String DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.appdata";
    static final int BRAND = 0xFF0C3B3A;
    // Firebase "Web client" (from google-services.json); the ID token is issued for it
    static final String WEB_CLIENT_ID = "539562884900-16omjdoeg9h6l95sfjem3n9i5tale3lb.apps.googleusercontent.com";

    static final int RC_FILE = 11, RC_AUTH = 12, RC_CONTACTS = 13, RC_NOTIF = 14, RC_MIC = 15;
    SpeechRecognizer mic;

    WebView web;
    FrameLayout root;
    View topBar;
    final Handler ui = new Handler(Looper.getMainLooper());
    volatile boolean ready = false;
    ValueCallback<Uri[]> fileCb;
    Uri camUri;
    String pendContacts, pendNotif;
    volatile String pendShortcut;
    OnBackInvokedCallback backCb;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        final Window w = getWindow();

        // Android 12+ always shows a system splash. Its icon is a plain brand-colored square (invisible on
        // the brand background); we hold it until the page is ready so the page's animated opening
        // (logo + loading bar) is the first thing you actually see.
        if (Build.VERSION.SDK_INT >= 31) {
            final View content = findViewById(android.R.id.content);
            content.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    if (ready) {
                        content.getViewTreeObserver().removeOnPreDrawListener(this);
                        return true;
                    }
                    return false;
                }
            });
            ui.postDelayed(() -> ready = true, 2500);
        }

        // draw behind the system bars, we pad the content ourselves
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            if (w.getInsetsController() != null) w.getInsetsController().setSystemBarsAppearance(0,
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        } else {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        if (Build.VERSION.SDK_INT >= 29) {
            w.setNavigationBarContrastEnforced(false);
            w.setStatusBarContrastEnforced(false);
        }

        root = new FrameLayout(this);
        root.setBackgroundColor(BRAND);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        topBar = new View(this);
        topBar.setBackgroundColor(BRAND);
        col.addView(topBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0));
        web = new WebView(this);
        web.setBackgroundColor(BRAND);
        col.addView(web, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

        root.setOnApplyWindowInsetsListener((v, ins) -> {
            int t, b, l, r;
            if (Build.VERSION.SDK_INT >= 30) {
                Insets s = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                Insets im = ins.getInsets(WindowInsets.Type.ime());
                t = s.top; l = s.left; r = s.right; b = Math.max(s.bottom, im.bottom);
            } else {
                t = ins.getSystemWindowInsetTop(); l = ins.getSystemWindowInsetLeft();
                r = ins.getSystemWindowInsetRight(); b = ins.getSystemWindowInsetBottom();
            }
            ViewGroup.LayoutParams lp = topBar.getLayoutParams();
            if (lp.height != t) { lp.height = t; topBar.setLayoutParams(lp); }
            root.setPadding(l, 0, r, b);
            if (Build.VERSION.SDK_INT >= 30) return WindowInsets.CONSUMED;
            return ins.consumeSystemWindowInsets();
        });

        setupWeb();
        takeIntent(getIntent());
        if (BuildConfig.SELF_UPDATE) {   // store builds get updates from the store
            UpdJob.ensure(this);
            UpdJob.channel(this);
            Push.subscribe(this);
        }

        if (Build.VERSION.SDK_INT >= 33) {
            backCb = this::handleBack;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCb);
        }

        if (saved != null) web.restoreState(saved);
        if (web.getUrl() == null) web.loadUrl(START);

        maybeBlockForUpdate();
        checkUpdate(true);
    }

    // ---------- forced updates ----------
    // The newest version is announced in version.json on the site. If it is newer than this app,
    // a screen that can't be closed asks to update; the APK is downloaded and installed from inside the app.
    String verUrl() { return getString(R.string.upd_json); }
    static final String DOWNLOAD_PAGE = "https://mahmoudbassiuoni.github.io/download.html";
    Dialog updDlg;
    boolean updPendingPermission = false, updDownloading = false;
    long updLastCheck = 0;

    SharedPreferences appPrefs() { return getSharedPreferences("app", MODE_PRIVATE); }

    long myVersionCode() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) {
            return Long.MAX_VALUE;
        }
    }

    static String readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) bo.write(b, 0, n);
        return new String(bo.toByteArray(), StandardCharsets.UTF_8);
    }

    void checkUpdate(boolean force) {
        if (!BuildConfig.SELF_UPDATE) return;
        long now = System.currentTimeMillis();
        if (!force && now - updLastCheck < 5 * 60_000L) return;
        updLastCheck = now;
        new Thread(() -> {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(verUrl() + "?t=" + now).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                c.setUseCaches(false);
                if (c.getResponseCode() != 200) return;
                String body = readAll(c.getInputStream());
                JSONObject j = new JSONObject(body);
                if (j.optLong("code", 0) <= 0) return;
                appPrefs().edit().putString("upd", body).apply();
                ui.post(this::maybeBlockForUpdate);
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.disconnect();
            }
        }).start();
    }

    void maybeBlockForUpdate() {
        if (!BuildConfig.SELF_UPDATE) return;
        String b = appPrefs().getString("upd", null);
        if (b == null || isFinishing()) return;
        try {
            JSONObject j = new JSONObject(b);
            if (j.optLong("code", 0) <= myVersionCode()) {
                if (updDlg != null) { updDlg.dismiss(); updDlg = null; }
                return;
            }
            showUpdate(j);
        } catch (Exception ignored) { }
    }

    TextView updStatus, updBtn;
    ProgressBar updBar;
    File updFile;
    String updUrl;
    boolean updPreview = false;

    int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    GradientDrawable roundBg(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(r));
        return g;
    }

    TextView label(String t, float sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setGravity(Gravity.CENTER);
        return v;
    }

    LinearLayout.LayoutParams lp(int w, int h, int top) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(w, h);
        l.topMargin = dp(top);
        return l;
    }

    // a full-screen card in the app's own look (dark green, gold, rounded); it can't be dismissed
    void showUpdate(JSONObject j) {
        if (updDlg != null && updDlg.isShowing()) return;
        updUrl = j.optString("url", "https://mahmoudbassiuoni.github.io/daftari.apk");
        String notes = j.optString("notes", "").trim();
        final int GOLD = 0xFFFFCF5A, WHITE = 0xFFFFFFFF;

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setPadding(dp(24), dp(28), dp(24), dp(16));
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF17605D, 0xFF0C3B3A});
        bg.setCornerRadius(dp(30));
        bg.setStroke(dp(1), 0x33FFCF5A);
        card.setBackground(bg);
        card.setElevation(dp(12));

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.mipmap.ic_launcher);
        icon.setBackground(roundBg(0x1AFFFFFF, 26));
        icon.setPadding(dp(10), dp(10), dp(10), dp(10));
        card.addView(icon, lp(dp(84), dp(84), 0));

        TextView title = label("تحديث جديد ✨", 22, WHITE, true);
        card.addView(title, lp(-2, -2, 16));

        TextView chip = label("الإصدار " + j.optString("name", ""), 13, GOLD, true);
        chip.setBackground(roundBg(0x26FFCF5A, 20));
        chip.setPadding(dp(14), dp(5), dp(14), dp(5));
        card.addView(chip, lp(-2, -2, 8));

        if (!notes.isEmpty()) {
            TextView n = label(notes, 14.5f, 0xE6FFFFFF, false);
            n.setGravity(Gravity.START);
            n.setTextDirection(View.TEXT_DIRECTION_RTL);
            n.setLineSpacing(dp(4), 1f);
            n.setBackground(roundBg(0x14FFFFFF, 18));
            n.setPadding(dp(16), dp(14), dp(16), dp(14));
            card.addView(n, lp(-1, -2, 18));
        }

        TextView sub = label("لازم تحدّث عشان تكمّل · بياناتك مش هتتمسح", 13, 0xB3FFFFFF, false);
        card.addView(sub, lp(-1, -2, 14));

        updBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        updBar.setMax(100);
        updBar.setProgressTintList(ColorStateList.valueOf(GOLD));
        updBar.setProgressBackgroundTintList(ColorStateList.valueOf(0x40FFFFFF));
        updBar.setVisibility(View.GONE);
        card.addView(updBar, lp(-1, dp(8), 16));

        updStatus = label("", 13, GOLD, false);
        updStatus.setVisibility(View.GONE);
        card.addView(updStatus, lp(-1, -2, 8));

        updBtn = label("حدّث دلوقتي", 16, 0xFF0C3B3A, true);
        updBtn.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33000000), roundBg(GOLD, 18), null));
        updBtn.setPadding(0, dp(15), 0, dp(15));
        updBtn.setOnClickListener(v -> {
            if (updPreview) { updState("ده شكل التحميل… ٤٥٪", 45, false, null); return; }
            if (updFile != null && updFile.exists() && !updDownloading) installApk(updFile);
            else startUpdateDownload(updUrl);
        });
        card.addView(updBtn, lp(-1, -2, 20));

        TextView alt = label(updPreview ? "قفل المعاينة" : "حمّل من المتصفح", 14, 0xBFFFFFFF, false);
        alt.setPadding(0, dp(12), 0, dp(6));
        alt.setOnClickListener(v -> {
            if (updPreview) { updPreview = false; if (updDlg != null) updDlg.dismiss(); updDlg = null; }
            else openExternal(DOWNLOAD_PAGE);
        });
        card.addView(alt, lp(-1, -2, 4));

        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(22), dp(22), dp(22), dp(22));
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        wrap.addView(card, cl);

        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(wrap);
        d.setCancelable(false);
        d.setCanceledOnTouchOutside(false);
        Window dw = d.getWindow();
        if (dw != null) {
            dw.setBackgroundDrawable(new ColorDrawable(0));
            dw.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dw.setDimAmount(0.7f);
        }
        d.setOnKeyListener((x, key, ev) -> {
            if (key == android.view.KeyEvent.KEYCODE_BACK && ev.getAction() == android.view.KeyEvent.ACTION_UP) { moveTaskToBack(true); return true; }
            return false;
        });
        updDlg = d;
        d.show();
        card.setAlpha(0f);
        card.setScaleX(0.9f);
        card.setScaleY(0.9f);
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(280).setInterpolator(new DecelerateInterpolator()).start();
    }

    // pct: 0..100 shows the bar, -1 hides it; busy dims the button while downloading
    void updState(String msg, int pct, boolean busy, String btnText) {
        ui.post(() -> {
            if (updStatus == null) return;
            updStatus.setText(msg);
            updStatus.setVisibility(msg == null || msg.isEmpty() ? View.GONE : View.VISIBLE);
            updBar.setVisibility(pct < 0 ? View.GONE : View.VISIBLE);
            if (pct >= 0) updBar.setProgress(pct);
            updBtn.setEnabled(!busy);
            updBtn.setAlpha(busy ? 0.6f : 1f);
            if (btnText != null) updBtn.setText(btnText);
        });
    }

    void updMsg(String m) { updState(m, -1, false, null); }

    void startUpdateDownload(String url) {
        if (updDownloading) return;
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            updPendingPermission = true;
            toast("اسمح لدفتري يثبّت التحديث، وبعدين ارجع");
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                openExternal(DOWNLOAD_PAGE);
            }
            return;
        }
        updDownloading = true;
        updState("بيحمّل التحديث… ٠٪", 0, true, "بيحمّل…");
        new Thread(() -> {
            HttpURLConnection c = null;
            try {
                File dir = new File(getCacheDir(), "share");
                if (!dir.exists()) dir.mkdirs();
                File f = new File(dir, "daftari-update.apk");
                c = (HttpURLConnection) new URL(url + (url.contains("?") ? "&" : "?") + "t=" + System.currentTimeMillis()).openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                c.setUseCaches(false);
                if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
                long total = c.getContentLengthLong(), got = 0;
                int lastPct = -1;
                try (InputStream in = c.getInputStream(); FileOutputStream os = new FileOutputStream(f)) {
                    byte[] b = new byte[16384];
                    int n;
                    while ((n = in.read(b)) > 0) {
                        os.write(b, 0, n);
                        got += n;
                        if (total > 0) {
                            int pct = (int) (got * 100 / total);
                            if (pct != lastPct) { lastPct = pct; updState("بيحمّل التحديث… " + toArabicDigits(pct) + "٪", pct, true, null); }
                        }
                    }
                }
                updDownloading = false;
                updFile = f;
                updState("خلص التحميل ✅ دوس «تحديث» في الشاشة اللي هتظهر", 100, false, "ثبّت التحديث");
                ui.post(() -> installApk(f));
            } catch (Exception e) {
                updDownloading = false;
                updState("مقدرتش أحمّل التحديث. اتأكد إن النت شغال وجرّب تاني", -1, false, "جرّب تاني");
            } finally {
                if (c != null) c.disconnect();
            }
        }).start();
    }

    void installApk(File f) {
        try {
            Uri u = Uri.parse("content://" + ShareProvider.AUTH + "/share/" + Uri.encode(f.getName()));
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(u, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            updMsg("مقدرتش أفتح شاشة التثبيت. دوس «حمّل من المتصفح».");
        }
    }

    static String toArabicDigits(int n) {
        String s = String.valueOf(n);
        StringBuilder b = new StringBuilder();
        for (char ch : s.toCharArray()) b.append(ch >= '0' && ch <= '9' ? (char) ('٠' + (ch - '0')) : ch);
        return b.toString();
    }

    void setupWeb() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setTextZoom(100);
        s.setSupportZoom(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setSupportMultipleWindows(false);
        s.setUserAgentString(s.getUserAgentString() + " DaftariApp/2");
        s.setGeolocationEnabled(false);
        if (Build.VERSION.SDK_INT >= 26) s.setSafeBrowsingEnabled(true);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.addJavascriptInterface(new Bridge(), "DaftariNative");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (!HOST.equals(u.getHost())) return null;
                String path = u.getPath() == null ? "" : u.getPath();
                if (!path.startsWith("/www/")) return notFound();
                String asset = "www/" + path.substring(5);
                if (asset.endsWith("/")) asset += "index.html";
                if (asset.contains("..")) return notFound();
                try {
                    InputStream in = getAssets().open(asset);
                    WebResourceResponse res = new WebResourceResponse(mimeOf(asset), mimeOf(asset).startsWith("text/") || asset.endsWith(".js") ? "utf-8" : null, in);
                    res.setResponseHeaders(Collections.singletonMap("Cache-Control", "no-cache"));
                    return res;
                } catch (Exception e) {
                    return notFound();
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (HOST.equals(u.getHost())) return false;
                openExternal(u.toString());
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                ui.postDelayed(() -> ready = true, 60);
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                // the page crashed / was killed to free memory: rebuild the activity instead of crashing the app
                recreate();
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                camUri = null;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                try {
                    if (p.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                } catch (Exception ignored) { }
                Intent chooser = Intent.createChooser(i, "اختار الملف");
                boolean wantsImage = false;
                try {
                    for (String t : p.getAcceptTypes()) if (t != null && t.startsWith("image")) wantsImage = true;
                } catch (Exception ignored) { }
                if (wantsImage) {
                    try {
                        java.io.File dir = new java.io.File(getCacheDir(), "share");
                        dir.mkdirs();
                        java.io.File f = new java.io.File(dir, "cam_" + System.currentTimeMillis() + ".jpg");
                        f.createNewFile();
                        camUri = Uri.parse("content://" + ShareProvider.AUTH + "/" + f.getName());
                        Intent cam = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
                        cam.putExtra(MediaStore.EXTRA_OUTPUT, camUri);
                        cam.setClipData(android.content.ClipData.newRawUri("", camUri));
                        cam.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        if (cam.resolveActivity(getPackageManager()) != null)
                            chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{cam});
                        else camUri = null;
                    } catch (Exception e) { camUri = null; }
                }
                try {
                    startActivityForResult(chooser, RC_FILE);
                } catch (ActivityNotFoundException e) {
                    fileCb = null;
                    return false;
                }
                return true;
            }
        });
    }

    static WebResourceResponse notFound() {
        WebResourceResponse r = new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
        r.setStatusCodeAndReasonPhrase(404, "Not Found");
        return r;
    }

    static String mimeOf(String name) {
        String n = name.toLowerCase();
        if (n.endsWith(".html")) return "text/html";
        if (n.endsWith(".js")) return "application/javascript";
        if (n.endsWith(".css")) return "text/css";
        if (n.endsWith(".json") || n.endsWith(".webmanifest")) return "application/json";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".svg")) return "image/svg+xml";
        if (n.endsWith(".woff2")) return "font/woff2";
        if (n.endsWith(".woff")) return "font/woff";
        return "application/octet-stream";
    }

    // ---------- home-screen shortcuts (long-press the icon) ----------
    String pendShare = null;

    void takeIntent(Intent i) {
        if (i != null && "com.mahmoud.daftari.SHORTCUT".equals(i.getAction())) pendShortcut = i.getStringExtra("kind");
        // a bank SMS shared to Daftari from the Messages app
        if (i != null && Intent.ACTION_SEND.equals(i.getAction())) {
            CharSequence t = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
            if (t != null && t.length() > 0) pendShare = t.toString();
        }
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        takeIntent(i);
        if (ready && pendShare != null) js("window.__shareIn&&window.__shareIn()");
        if (ready && pendShortcut != null) {
            String k = pendShortcut;
            pendShortcut = null;
            js("window.__shortcut&&window.__shortcut(" + JSONObject.quote(k) + ")");
        }
    }

    // ---------- back button ----------
    void handleBack() {
        web.evaluateJavascript("(window.__back&&window.__back())?1:0", v -> {
            if (!"1".equals(v)) moveTaskToBack(true);
        });
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        handleBack();
    }

    // ---------- lifecycle ----------
    @Override
    protected void onPause() {
        super.onPause();
        micKill();
        if (rec != null) { recDrop(); micEv("done", ""); }
        NotiL.live = null;
        UpdJob.live = null;
        web.evaluateJavascript("window.__persist&&window.__persist()", null);
        web.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        maybeBlockForUpdate();
        checkUpdate(false);
        web.evaluateJavascript("window.__bankPull&&window.__bankPull()", null);
        // app on screen: record bank messages the moment they arrive
        NotiL.live = () -> ui.post(() -> { if (web != null) web.evaluateJavascript("window.__bankPull&&window.__bankPull()", null); });
        NotiL.clearNote(this);
        try { NotiL.rebind(this); } catch (Throwable ignored) { }
        if (BuildConfig.SELF_UPDATE) UpdJob.live = () -> ui.post(() -> { appPrefs(); maybeBlockForUpdate(); });
        if (BuildConfig.SELF_UPDATE && updPendingPermission && (Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls())) {
            updPendingPermission = false;
            try {
                String url = new JSONObject(appPrefs().getString("upd", "{}")).optString("url", "https://mahmoudbassiuoni.github.io/daftari.apk");
                startUpdateDownload(url);
            } catch (Exception ignored) { }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    protected void onDestroy() {
        if (Build.VERSION.SDK_INT >= 33 && backCb != null)
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCb);
        micKill();
        web.destroy();
        super.onDestroy();
    }

    // ---------- voice input (speech to text, Egyptian Arabic) ----------
    // Dictation stays open until the user taps stop: on silence or no-match the recognizer is restarted.
    // The recognizer's own beep is muted while dictating; the page plays its own soft tick.
    boolean micOn, micPlain;
    long micRmsAt;
    final java.util.ArrayList<Integer> micMuted = new java.util.ArrayList<>();

    void micEv(String ev, String text) {
        js("window.__mic&&window.__mic(" + JSONObject.quote(ev) + "," + JSONObject.quote(text == null ? "" : text) + ")");
    }

    void micMute(boolean on) {
        if (Build.VERSION.SDK_INT < 23) return;
        android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        if (am == null) return;
        if (on) {
            if (!micMuted.isEmpty()) return;
            for (int st : new int[]{android.media.AudioManager.STREAM_NOTIFICATION, android.media.AudioManager.STREAM_SYSTEM, android.media.AudioManager.STREAM_MUSIC}) {
                try { if (!am.isStreamMute(st)) { am.adjustStreamVolume(st, android.media.AudioManager.ADJUST_MUTE, 0); micMuted.add(st); } } catch (Exception ignored) { }
            }
        } else {
            for (int st : micMuted) { try { am.adjustStreamVolume(st, android.media.AudioManager.ADJUST_UNMUTE, 0); } catch (Exception ignored) { } }
            micMuted.clear();
        }
    }

    void micDrop() {
        if (mic != null) { try { mic.cancel(); mic.destroy(); } catch (Exception ignored) { } mic = null; }
    }

    void micKill() {
        micOn = false;
        micDrop();
        micMute(false);
    }

    // ---------- voice note for the assistant (the recording goes to Gemini with the user's own key) ----------
    android.media.MediaRecorder rec;
    boolean pendRec;
    java.io.File recFile;
    final Runnable recTick = new Runnable() {
        @Override public void run() {
            if (rec == null) return;
            try {
                double level = Math.min(10, Math.sqrt(rec.getMaxAmplitude() / 32767.0) * 14 - 1);
                micEv("rms", String.valueOf(Math.round(level * 10) / 10f));
            } catch (Exception ignored) { }
            ui.postDelayed(this, 90);
        }
    };

    void recStart() {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendRec = true;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, RC_MIC);
            return;
        }
        recGo();
    }

    @SuppressWarnings("deprecation")
    void recGo() {
        micKill();
        recDrop();
        try {
            recFile = new java.io.File(getCacheDir(), "voice.aac");
            android.media.MediaRecorder r = Build.VERSION.SDK_INT >= 31 ? new android.media.MediaRecorder(this) : new android.media.MediaRecorder();
            rec = r;
            r.setAudioSource(android.media.MediaRecorder.AudioSource.MIC);
            r.setOutputFormat(android.media.MediaRecorder.OutputFormat.AAC_ADTS);
            r.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC);
            r.setAudioSamplingRate(16000);
            r.setAudioChannels(1);
            r.setAudioEncodingBitRate(32000);
            r.setMaxDuration(120_000);
            r.setOnInfoListener((mr, what, extra) -> {
                if (what == android.media.MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) ui.post(this::recStop);
            });
            r.setOutputFile(recFile.getAbsolutePath());
            r.prepare();
            r.start();
            micEv("ready", "");
            ui.postDelayed(recTick, 90);
        } catch (Exception e) {
            recDrop();
            micEv("err", "0");
        }
    }

    void recStop() {
        if (rec == null) { pendRec = false; micEv("done", ""); return; }
        try {
            rec.stop();
            byte[] b = new byte[(int) recFile.length()];
            try (java.io.FileInputStream in = new java.io.FileInputStream(recFile)) {
                int off = 0, n;
                while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
            }
            recDrop();
            micEv("audio", Base64.encodeToString(b, Base64.NO_WRAP));
        } catch (Exception e) {   // stopped too quickly: nothing was recorded
            recDrop();
            micEv("done", "");
        }
    }

    void recDrop() {
        ui.removeCallbacks(recTick);
        if (rec != null) {
            try { rec.stop(); } catch (Exception ignored) { }
            try { rec.release(); } catch (Exception ignored) { }
            rec = null;
        }
        if (recFile != null) { recFile.delete(); recFile = null; }
    }

    void micStart() {
        pendRec = false;
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, RC_MIC);
            return;
        }
        micGo();
    }

    void micGo() {
        micDrop();
        micPlain = false;
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { micKill(); micEv("na", ""); return; }
        micOn = true;
        micMute(true);
        micListen();
    }

    void micRestart(long delay) {
        micDrop();
        ui.postDelayed(() -> { if (micOn && mic == null) micListen(); }, delay);
    }

    void micListen() {
        try {
            mic = SpeechRecognizer.createSpeechRecognizer(this);
            mic.setRecognitionListener(new RecognitionListener() {
                String best(Bundle b) {
                    java.util.ArrayList<String> r = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    return r == null || r.isEmpty() ? "" : r.get(0);
                }
                @Override public void onReadyForSpeech(Bundle p) { micEv("ready", ""); }
                @Override public void onBeginningOfSpeech() { }
                @Override public void onRmsChanged(float v) {
                    long now = android.os.SystemClock.uptimeMillis();
                    if (micOn && now - micRmsAt >= 80) { micRmsAt = now; micEv("rms", String.valueOf(Math.round(v * 10) / 10f)); }
                }
                @Override public void onBufferReceived(byte[] b) { }
                @Override public void onEndOfSpeech() { }
                @Override public void onError(int code) {
                    if (micOn && (code == 12 || code == 13) && !micPlain) { micPlain = true; micRestart(60); return; }
                    if (micOn && (code == 5 || code == 6 || code == 7 || code == 8 || code == 11)) { micRestart(code == 8 ? 400 : 120); return; }
                    boolean was = micOn;
                    micKill();
                    if (was) micEv("err", String.valueOf(code)); else micEv("final", "");
                }
                @Override public void onResults(Bundle b) {
                    String t = best(b);
                    if (micOn) { if (!t.isEmpty()) micEv("seg", t); micRestart(60); }
                    else { micKill(); micEv("final", t); }
                }
                @Override public void onPartialResults(Bundle b) { String t = best(b); if (!t.isEmpty()) micEv("part", t); }
                @Override public void onEvent(int t, Bundle b) { }
            });
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-EG");
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-EG");
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            if (!micPlain) {
                // Arabic (Egypt) first, but also understand English when he speaks it (newer Android / Google speech services; others ignore these extras)
                java.util.ArrayList<String> langs = new java.util.ArrayList<>(java.util.Arrays.asList("ar-EG", "en-US"));
                i.putExtra("android.speech.extra.ENABLE_LANGUAGE_DETECTION", true);
                i.putStringArrayListExtra("android.speech.extra.LANGUAGE_DETECTION_ALLOWED_LANGUAGES", langs);
                i.putExtra("android.speech.extra.ENABLE_LANGUAGE_SWITCH", "balanced");
                i.putStringArrayListExtra("android.speech.extra.LANGUAGE_SWITCH_ALLOWED_LANGUAGES", langs);
                i.putExtra("android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES", new String[]{"en-US"});
            }
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 5000L);
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L);
            mic.startListening(i);
        } catch (Exception e) { micKill(); micEv("err", "0"); }
    }

    void micStop() {
        if (!micOn && mic == null) { micMute(false); micEv("final", ""); return; }
        micOn = false;
        if (mic != null) { try { mic.stopListening(); } catch (Exception e) { micKill(); micEv("final", ""); } }
        else { micKill(); micEv("final", ""); }
        ui.postDelayed(() -> { if (!micOn) micMute(false); }, 1500);
    }

    // ---------- helpers ----------
    void js(String code) {
        ui.post(() -> web.evaluateJavascript(code, null));
    }

    void cb(String id, String jsonValue) {
        js("window.__natCb&&window.__natCb(" + JSONObject.quote(id) + "," + jsonValue + ")");
    }

    void toast(String m) {
        ui.post(() -> Toast.makeText(this, m, Toast.LENGTH_SHORT).show());
    }

    void openExternal(String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            toast("مفيش برنامج يفتح اللينك ده");
        }
    }

    static String safeName(String n) {
        String s = n == null ? "file" : n.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        return s.isEmpty() ? "file" : s;
    }

    // ---------- Google sign-in (Drive appData) ----------
    void authorize(boolean interactive) {
        AuthorizationRequest req = AuthorizationRequest.builder()
                .setRequestedScopes(Collections.singletonList(new Scope(DRIVE_SCOPE)))
                .build();
        Identity.getAuthorizationClient(this).authorize(req)
                .addOnSuccessListener(res -> {
                    if (res.hasResolution()) {
                        if (!interactive || res.getPendingIntent() == null) { tokErr("silent"); return; }
                        try {
                            startIntentSenderForResult(res.getPendingIntent().getIntentSender(), RC_AUTH, null, 0, 0, 0);
                        } catch (Exception e) {
                            tokErr(String.valueOf(e.getMessage()));
                        }
                    } else tokOk(res.getAccessToken());
                })
                .addOnFailureListener(e -> tokErr(interactive ? String.valueOf(e.getMessage()) : "silent"));
    }

    void tokOk(String at) {
        if (at == null) { tokErr("مفيش توكن"); return; }
        js("window.__nativeTok&&window.__nativeTok(" + JSONObject.quote(at) + ",3300)");
    }

    void tokErr(String m) {
        js("window.__nativeTokErr&&window.__nativeTokErr(" + JSONObject.quote(m == null ? "" : m) + ")");
    }

    // ---------- results ----------
    @Override
    protected void onActivityResult(int rc, int result, Intent data) {
        super.onActivityResult(rc, result, data);
        if (rc == RC_FILE) {
            if (fileCb != null) {
                Uri[] r = null;
                if (result == RESULT_OK && data != null && data.getClipData() != null && data.getClipData().getItemCount() > 0
                        && (camUri == null || !camUri.equals(data.getClipData().getItemAt(0).getUri()))) {
                    int n = data.getClipData().getItemCount();
                    r = new Uri[n];
                    for (int k = 0; k < n; k++) r[k] = data.getClipData().getItemAt(k).getUri();
                } else if (result == RESULT_OK && data != null && data.getData() != null) r = new Uri[]{data.getData()};
                if (r == null && result == RESULT_OK && camUri != null) {
                    java.io.File f = new java.io.File(new java.io.File(getCacheDir(), "share"), camUri.getLastPathSegment());
                    if (f.length() > 0) r = new Uri[]{camUri};
                }
                camUri = null;
                fileCb.onReceiveValue(r);
                fileCb = null;
            }
        } else if (rc == RC_AUTH) {
            if (result != RESULT_OK) { tokErr("اتلغى"); return; }
            try {
                AuthorizationResult r = Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data);
                tokOk(r.getAccessToken());
            } catch (ApiException e) {
                tokErr(String.valueOf(e.getMessage()));
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int rc, String[] perms, int[] res) {
        super.onRequestPermissionsResult(rc, perms, res);
        boolean ok = res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
        if (rc == RC_CONTACTS && pendContacts != null) {
            String id = pendContacts; pendContacts = null;
            if (ok) readContacts(id); else cb(id, "null");
        } else if (rc == RC_MIC) {
            boolean voice = pendRec;
            pendRec = false;
            if (ok) { if (voice) recGo(); else micGo(); }
            else if (Build.VERSION.SDK_INT >= 23 && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
                    && getSharedPreferences("app", MODE_PRIVATE).getBoolean("askedMic2", false)) micEv("blocked", "");
            else { getSharedPreferences("app", MODE_PRIVATE).edit().putBoolean("askedMic2", true).apply(); micEv("perm", ""); }
        } else if (rc == RC_NOTIF && pendNotif != null) {
            String id = pendNotif; pendNotif = null;
            cb(id, JSONObject.quote(ok ? "granted" : "denied"));
        }
    }

    // ---------- contacts ----------
    void readContacts(String id) {
        new Thread(() -> {
            JSONArray out = new JSONArray();
            Set<String> seen = new HashSet<>();
            String[] proj = {ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER};
            try (Cursor c = getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, proj, null, null,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC")) {
                if (c != null) while (c.moveToNext()) {
                    String n = c.getString(0), p = c.getString(1);
                    if (n == null) n = p;
                    if (n == null) continue;
                    String k = n.trim() + "|" + (p == null ? "" : p.replaceAll("[^0-9+]", ""));
                    if (!seen.add(k)) continue;
                    JSONObject o = new JSONObject();
                    o.put("n", n.trim());
                    o.put("p", p == null ? "" : p.trim());
                    out.put(o);
                }
                cb(id, out.toString());
            } catch (Exception e) {
                cb(id, "null");
            }
        }).start();
    }

    // ---------- files ----------
    void saveFile(String id, String name, String mime, String b64) {
        String fn = safeName(name);
        byte[] bytes;
        try { bytes = Base64.decode(b64, Base64.DEFAULT); } catch (Exception e) { cb(id, "null"); return; }
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                ContentResolver cr = getContentResolver();
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, fn);
                v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/Daftari");
                Uri u = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (u == null) throw new Exception("insert");
                try (OutputStream os = cr.openOutputStream(u)) {
                    if (os == null) throw new Exception("open");
                    os.write(bytes);
                }
                cb(id, "\"saved\"");
                return;
            } catch (Exception e) {
                // fall through to share
            }
        }
        if (shareBytes(fn, mime, bytes)) cb(id, "\"shared\""); else cb(id, "null");
    }

    boolean shareBytes(String fn, String mime, byte[] bytes) {
        try {
            File dir = new File(getCacheDir(), "share");
            if (!dir.exists() && !dir.mkdirs()) return false;
            File[] old = dir.listFiles();
            if (old != null) for (File f : old) if (System.currentTimeMillis() - f.lastModified() > 3600_000L) f.delete();
            File f = new File(dir, fn);
            try (FileOutputStream os = new FileOutputStream(f)) { os.write(bytes); }
            Uri u = Uri.parse("content://" + ShareProvider.AUTH + "/share/" + Uri.encode(fn));
            Intent s = new Intent(Intent.ACTION_SEND);
            s.setType(mime == null || mime.isEmpty() ? "application/octet-stream" : mime);
            s.putExtra(Intent.EXTRA_STREAM, u);
            s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent ch = Intent.createChooser(s, fn);
            ch.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            ui.post(() -> {
                try { startActivity(ch); } catch (Exception e) { toast("مقدرتش أفتح المشاركة"); }
            });
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------- biometric ----------
    boolean hasBiometric() {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                BiometricManager bm = getSystemService(BiometricManager.class);
                return bm != null && bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS;
            }
            if (Build.VERSION.SDK_INT == 29) {
                BiometricManager bm = getSystemService(BiometricManager.class);
                return bm != null && bm.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS;
            }
            if (Build.VERSION.SDK_INT == 28)
                return getPackageManager().hasSystemFeature(PackageManager.FEATURE_FINGERPRINT);
        } catch (Exception ignored) { }
        return false;
    }

    void biometric(String id, String title) {
        if (Build.VERSION.SDK_INT < 28) { cb(id, "false"); return; }
        Executor ex = getMainExecutor();
        BiometricPrompt.Builder b = new BiometricPrompt.Builder(this)
                .setTitle(title == null || title.isEmpty() ? "دفتري" : title)
                .setNegativeButton("إلغاء", ex, (d, w) -> cb(id, "false"));
        if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK);
        try {
            b.build().authenticate(new CancellationSignal(), ex, new BiometricPrompt.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                    cb(id, "true");
                }

                @Override
                public void onAuthenticationError(int code, CharSequence msg) {
                    cb(id, "false");
                }
            });
        } catch (Exception e) {
            cb(id, "false");
        }
    }

    // ---------- notifications ----------
    String notifState() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        boolean on = nm != null && nm.areNotificationsEnabled();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            return getSharedPreferences("app", MODE_PRIVATE).getBoolean("askedNotif", false) ? "denied" : "default";
        return on ? "granted" : "denied";
    }

    /** The interface the page sees as window.DaftariNative (methods run on a background thread). */
    class Bridge {
        @JavascriptInterface public boolean isNative() { return true; }

        @JavascriptInterface public String version() { try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; } }

        @JavascriptInterface public void authorize(boolean interactive) { ui.post(() -> MainActivity.this.authorize(interactive)); }

        @JavascriptInterface public void saveFile(String id, String name, String mime, String b64) { MainActivity.this.saveFile(id, name, mime, b64); }

        @JavascriptInterface public void shareFile(String id, String name, String mime, String b64) {
            byte[] bytes;
            try { bytes = Base64.decode(b64, Base64.DEFAULT); } catch (Exception e) { cb(id, "false"); return; }
            cb(id, shareBytes(safeName(name), mime, bytes) ? "true" : "false");
        }

        @JavascriptInterface public void shareText(String text) {
            Intent s = new Intent(Intent.ACTION_SEND);
            s.setType("text/plain");
            s.putExtra(Intent.EXTRA_TEXT, text);
            ui.post(() -> {
                try { startActivity(Intent.createChooser(s, "دفتري")); } catch (Exception e) { toast("مقدرتش أفتح المشاركة"); }
            });
        }

        @JavascriptInterface public void openExternal(String url) { MainActivity.this.openExternal(url); }

        @JavascriptInterface public boolean hasBiometric() { return MainActivity.this.hasBiometric(); }

        @JavascriptInterface public void biometric(String id, String title) { ui.post(() -> MainActivity.this.biometric(id, title)); }

        @JavascriptInterface public void contacts(String id) {
            ui.post(() -> {
                if (checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) readContacts(id);
                else { pendContacts = id; requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, RC_CONTACTS); }
            });
        }

        @JavascriptInterface public boolean selfUpdate() { return BuildConfig.SELF_UPDATE; }

        @JavascriptInterface public void previewUpdate() {
            if (!BuildConfig.SELF_UPDATE) return;
            ui.post(() -> {
                try {
                    updPreview = true;
                    showUpdate(new JSONObject().put("name", "تجربة").put("notes", "• ده مثال لشكل رسالة التحديث\n• لما ينزل تحديث حقيقي هتظهر كده ومش هتتقفل"));
                } catch (Exception ignored) { }
            });
        }

        @JavascriptInterface public void googleIdToken(String id) {
            ui.post(() -> {
                try {
                    GetSignInWithGoogleOption opt = new GetSignInWithGoogleOption.Builder(WEB_CLIENT_ID).build();
                    GetCredentialRequest req = new GetCredentialRequest.Builder().addCredentialOption(opt).build();
                    CredentialManager.create(MainActivity.this).getCredentialAsync(MainActivity.this, req, new CancellationSignal(), r -> ui.post(r),
                            new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                                @Override
                                public void onResult(GetCredentialResponse res) {
                                    Credential c = res.getCredential();
                                    if (c instanceof CustomCredential && GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(c.getType())) {
                                        try {
                                            cb(id, JSONObject.quote(GoogleIdTokenCredential.createFrom(c.getData()).getIdToken()));
                                        } catch (Exception e) {
                                            cb(id, JSONObject.quote("ERR:" + e.getMessage()));
                                        }
                                    } else cb(id, JSONObject.quote("ERR:unexpected credential"));
                                }

                                @Override
                                public void onError(GetCredentialException e) {
                                    cb(id, JSONObject.quote("ERR:" + e.getType() + " " + e.getMessage()));
                                }
                            });
                } catch (Throwable t) {
                    cb(id, JSONObject.quote("ERR:" + t.getMessage()));
                }
            });
        }

        @JavascriptInterface public String takeShortcut() { String k = pendShortcut; pendShortcut = null; return k; }

        @JavascriptInterface public void micStart() { ui.post(() -> MainActivity.this.micStart()); }

        @JavascriptInterface public void micStop() { ui.post(MainActivity.this::micStop); }

        @JavascriptInterface public void micCancel() { ui.post(MainActivity.this::micKill); }
        @JavascriptInterface public void recStart() { ui.post(MainActivity.this::recStart); }
        @JavascriptInterface public void recStop() { ui.post(MainActivity.this::recStop); }
        @JavascriptInterface public void recCancel() { ui.post(() -> { pendRec = false; recDrop(); }); }

        // ---- home-screen widget ----
        @JavascriptInterface public void widget(String json) {
            if (json == null) return;
            getSharedPreferences("widget", MODE_PRIVATE).edit().putString("data", json).apply();
            BalanceWidget.refresh(MainActivity.this);
        }

        @JavascriptInterface public String widgetAdd() {
            if (Build.VERSION.SDK_INT < 26) return "no";
            android.appwidget.AppWidgetManager m = android.appwidget.AppWidgetManager.getInstance(MainActivity.this);
            if (!m.isRequestPinAppWidgetSupported()) return "no";
            return m.requestPinAppWidget(new android.content.ComponentName(MainActivity.this, BalanceWidget.class), null, null) ? "ok" : "no";
        }

        @JavascriptInterface public void haptic() {
            ui.post(() -> { try { web.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM >= 0 && Build.VERSION.SDK_INT >= 30 ? android.view.HapticFeedbackConstants.CONFIRM : android.view.HapticFeedbackConstants.KEYBOARD_TAP); } catch (Exception ignored) { } });
        }

        @JavascriptInterface public void setSecure(boolean on) {
            ui.post(() -> {
                if (on) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
                else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
            });
        }

        @JavascriptInterface public String notifState() { return MainActivity.this.notifState(); }

        // ---- auto-record from bank / InstaPay notifications ----
        @JavascriptInterface public String bankState() {
            if (!bankAvail()) return "na";
            boolean on = NotiL.prefs(MainActivity.this).getBoolean("on", false), g = NotiL.granted(MainActivity.this);
            return g ? (on ? "on" : "off") : (on ? "noperm" : "off");
        }

        boolean bankAvail() {
            try { getPackageManager().getServiceInfo(new android.content.ComponentName(MainActivity.this, NotiL.class), 0); return true; }
            catch (Exception e) { return false; }
        }

        @JavascriptInterface public void bankSet(boolean on) {
            NotiL.prefs(MainActivity.this).edit().putBoolean("on", on).putLong("alive", on ? System.currentTimeMillis() : 0).apply();
            if (on && !NotiL.granted(MainActivity.this)) ui.post(() -> {
                try {
                    Intent i;
                    if (Build.VERSION.SDK_INT >= 30) {
                        i = new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS);
                        i.putExtra(android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                                new android.content.ComponentName(MainActivity.this, NotiL.class).flattenToString());
                    } else i = new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS");
                    startActivity(i);
                } catch (Exception e) {
                    try { startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")); } catch (Exception ignored) { }
                }
            });
        }

        @JavascriptInterface public void openAppInfo() {
            ui.post(() -> {
                try {
                    Intent i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                    i.setData(android.net.Uri.parse("package:" + getPackageName()));
                    startActivity(i);
                } catch (Exception ignored) { }
            });
        }

        @JavascriptInterface public String testUpdNote() {
            if (!BuildConfig.SELF_UPDATE) return "off";
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm == null || !nm.areNotificationsEnabled()) return "off";
            UpdJob.notifyUpdate(MainActivity.this, "تجربة", "• ده شكل الإشعار اللي هيوصلك لما ينزل تحديث");
            return "ok";
        }

        @JavascriptInterface public String takeShare() { String t = pendShare; pendShare = null; return t == null ? "" : t; }

        @JavascriptInterface public String bankTake() { return NotiL.take(MainActivity.this); }
        @JavascriptInterface public String bankMissed() { return NotiL.prefs(MainActivity.this).getString("miss", "[]"); }
        @JavascriptInterface public void bankMissedDrop(String id) { NotiL.dropMiss(MainActivity.this, id == null ? "" : id); }

        @JavascriptInterface public void notifPerm(String id) {
            ui.post(() -> {
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    getSharedPreferences("app", MODE_PRIVATE).edit().putBoolean("askedNotif", true).apply();
                    pendNotif = id;
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, RC_NOTIF);
                } else {
                    String st = MainActivity.this.notifState();
                    if (!"granted".equals(st)) {
                        try {
                            Intent i = new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                            i.putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName());
                            startActivity(i);
                        } catch (Exception ignored) { }
                    }
                    cb(id, JSONObject.quote(st));
                }
            });
        }

        @JavascriptInterface public void setReminders(String json) {
            Rem.save(MainActivity.this, json);
            Rem.schedule(MainActivity.this);
        }

        @JavascriptInterface public void checkNow() {
            new Thread(() -> Rem.check(getApplicationContext())).start();
        }

        @JavascriptInterface public void setNavColor(String css) {
            int c = parseCss(css);
            ui.post(() -> {
                root.setBackgroundColor(c);
                topBar.setBackgroundColor(c);
                boolean light = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) > 150;
                Window w = getWindow();
                if (Build.VERSION.SDK_INT >= 30) {
                    if (w.getInsetsController() != null) w.getInsetsController().setSystemBarsAppearance(
                            light ? (android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS | android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS) : 0,
                            android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS | android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
                } else if (Build.VERSION.SDK_INT >= 26) {
                    View d = w.getDecorView();
                    int f = d.getSystemUiVisibility();
                    int fl = View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                    d.setSystemUiVisibility(light ? (f | fl) : (f & ~fl));
                }
            });
        }

        @JavascriptInterface public void persist(String json) {
            if (json == null || json.length() < 10) return;
            try {
                File tmp = new File(getFilesDir(), "daftar.json.tmp"), f = new File(getFilesDir(), "daftar.json");
                try (FileOutputStream os = new FileOutputStream(tmp)) { os.write(json.getBytes(StandardCharsets.UTF_8)); os.getFD().sync(); }
                if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f); }
            } catch (Exception ignored) { }
        }

        @JavascriptInterface public String restore() {
            try {
                File f = new File(getFilesDir(), "daftar.json");
                if (!f.exists()) return null;
                byte[] b = new byte[(int) f.length()];
                try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                    int off = 0, n;
                    while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
                }
                return new String(b, StandardCharsets.UTF_8);
            } catch (Exception e) {
                return null;
            }
        }
    }

    static int parseCss(String css) {
        try {
            if (css == null) return BRAND;
            css = css.trim();
            if (css.startsWith("#")) return Color.parseColor(css);
            if (css.startsWith("rgb")) {
                String[] p = css.substring(css.indexOf('(') + 1, css.indexOf(')')).split(",");
                return Color.rgb(Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()), Integer.parseInt(p[2].trim()));
            }
        } catch (Exception ignored) { }
        return BRAND;
    }
}

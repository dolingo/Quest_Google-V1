package com.myquest.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Message;
import android.provider.Settings;
import android.util.Base64;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;

public class MainActivity extends Activity {

    private static final String PREFS_NAME = "quest_prefs";
    private static final String KEY_USER_SESSION = "saved_quest_user";
    private static final String NATIVE_VERSION = "1.0.0";
    private static final String MOBILE_CHROME_UA =
            "Mozilla/5.0 (Linux; Android 14; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.6613.88 Mobile Safari/537.36";

    private static final String STEALTH_JS =
            "(function() { try {" +
            "Object.defineProperty(navigator, 'webdriver', { get: function() { return undefined; } });" +
            "window.chrome = window.chrome || { app: { isInstalled: false }, runtime: {}, loadTimes: function() {}, csi: function() {} };" +
            "Object.defineProperty(navigator, 'languages', { get: function() { return ['ar-EG', 'ar', 'en-US', 'en']; } });" +
            "Object.defineProperty(navigator, 'plugins', { get: function() { return [1, 2, 3, 4, 5]; } });" +
            "} catch(e) {} })();";

    private WebView mainWebView;
    private SharedPreferences prefs;
    private long activeDownloadId = -1L;
    private BroadcastReceiver downloadReceiver;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Window window = getWindow();
        window.setStatusBarColor(Color.parseColor("#050811"));
        window.setNavigationBarColor(Color.parseColor("#050811"));

        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);

        mainWebView = new WebView(this);
        mainWebView.setBackgroundColor(Color.parseColor("#050811"));
        mainWebView.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        mainWebView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        mainWebView.setVerticalScrollBarEnabled(false);
        mainWebView.setHorizontalScrollBarEnabled(false);

        configureWebView(mainWebView, false);
        mainWebView.addJavascriptInterface(new AppBridge(), "AppBridge");

        mainWebView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleCustomSchemes(request.getUrl().toString());
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                handleDeepLinkIntent(getIntent());
            }
        });

        mainWebView.setWebChromeClient(new WebChromeClient());

        setContentView(mainWebView);
        loadAppBundle();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView(WebView webView, boolean stealthMode) {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setAllowFileAccessFromFileURLs(true);
        settings.setAllowUniversalAccessFromFileURLs(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);

        if (stealthMode) {
            settings.setUserAgentString(MOBILE_CHROME_UA);
        } else {
            String ua = settings.getUserAgentString();
            if (ua != null) {
                settings.setUserAgentString(ua.replace("; wv", ""));
            }
        }

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(webView, true);
    }

    private File getOtaBundleFile() {
        File dir = new File(getFilesDir(), "bundle");
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, "index.html");
    }

    private void loadAppBundle() {
        File otaIndex = getOtaBundleFile();
        if (otaIndex.exists() && otaIndex.length() > 0) {
            mainWebView.loadUrl("file://" + otaIndex.getAbsolutePath());
        } else {
            mainWebView.loadUrl("file:///android_asset/bundle/index.html");
        }
    }

    private boolean handleCustomSchemes(String url) {
        if (url == null) return false;
        if (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("file://")) {
            if (url.contains("play.google.com/store/apps/")) {
                openExternal(url);
                return true;
            }
            return false;
        }
        try {
            if (url.startsWith("intent:")) {
                Intent intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                if (intent.resolveActivity(getPackageManager()) != null) {
                    startActivity(intent);
                    return true;
                }
                String fallback = intent.getStringExtra("browser_fallback_url");
                if (fallback != null && !fallback.isEmpty()) {
                    openExternal(fallback);
                    return true;
                }
            } else {
                openExternal(url);
                return true;
            }
        } catch (Exception ignored) {
        }
        return true;
    }

    private void openExternal(String url) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "تعذر فتح الرابط", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleDeepLinkIntent(intent);
    }

    private void handleDeepLinkIntent(Intent intent) {
        if (intent == null || intent.getData() == null) return;
        Uri data = intent.getData();
        String fullUri = data.toString();
        if (fullUri.startsWith("myquest://auth")) {
            String js = "if(window.handleTelegramAuthDeepLink){window.handleTelegramAuthDeepLink(" +
                    JSONObject.quote(fullUri) + ");}";
            runOnUiThread(() -> mainWebView.evaluateJavascript(js, null));
            intent.setData(null);
        }
    }

    @Override
    public void onBackPressed() {
        if (mainWebView != null) {
            String script = "(function(){try{return window.__handleNativeBack ? String(window.__handleNativeBack()) : 'false';}catch(e){return 'false';}})()";
            mainWebView.evaluateJavascript(script, value -> {
                if ("\"true\"".equals(value) || "true".equals(value)) {
                    return;
                }
                if (mainWebView.canGoBack()) {
                    mainWebView.goBack();
                } else {
                    MainActivity.super.onBackPressed();
                }
            });
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (downloadReceiver != null) {
            try {
                unregisterReceiver(downloadReceiver);
            } catch (Exception ignored) {
            }
        }
        if (mainWebView != null) {
            mainWebView.destroy();
        }
        super.onDestroy();
    }

    /**
     * نافذة منبثقة مدمجة لفتح العروض (Offerwall) أو المتصفح المدمج
     */
    private void openModalBrowser(String url, String titleText, boolean stealthMode) {
        runOnUiThread(() -> {
            Dialog dialog = new Dialog(MainActivity.this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

            LinearLayout root = new LinearLayout(MainActivity.this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackgroundColor(Color.parseColor("#050811"));

            // الشريط العلوي
            LinearLayout topBar = new LinearLayout(MainActivity.this);
            topBar.setOrientation(LinearLayout.HORIZONTAL);
            topBar.setBackgroundColor(Color.parseColor("#0F172A"));
            topBar.setPadding(32, 24, 32, 24);
            topBar.setGravity(Gravity.CENTER_VERTICAL);

            TextView title = new TextView(MainActivity.this);
            title.setText(titleText);
            title.setTextColor(Color.WHITE);
            title.setTextSize(16f);
            title.setTypeface(null, Typeface.BOLD);
            LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            topBar.addView(title, titleParams);

            TextView closeBtn = new TextView(MainActivity.this);
            closeBtn.setText("✕ إغلاق");
            closeBtn.setTextColor(Color.parseColor("#93C5FD"));
            closeBtn.setTextSize(15f);
            closeBtn.setPadding(24, 8, 8, 8);
            closeBtn.setOnClickListener(v -> dialog.dismiss());
            topBar.addView(closeBtn);

            ProgressBar progressBar = new ProgressBar(MainActivity.this, null, android.R.attr.progressBarStyleHorizontal);
            progressBar.setMax(100);
            progressBar.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 8));

            WebView modalWeb = new WebView(MainActivity.this);
            configureWebView(modalWeb, stealthMode);
            modalWeb.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            modalWeb.setWebViewClient(new WebViewClient() {
                @Override
                public void onPageStarted(WebView view, String pageUrl, Bitmap favicon) {
                    progressBar.setVisibility(View.VISIBLE);
                    if (stealthMode) {
                        view.evaluateJavascript(STEALTH_JS, null);
                    }
                }

                @Override
                public void onPageFinished(WebView view, String pageUrl) {
                    progressBar.setVisibility(View.GONE);
                    if (stealthMode) {
                        view.evaluateJavascript(STEALTH_JS, null);
                        String cookies = CookieManager.getInstance().getCookie(pageUrl);
                        if (cookies != null && cookies.contains("oauth_token=")) {
                            String js = "if(window.syncUserProfile) window.syncUserProfile();";
                            mainWebView.evaluateJavascript(js, null);
                        }
                    }
                }

                @Override
                public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    return handleCustomSchemes(request.getUrl().toString());
                }
            });

            modalWeb.setWebChromeClient(new WebChromeClient() {
                @Override
                public void onProgressChanged(WebView view, int newProgress) {
                    progressBar.setProgress(newProgress);
                }

                @Override
                public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                    WebView temp = new WebView(MainActivity.this);
                    temp.setWebViewClient(new WebViewClient() {
                        @Override
                        public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                            String target = req.getUrl().toString();
                            if (!handleCustomSchemes(target)) {
                                modalWeb.loadUrl(target);
                            }
                            return true;
                        }
                    });
                    ((WebView.WebViewTransport) resultMsg.obj).setWebView(temp);
                    resultMsg.sendToTarget();
                    return true;
                }
            });

            root.addView(topBar);
            root.addView(progressBar);
            root.addView(modalWeb);

            dialog.setContentView(root);
            dialog.setOnKeyListener((d, keyCode, event) -> {
                if (keyCode == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                    if (modalWeb.canGoBack()) {
                        modalWeb.goBack();
                        return true;
                    }
                }
                return false;
            });
            dialog.setOnDismissListener(d -> {
                modalWeb.stopLoading();
                modalWeb.destroy();
            });

            dialog.show();
            modalWeb.loadUrl(url);
        });
    }

    /**
     * جسر التواصل الكامل بين صفحة الويب وتطبيق الأندرويد
     */
    public class AppBridge {

        @JavascriptInterface
        public String getNativeVersion() {
            return NATIVE_VERSION;
        }

        @JavascriptInterface
        public boolean isSecurityTampered() {
            return SecurityUtils.isSecurityTampered();
        }

        @JavascriptInterface
        public String getBundleHash() {
            return SecurityUtils.sha256File(getOtaBundleFile());
        }

        @JavascriptInterface
        public void showToast(String message) {
            runOnUiThread(() -> Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show());
        }

        @JavascriptInterface
        public void copyToClipboard(String text) {
            runOnUiThread(() -> {
                ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (clipboard != null) {
                    clipboard.setPrimaryClip(ClipData.newPlainText("text", text));
                    Toast.makeText(MainActivity.this, "تم النسخ إلى الحافظة", Toast.LENGTH_SHORT).show();
                }
            });
        }

        // --- إدارة جلسة المستخدم ---
        @JavascriptInterface
        public void saveUserSession(String jsonSession) {
            prefs.edit().putString(KEY_USER_SESSION, jsonSession).apply();
        }

        @JavascriptInterface
        public String getUserSession() {
            return prefs.getString(KEY_USER_SESSION, "");
        }

        @JavascriptInterface
        public void clearUserSession() {
            prefs.edit().remove(KEY_USER_SESSION).apply();
            runOnUiThread(() -> CookieManager.getInstance().removeAllCookies(null));
        }

        // --- فتح الروابط والمتصفحات ---
        @JavascriptInterface
        public void openExternalUrl(String url) {
            runOnUiThread(() -> openExternal(url));
        }

        @JavascriptInterface
        public void openRealBrowser(String url) {
            runOnUiThread(() -> {
                try {
                    Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                    intent.setPackage("com.android.chrome");
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(intent);
                } catch (Exception e) {
                    openExternal(url);
                }
            });
        }

        @JavascriptInterface
        public void openTelegram(String usernameOrUrl) {
            runOnUiThread(() -> {
                String target = usernameOrUrl.startsWith("http") || usernameOrUrl.startsWith("tg://")
                        ? usernameOrUrl
                        : "tg://resolve?domain=" + usernameOrUrl.replace("@", "");
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(target)));
                } catch (Exception e) {
                    openExternal("https://t.me/" + usernameOrUrl.replace("@", ""));
                }
            });
        }

        @JavascriptInterface
        public void openInAppOfferwall(String url) {
            openModalBrowser(url, "العروض والمهام", false);
        }

        @JavascriptInterface
        public void openStealthBrowser(String url) {
            openModalBrowser(url, "المتصفح الآمن", true);
        }

        // --- التحديث الفوري للواجهة (OTA) ---
        @JavascriptInterface
        public boolean saveOtaBundle(String htmlContent) {
            try {
                File tmp = new File(getFilesDir(), "bundle/index.html.tmp");
                File target = getOtaBundleFile();
                try (FileOutputStream fos = new FileOutputStream(tmp)) {
                    fos.write(htmlContent.getBytes(StandardCharsets.UTF_8));
                    fos.flush();
                }
                return tmp.renameTo(target);
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public void resetOtaCache() {
            File target = getOtaBundleFile();
            if (target.exists()) target.delete();
            reloadApp();
        }

        @JavascriptInterface
        public void reloadApp() {
            runOnUiThread(() -> loadAppBundle());
        }

        // --- تنفيذ طلبات HTTP الأصلية مع التوقيع الرقمي ---
        @JavascriptInterface
        public void executeHttpEx(String reqId, String method, String urlStr, String headersJson, String body) {
            new Thread(() -> {
                HttpURLConnection conn = null;
                try {
                    URL url = new URL(urlStr);
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod(method == null ? "GET" : method.toUpperCase());
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(20000);

                    String ts = String.valueOf(System.currentTimeMillis());
                    conn.setRequestProperty("User-Agent", "MyQuestApp/" + NATIVE_VERSION + " (Android)");
                    conn.setRequestProperty("X-QH-Ts", ts);
                    conn.setRequestProperty("X-QH-Sig", SecurityUtils.signRequest(ts, urlStr, body));
                    conn.setRequestProperty("X-App-Bundle-Hash", getBundleHash());

                    if (headersJson != null && !headersJson.trim().isEmpty()) {
                        JSONObject headers = new JSONObject(headersJson);
                        Iterator<String> keys = headers.keys();
                        while (keys.hasNext()) {
                            String k = keys.next();
                            conn.setRequestProperty(k, headers.optString(k));
                        }
                    }

                    if (body != null && !body.isEmpty() && !"GET".equalsIgnoreCase(method)) {
                        conn.setDoOutput(true);
                        byte[] outBytes = body.getBytes(StandardCharsets.UTF_8);
                        conn.setFixedLengthStreamingMode(outBytes.length);
                        try (OutputStream os = conn.getOutputStream()) {
                            os.write(outBytes);
                        }
                    }

                    int statusCode = conn.getResponseCode();
                    InputStream is = (statusCode >= 200 && statusCode < 400)
                            ? conn.getInputStream()
                            : conn.getErrorStream();

                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    if (is != null) {
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = is.read(buf)) != -1) {
                            baos.write(buf, 0, n);
                        }
                        is.close();
                    }

                    String b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
                    String js = "if(window.__onNativeHttpResponseB64){window.__onNativeHttpResponseB64(" +
                            JSONObject.quote(reqId) + "," + statusCode + "," + JSONObject.quote(b64) + ");}";
                    runOnUiThread(() -> mainWebView.evaluateJavascript(js, null));

                } catch (Exception e) {
                    String err = e.getMessage() != null ? e.getMessage() : "Network error";
                    String js = "if(window.__onNativeHttpError){window.__onNativeHttpError(" +
                            JSONObject.quote(reqId) + "," + JSONObject.quote(err) + ");}";
                    runOnUiThread(() -> mainWebView.evaluateJavascript(js, null));
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }).start();
        }

        // --- تحميل وتثبيت تحديثات APK ---
        @JavascriptInterface
        public boolean canInstallApk() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                return getPackageManager().canRequestPackageInstalls();
            }
            return true;
        }

        @JavascriptInterface
        public void requestInstallPermission() {
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + getPackageName()));
                    startActivity(intent);
                }
            });
        }

        @JavascriptInterface
        public void downloadAndInstallApk(String apkUrl) {
            runOnUiThread(() -> {
                if (!canInstallApk()) {
                    requestInstallPermission();
                    return;
                }
                try {
                    File destFile = new File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "update.apk");
                    if (destFile.exists()) destFile.delete();

                    DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
                    DownloadManager.Request req = new DownloadManager.Request(Uri.parse(apkUrl));
                    req.setTitle("تحديث التطبيق");
                    req.setDescription("جاري تحميل التحديث الجديد...");
                    req.setMimeType("application/vnd.android.package-archive");
                    req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                    req.setDestinationInExternalFilesDir(MainActivity.this, Environment.DIRECTORY_DOWNLOADS, "update.apk");
                    req.setAllowedOverMetered(true);
                    req.setAllowedOverRoaming(true);

                    if (downloadReceiver != null) {
                        try { unregisterReceiver(downloadReceiver); } catch (Exception ignored) {}
                    }

                    downloadReceiver = new BroadcastReceiver() {
                        @Override
                        public void onReceive(Context context, Intent intent) {
                            long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                            if (id == activeDownloadId) {
                                installDownloadedApk(destFile);
                            }
                        }
                    };

                    ContextCompat.registerReceiver(
                            MainActivity.this,
                            downloadReceiver,
                            new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                            ContextCompat.RECEIVER_EXPORTED
                    );

                    activeDownloadId = dm.enqueue(req);
                    Toast.makeText(MainActivity.this, "بدأ تحميل التحديث...", Toast.LENGTH_SHORT).show();
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "فشل التحميل: " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            });
        }

        private void installDownloadedApk(File apkFile) {
            try {
                Uri contentUri = FileProvider.getUriForFile(
                        MainActivity.this,
                        getPackageName() + ".fileprovider",
                        apkFile);
                Intent install = new Intent(Intent.ACTION_VIEW);
                install.setDataAndType(contentUri, "application/vnd.android.package-archive");
                install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(install);
            } catch (Exception e) {
                Toast.makeText(MainActivity.this, "تعذر فتح ملف التثبيت", Toast.LENGTH_SHORT).show();
            }
        }
    }
}

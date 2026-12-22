package com.example.c_c_market;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.WindowManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;

import com.google.mlkit.vision.codescanner.GmsBarcodeScanner;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning;

import java.util.Arrays;

public class MainActivity extends ComponentActivity {

    // ===== AYARLAR =====
    // Test: PC'deki sunucu (telefon ve PC aynı Wi-Fi'de olmalı)
    static final String APP_URL = "http://192.168.1.10:3000";
    // Yayın: Render adresi hazır olunca yukarıdaki satırı silip bunu açın
    // static final String APP_URL = "https://ccmarket.onrender.com";

    private static final int REQ_LOCATION = 1;
    private static final int REQ_CAMERA = 2;

    private WebView web;
    private String geoOrigin;
    private GeolocationPermissions.Callback geoCallback;
    private PermissionRequest camRequest;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        web = new WebView(this);
        setContentView(web);
        web.setBackgroundColor(0xFFF2F5F2);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setGeolocationEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUserAgentString(s.getUserAgentString() + " CCMarketApp");

        // Web sayfası bu köprüyü window.AndroidApp üzerinden kullanır
        web.addJavascriptInterface(new Bridge(), "AndroidApp");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String url = r.getUrl().toString();
                if (url.startsWith(APP_URL)) return false;
                openExternal(url);
                return true;
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) {
                    v.loadDataWithBaseURL(null, offlinePage(), "text/html", "UTF-8", null);
                }
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback cb) {
                if (hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) {
                    cb.invoke(origin, true, false);
                } else {
                    geoOrigin = origin;
                    geoCallback = cb;
                    requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, REQ_LOCATION);
                }
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                boolean wantsCamera = Arrays.asList(request.getResources())
                        .contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE);
                if (!wantsCamera) {
                    request.deny();
                    return;
                }
                if (hasPermission(Manifest.permission.CAMERA)) {
                    request.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
                } else {
                    camRequest = request;
                    requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
                }
            }
        });

        // Geri tuşu: önce web sayfasında geri git, yoksa uygulamadan çık
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (web.canGoBack()) {
                    web.goBack();
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });

        web.loadUrl(APP_URL);
    }

    @Override
    protected void onPause() {
        super.onPause();
        web.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        boolean ok = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;

        if (code == REQ_LOCATION && geoCallback != null) {
            geoCallback.invoke(geoOrigin, ok, false);
            geoCallback = null;
        } else if (code == REQ_CAMERA && camRequest != null) {
            if (ok) camRequest.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
            else camRequest.deny();
            camRequest = null;
        }
    }

    private boolean hasPermission(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private void openExternal(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            toast("Bu bağlantı açılamadı.");
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }

    // Barkod okuyucu açıkken ekran kapanmasın
    private void keepScreenOn(boolean on) {
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void startScan() {
        keepScreenOn(true);

        GmsBarcodeScanner scanner = GmsBarcodeScanning.getClient(this);
        scanner.startScan()
                .addOnSuccessListener(barcode -> {
                    keepScreenOn(false);
                    String raw = barcode.getRawValue();
                    if (raw == null) return;
                    String code = raw.replaceAll("[^0-9A-Za-z]", "");
                    if (code.isEmpty()) return;
                    web.evaluateJavascript(
                            "window.onNativeBarcode && window.onNativeBarcode('" + code + "')", null);
                })
                .addOnCanceledListener(() -> keepScreenOn(false))
                .addOnFailureListener(e -> {
                    keepScreenOn(false);
                    toast("Barkod okuyucu açılamadı. Google Play Hizmetleri güncel olmayabilir. Barkodu elle yazabilirsiniz.");
                });
    }

    private String offlinePage() {
        return "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head>"
                + "<body style='font-family:sans-serif;padding:24px'>"
                + "<h2>Sunucuya ulaşılamadı</h2>"
                + "<p>İnternet bağlantınızı kontrol edin. Sunucu uyanıyor olabilir, 1 dakika sonra tekrar deneyin.</p>"
                + "<button style='font-size:18px;padding:12px 18px' onclick=\"location.href='" + APP_URL + "'\">"
                + "Tekrar dene</button>"
                + "</body></html>";
    }

    // Web sayfasından çağrılan köprü: window.AndroidApp.xxx()
    public class Bridge {

        @JavascriptInterface
        public void scanBarcode() {
            runOnUiThread(MainActivity.this::startScan);
        }

        @JavascriptInterface
        public void share(String text) {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("text/plain");
                i.putExtra(Intent.EXTRA_TEXT, text);
                startActivity(Intent.createChooser(i, "Uygulamayı paylaş"));
            });
        }
    }
}
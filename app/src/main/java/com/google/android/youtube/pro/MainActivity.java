package com.google.android.youtube.pro;

import android.app.Activity;
import android.app.PictureInPictureParams;
import android.content.Context;
import android.content.Intent;

import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Rational;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import android.widget.Button;

import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

// Import the separated components
import com.google.android.youtube.pro.webview.YTProWebView;
import com.google.android.youtube.pro.webview.YTProWebViewClient;
import com.google.android.youtube.pro.webview.YTProWebChromeClient;
import com.google.android.youtube.pro.webview.WebAppInterface;
import com.google.android.youtube.pro.webview.BinaryStreamManager;

import com.google.android.youtube.pro.receivers.MediaCommandReceiver;
import com.google.android.youtube.pro.utils.BluetoothAudioMonitor;

public class MainActivity extends Activity {

    public boolean portrait = false;
    public boolean isPlaying = false;
    public boolean mediaSession = false;
    public boolean isPip = false;
    public boolean dL = false;

    /** True while an activity instance exists, so the resume receiver knows the app is alive. */
    public static volatile boolean isRunning = false;
    private static final int REQ_RESUME_PERMISSIONS = 102;

    // "Last used" tracking, so the page can stop YouTube's "Continue watching?" prompt while the
    // app is in use, but let it through once the app has been left alone for an hour.
    private volatile boolean foreground = false;
    private volatile long lastUsedMs = android.os.SystemClock.elapsedRealtime();

    private YTProWebView web;
    private MediaCommandReceiver broadcastReceiver;
    private OnBackInvokedCallback backCallback;
    public BinaryStreamManager streamManager;
    private int lastScrollX = 0;
    private int lastScrollY = 0;

    private static final long SLOW_LOAD_DELAY_MS = 10_000L;
    private BluetoothAudioMonitor btMonitor;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable slowLoadRunnable = this::showSlowLoad;
    private String initialUrl = "https://www.youtube.com/?hl=en&gl=US";
    private String failedUrl = null;
    // True between onStart and onStop. Used to tell "PiP expanded" from "PiP dismissed".
    private boolean started = false;


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.main);

        // Set default orientation based on device type
        setDefaultOrientation();

        SharedPreferences prefs = getSharedPreferences("YTPRO", MODE_PRIVATE);

        if (!prefs.contains("bgplay")) {
            prefs.edit().putBoolean("bgplay", true).apply();
        }

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        isRunning = true;
        ((android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE))
                .cancel(com.google.android.youtube.pro.receivers.BluetoothResumeReceiver.NOTIFICATION_ID);
        load(false);
        askResumePermissionsOnce(prefs);
    }

    /**
     * The resume notification needs "Nearby devices" (Android 12+) to hear Bluetooth reconnects,
     * and notification permission (Android 13+) to show itself. Ask once, with a short reason.
     */
    private void askResumePermissionsOnce(SharedPreferences prefs) {
        if (prefs.getBoolean("resumePermsAsked", false)) return;
        prefs.edit().putBoolean("resumePermsAsked", true).apply();

        java.util.List<String> missing = new java.util.ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31
                && checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            missing.add(android.Manifest.permission.BLUETOOTH_CONNECT);
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            missing.add(android.Manifest.permission.POST_NOTIFICATIONS);
        }
        if (missing.isEmpty()) return;

        Toast.makeText(this, getString(R.string.grant_nearby), Toast.LENGTH_LONG).show();
        requestPermissions(missing.toArray(new String[0]), REQ_RESUME_PERMISSIONS);
    }

    private void setDefaultOrientation() {
        float screenSize = getResources().getConfiguration().screenLayout & Configuration.SCREENLAYOUT_SIZE_MASK;
        boolean isTablet = screenSize >= Configuration.SCREENLAYOUT_SIZE_LARGE;
        setRequestedOrientation(isTablet ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
    }

    public void load(boolean dl) {

        this.dL = dl;
        web = findViewById(R.id.web);

        // Lets chrome://inspect attach to the page. Only for debuggable (Android Studio) builds.
        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            android.webkit.WebView.setWebContentsDebuggingEnabled(true);
        }

        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setSupportZoom(true);
        web.getSettings().setBuiltInZoomControls(true);
        web.getSettings().setDisplayZoomControls(false);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setDatabaseEnabled(true);
        web.getSettings().setMediaPlaybackRequiresUserGesture(false);
        web.getSettings().setCacheMode(android.webkit.WebSettings.LOAD_DEFAULT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            web.getSettings().setMixedContentMode(android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        }
        web.setLayerType(View.LAYER_TYPE_HARDWARE, null);

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            cookieManager.setAcceptThirdPartyCookies(web, true);
        }

        Intent intent = getIntent();
        String action = intent.getAction();
        Uri data = intent.getData();
        String url = "https://www.youtube.com/?hl=en&gl=US";
        if (Intent.ACTION_VIEW.equals(action) && data != null) {
            url = data.toString();
        } else if (Intent.ACTION_SEND.equals(action)) {
            String sharedText = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (sharedText != null && (sharedText.contains("youtube.com") || sharedText.contains("youtu.be"))) {
                url = sharedText;
            }
        }

        web.addJavascriptInterface(new WebAppInterface(this, web), "Android");
        web.setWebChromeClient(new YTProWebChromeClient(this, web));
        web.setWebViewClient(new YTProWebViewClient(this, web));
        streamManager = new BinaryStreamManager(web, this);

        installEarlyMediaSessionShim();

        initialUrl = url;
        failedUrl = null;
        showLoading();
        web.loadUrl(url);

        if (btMonitor != null) btMonitor.stop();
        btMonitor = new BluetoothAudioMonitor(this, web);
        btMonitor.start();

        setupReceiver();
        setupBackNavigation();


    }


    /**
     * The media-session shim (bgplay.js) must exist before YouTube's player starts, otherwise YouTube
     * never reports metadata to it and the playback notification doesn't appear for that video.
     * onPageFinished is too late, so also register it to run at document start. The copy injected
     * in onPageFinished stays as a fallback for WebViews without this feature.
     */
    private void installEarlyMediaSessionShim() {
        if (!androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) {
            return;
        }
        try {
            String script = "try {" + readAsset("scripts/early.js") + "\n" + readAsset("scripts/bgplay.js")
                    + "\n} catch (e) { console.error('YTPro early shim error:', e); }";
            androidx.webkit.WebViewCompat.addDocumentStartJavaScript(web, script,
                    java.util.Collections.singleton("https://*.youtube.com"));
        } catch (Exception e) {
            Log.e("YTPRO_MAIN", "Could not install early media session shim", e);
        }
    }

    private String readAsset(String name) throws java.io.IOException {
        try (java.io.InputStream is = getAssets().open(name);
             java.util.Scanner sc = new java.util.Scanner(is, "UTF-8").useDelimiter("\\A")) {
            return sc.hasNext() ? sc.next() : "";
        }
    }

    // ---- Loading / error overlay (replaces the blank white screen) ----

    private void setOverlay(boolean visible, boolean spinner, int textRes, boolean retry) {
        View overlay = findViewById(R.id.statusOverlay);
        if (overlay == null) return;
        overlay.setVisibility(visible ? View.VISIBLE : View.GONE);
        ProgressBar bar = findViewById(R.id.statusSpinner);
        TextView text = findViewById(R.id.statusText);
        Button retryBtn = findViewById(R.id.retryButton);
        if (bar != null) bar.setVisibility(spinner ? View.VISIBLE : View.GONE);
        if (text != null && textRes != 0) text.setText(textRes);
        if (retryBtn != null) {
            retryBtn.setVisibility(retry ? View.VISIBLE : View.GONE);
            retryBtn.setOnClickListener(v -> retryLoad());
        }
    }

    private void showLoading() {
        uiHandler.removeCallbacks(slowLoadRunnable);
        setOverlay(true, true, R.string.loading, false);
        uiHandler.postDelayed(slowLoadRunnable, SLOW_LOAD_DELAY_MS);
    }

    private void showSlowLoad() {
        setOverlay(true, true, R.string.loading_slow, true);
    }

    /** Called by the WebViewClient when the main frame failed to load. */
    public void showLoadError(String url, boolean noConnection) {
        uiHandler.removeCallbacks(slowLoadRunnable);
        failedUrl = url;
        setOverlay(true, false, noConnection ? R.string.load_error : R.string.load_error_generic, true);
    }

    /** Called by the WebViewClient once real page content is on screen. */
    public void hideLoadingOverlay() {
        uiHandler.removeCallbacks(slowLoadRunnable);
        failedUrl = null;
        setOverlay(false, false, 0, false);
    }

    private void retryLoad() {
        showLoading();
        web.stopLoading();
        web.loadUrl(failedUrl != null ? failedUrl : initialUrl);
    }

    private void setupReceiver() {
        broadcastReceiver = new MediaCommandReceiver(web);
        if (Build.VERSION.SDK_INT >= 34 && getApplicationInfo().targetSdkVersion >= 34) {
            registerReceiver(broadcastReceiver, new IntentFilter("TRACKS_TRACKS"), RECEIVER_EXPORTED);
        } else {
            registerReceiver(broadcastReceiver, new IntentFilter("TRACKS_TRACKS"));
        }
    }

    private void setupBackNavigation() {
        if (Build.VERSION.SDK_INT >= 33) {
            OnBackInvokedDispatcher dispatcher = getOnBackInvokedDispatcher();
            backCallback = new OnBackInvokedCallback() {
                @Override
                public void onBackInvoked() {
                    handleBackPress();
                }
            };
            dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
        }
    }

    private void handleBackPress() {
        if (web.canGoBack()) {
            lastScrollX = web.getScrollX();
            lastScrollY = web.getScrollY();
            Log.d("YTPRO_MAIN", "Going back. Saved scroll: " + lastScrollX + "," + lastScrollY);
            web.goBack();
            web.postDelayed(() -> {
                web.scrollTo(lastScrollX, lastScrollY);
                Log.d("YTPRO_MAIN", "Restored scroll to: " + lastScrollX + "," + lastScrollY);
            }, 300);
        } else {
            finish();
        }
    }


    @Override
    public void onBackPressed() {
        handleBackPress();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 101) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                web.loadUrl("https://m.youtube.com");
            } else {
                Toast.makeText(getApplicationContext(), getString(R.string.grant_mic), Toast.LENGTH_SHORT).show();
            }
        } else if (requestCode == 1) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_DENIED) {
                Toast.makeText(getApplicationContext(), getString(R.string.grant_storage), Toast.LENGTH_SHORT).show();
            }
        }
    }


    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);

        if (isInPictureInPictureMode) {
            web.evaluateJavascript("PIPlayer();", null);
        } else if (!started) {
            // The activity is already stopped, so the user closed the PiP window (X) rather than
            // expanding it. Don't restart playback or touch the layout of a hidden page.
            web.evaluateJavascript("dismissPIP();", null);
        } else {
            web.evaluateJavascript("removePIP();", null);
        }

        isPip = isInPictureInPictureMode;
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
    }

    @Override
    protected void onStop() {
        super.onStop();
        started = false;
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();

        if (Build.VERSION.SDK_INT >= 26 && web.getUrl() != null && web.getUrl().contains("watch")) {

            if (isPlaying) {

                try {

                    isPip = true;
                    PictureInPictureParams
                            params = new PictureInPictureParams.Builder().setAspectRatio(new Rational(portrait ? 9 : 16, portrait ? 16 : 9)).build();
                    enterPictureInPictureMode(params);

                } catch (IllegalStateException e) {
                    e.printStackTrace();
                }
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        foreground = true;
        lastUsedMs = android.os.SystemClock.elapsedRealtime();
    }

    @Override
    protected void onPause() {
        super.onPause();
        foreground = false;
        lastUsedMs = android.os.SystemClock.elapsedRealtime(); // the moment it left the screen
        CookieManager.getInstance().flush();
    }

    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        lastUsedMs = android.os.SystemClock.elapsedRealtime();
    }

    /**
     * How long the app has been unused: 0 while it is on screen (including picture-in-picture),
     * otherwise the time since it was last on screen or touched. Safe to call from any thread.
     */
    public long getIdleMillis() {
        if (foreground || isPip) return 0;
        return Math.max(0, android.os.SystemClock.elapsedRealtime() - lastUsedMs);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();

        stopService(new Intent(getApplicationContext(), ForegroundService.class));


        isRunning = false;
        uiHandler.removeCallbacks(slowLoadRunnable);
        if (btMonitor != null) btMonitor.stop();

        if (broadcastReceiver != null) unregisterReceiver(broadcastReceiver);

        if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
        }
        if (streamManager != null) {
            streamManager.cleanup();
        }
    }
}

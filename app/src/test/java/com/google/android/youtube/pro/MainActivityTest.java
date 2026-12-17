package com.google.android.youtube.pro;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.res.Configuration;
import android.net.Uri;
import android.view.View;
import android.webkit.TestWebResourceError;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowWebView;

import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
public class MainActivityTest {

    private ActivityController<MainActivity> controller;
    private MainActivity activity;
    private WebView web;
    private WebViewClient client;

    @Before
    public void setUp() {
        controller = Robolectric.buildActivity(MainActivity.class).create().start().resume();
        activity = controller.get();
        web = activity.findViewById(R.id.web);
        client = web.getWebViewClient();
    }

    // ---- helpers ----

    private View overlay() { return activity.findViewById(R.id.statusOverlay); }
    private View spinner() { return activity.findViewById(R.id.statusSpinner); }
    private Button retry() { return activity.findViewById(R.id.retryButton); }
    private String statusText() { return ((TextView) activity.findViewById(R.id.statusText)).getText().toString(); }

    private static WebResourceRequest request(String url, boolean mainFrame) {
        return new WebResourceRequest() {
            @Override public Uri getUrl() { return Uri.parse(url); }
            @Override public boolean isForMainFrame() { return mainFrame; }
            @Override public boolean isRedirect() { return false; }
            @Override public boolean hasGesture() { return false; }
            @Override public String getMethod() { return "GET"; }
            @Override public java.util.Map<String, String> getRequestHeaders() { return java.util.Collections.emptyMap(); }
        };
    }

    private static WebResourceError error(int code) {
        return new TestWebResourceError(code);
    }

    // ---- loading overlay ----

    @Test
    public void overlay_isShownWithSpinner_whileFirstPageLoads() {
        assertEquals(View.VISIBLE, overlay().getVisibility());
        assertEquals(View.VISIBLE, spinner().getVisibility());
        assertEquals(View.GONE, retry().getVisibility());
        assertEquals(activity.getString(R.string.loading), statusText());
    }

    @Test
    public void overlay_hidesWhenPageContentIsVisible() {
        client.onPageCommitVisible(web, "https://m.youtube.com");
        assertEquals(View.GONE, overlay().getVisibility());
    }

    @Test
    public void overlay_offersRetryAfterSlowLoad() {
        ShadowLooper.idleMainLooper(11, TimeUnit.SECONDS);
        assertEquals(View.VISIBLE, overlay().getVisibility());
        assertEquals(View.VISIBLE, spinner().getVisibility());
        assertEquals(View.VISIBLE, retry().getVisibility());
        assertEquals(activity.getString(R.string.loading_slow), statusText());
    }

    @Test
    public void slowLoadMessage_doesNotAppearAfterPageLoaded() {
        client.onPageCommitVisible(web, "https://m.youtube.com");
        ShadowLooper.idleMainLooper(30, TimeUnit.SECONDS);
        assertEquals(View.GONE, overlay().getVisibility());
    }

    @Test
    public void mainFrameError_showsOfflineMessageAndRetry() {
        client.onReceivedError(web, request("https://www.youtube.com/", true), error(WebViewClient.ERROR_HOST_LOOKUP));
        assertEquals(View.VISIBLE, overlay().getVisibility());
        assertEquals(View.GONE, spinner().getVisibility());
        assertEquals(View.VISIBLE, retry().getVisibility());
        assertEquals(activity.getString(R.string.load_error), statusText());
    }

    @Test
    public void mainFrameError_withOtherCode_showsGenericMessage() {
        client.onReceivedError(web, request("https://www.youtube.com/", true), error(WebViewClient.ERROR_BAD_URL));
        assertEquals(activity.getString(R.string.load_error_generic), statusText());
    }

    @Test
    public void subresourceError_isIgnored() {
        client.onReceivedError(web, request("https://i.ytimg.com/x.jpg", false), error(WebViewClient.ERROR_HOST_LOOKUP));
        assertEquals(activity.getString(R.string.loading), statusText());
        assertEquals(View.VISIBLE, spinner().getVisibility());
    }

    @Test
    public void errorPageCommit_doesNotHideErrorOverlay() {
        client.onReceivedError(web, request("https://www.youtube.com/", true), error(WebViewClient.ERROR_CONNECT));
        // the WebView then commits and finishes its own error page
        client.onPageCommitVisible(web, "https://www.youtube.com/");
        client.onPageFinished(web, "https://www.youtube.com/");
        assertEquals(View.VISIBLE, overlay().getVisibility());
        assertEquals(activity.getString(R.string.load_error), statusText());
    }

    @Test
    public void retry_reloadsFailedUrlAndShowsLoading() {
        String failed = "https://www.youtube.com/watch?v=abc";
        client.onReceivedError(web, request(failed, true), error(WebViewClient.ERROR_TIMEOUT));

        retry().performClick();

        assertEquals(failed, shadowOf(web).getLastLoadedUrl());
        assertEquals(activity.getString(R.string.loading), statusText());
        assertEquals(View.VISIBLE, spinner().getVisibility());
        assertEquals(View.GONE, retry().getVisibility());
    }

    @Test
    public void newPageAfterError_hidesOverlayOnceContentIsVisible() {
        client.onReceivedError(web, request("https://www.youtube.com/", true), error(WebViewClient.ERROR_CONNECT));
        retry().performClick();
        client.onPageStarted(web, "https://www.youtube.com/", null);
        client.onPageCommitVisible(web, "https://www.youtube.com/");
        assertEquals(View.GONE, overlay().getVisibility());
    }

    // ---- script injection ----

    @Test
    public void pageFinished_injectsBackgroundPlayScript_soNotificationCanStart() {
        client.onPageFinished(web, "https://m.youtube.com/watch?v=abc");
        // bgplay.js is injected last; "serviceRunning" only appears in that script
        String last = lastJs();
        assertTrue("bgplay.js not injected", last.contains("serviceRunning") && last.contains("Android.bgStart"));
    }

    // ---- idle tracking (for the "Continue watching?" prompt) ----

    private static final long HOUR_MS = 60L * 60 * 1000;

    @Test
    public void idle_isZeroWhileAppIsOnScreen() {
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofHours(3));
        assertEquals(0L, activity.getIdleMillis());
    }

    @Test
    public void idle_countsFromTheMomentTheAppLeftTheScreen() {
        controller.pause();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMinutes(59));
        assertTrue(activity.getIdleMillis() < HOUR_MS);
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMinutes(2));
        assertTrue(activity.getIdleMillis() >= HOUR_MS);
    }

    @Test
    public void idle_resetsWhenTheUserOpensOrTouchesTheApp() {
        controller.pause();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofHours(2));
        assertTrue(activity.getIdleMillis() >= HOUR_MS);

        activity.onUserInteraction();
        assertTrue(activity.getIdleMillis() < 1000);

        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofHours(2));
        controller.resume();
        assertEquals(0L, activity.getIdleMillis());
    }

    @Test
    public void idle_isZeroInPictureInPicture() {
        controller.pause();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofHours(2));
        pipChanged(true);
        assertEquals(0L, activity.getIdleMillis());
    }

    // ---- PiP ----

    private void pipChanged(boolean inPip) {
        activity.onPictureInPictureModeChanged(inPip, new Configuration());
    }

    private String lastJs() {
        return shadowOf(web).getLastEvaluatedJavascript();
    }

    @Test
    public void enteringPip_callsPIPlayer() {
        pipChanged(true);
        assertEquals("PIPlayer();", lastJs());
    }

    @Test
    public void expandingPip_whileActivityStarted_restoresPlayer() {
        pipChanged(true);
        pipChanged(false);
        assertEquals("removePIP();", lastJs());
    }

    @Test
    public void closingPip_whileActivityStopped_dismissesInsteadOfResuming() {
        pipChanged(true);
        controller.pause().stop();
        pipChanged(false);
        assertEquals("dismissPIP();", lastJs());
    }

    @Test
    public void afterRestart_expandingPipAgain_usesRestorePath() {
        controller.pause().stop();
        controller.start().resume();
        pipChanged(false);
        assertEquals("removePIP();", lastJs());
    }
}

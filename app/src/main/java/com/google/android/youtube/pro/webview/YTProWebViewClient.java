package com.google.android.youtube.pro.webview;

import android.content.Intent;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.youtube.pro.ForegroundService;
import com.google.android.youtube.pro.MainActivity;

import android.util.Log;

public class YTProWebViewClient extends WebViewClient {
	
	private final MainActivity activity;
	private final YTProWebView web;
	// Set when the main frame failed, so the error page the WebView then commits
	// doesn't make us hide the error overlay.
	private boolean mainFrameFailed = false;
	
	public YTProWebViewClient(MainActivity activity, YTProWebView web) {
		this.activity = activity;
		this.web = web;
	}
	
	@Override
	public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
		super.onPageStarted(view, url, favicon);
		Log.d("YTPRO_WVC", "Page started: " + url);
		mainFrameFailed = false;
	}

	@Override
	public void onPageCommitVisible(WebView view, String url) {
		super.onPageCommitVisible(view, url);
		if (!mainFrameFailed) activity.hideLoadingOverlay();
	}

	@Override
	public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
		super.onReceivedError(view, request, error);
		if (request.isForMainFrame()) {
			handleMainFrameError(request.getUrl().toString(), error.getErrorCode());
		}
	}

	@Override
	@SuppressWarnings("deprecation")
	public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
		super.onReceivedError(view, errorCode, description, failingUrl);
		if (android.os.Build.VERSION.SDK_INT < 23) {
			handleMainFrameError(failingUrl, errorCode);
		}
	}

	private void handleMainFrameError(String url, int errorCode) {
		mainFrameFailed = true;
		boolean noConnection = errorCode == ERROR_HOST_LOOKUP || errorCode == ERROR_CONNECT
			|| errorCode == ERROR_TIMEOUT || errorCode == ERROR_IO;
		activity.showLoadError(url, noConnection);
	}

	@Override
	public void onPageFinished(WebView view, String url) {
		Log.d("YTPRO_WVC", "Page finished: " + url);
		if (!mainFrameFailed) activity.hideLoadingOverlay();


		// First, create Trusted Types policy to bypass CSP
		String trustedTypesPolicy = "if(window.trustedTypes && window.trustedTypes.createPolicy && !window.trustedTypes.defaultPolicy) {" +
			"window.trustedTypes.createPolicy('default', {" +
			"createHTML: (string) => string," +
			"createScriptURL: (string) => string," +
			"createScript: (string) => string," +
			"createURL: (string) => string" +
			"});" +
			"}";

		web.evaluateJavascript(trustedTypesPolicy, null);

		// Create loader
		String createLoader = "if(!document.getElementById('ytproLoader')) { " +
			"var loader = document.createElement('div'); " +
			"loader.id = 'ytproLoader'; " +
			"loader.style.cssText = 'position:fixed;top:0;left:0;width:100%;height:3px;background:#3ea6ff;z-index:999999;display:none;'; " +
			"document.body.appendChild(loader); " +
			"}";
		web.evaluateJavascript(createLoader, null);

		// Detect navigation changes
		String detectNavigation = "var ytproLastUrl = window.location.href; " +
			"setInterval(() => { " +
			"if(window.location.href !== ytproLastUrl) { " +
			"ytproLastUrl = window.location.href; " +
			"var loader = document.getElementById('ytproLoader'); " +
			"if(loader) loader.style.display = 'block'; " +
			"setTimeout(() => { if(loader) loader.style.display = 'none'; }, 2000); " +
			"} " +
			"}, 100);";
		web.evaluateJavascript(detectNavigation, null);


		// Load InnerTube script first (required for download functionality)
		try {
			String innertubeContent = readAssetFile("scripts/innertube.js");
			String innertubeScript = "try { " + innertubeContent + " } catch(e) { console.error('InnerTube error:', e); }";
			web.evaluateJavascript(innertubeScript, null);
			Log.d("YTPRO_WVC", "InnerTube script injected inline");
		} catch(Exception e) {
			Log.e("YTPRO_WVC", "Failed to load InnerTube script", e);
		}

		// Load YTPro script inline (to bypass Trusted Types CSP)
		try {
			String scriptContent = readAssetFile("scripts/ytpro.js");
			String inlineScript = "try { " + scriptContent + " } catch(e) { console.error('YTPro error:', e); }";
			web.evaluateJavascript(inlineScript, null);
			Log.d("YTPRO_WVC", "YTPro script injected inline");
		} catch(Exception e) {
			Log.e("YTPRO_WVC", "Failed to load YTPro script", e);
		}

		// Background play + media notification (play/pause/next/seek). It bridges the page's media
		// session to ForegroundService via Android.bgStart/bgPlay/..., and defines playVideo()/pauseVideo().
		// Loaded after ytpro.js because it reads pauseAllowed / PIPause from it.
		try {
			String bgContent = readAssetFile("scripts/bgplay.js");
			String bgScript = "try { " + bgContent + " } catch(e) { console.error('BgPlay error:', e); }";
			web.evaluateJavascript(bgScript, null);
			Log.d("YTPRO_WVC", "BgPlay script injected inline");
		} catch(Exception e) {
			Log.e("YTPRO_WVC", "Failed to load BgPlay script", e);
		}


		if (!url.contains("youtube.com/watch") && !url.contains("youtube.com/shorts") && activity.isPlaying) {
			activity.isPlaying = false;
			activity.mediaSession = false;
			activity.stopService(new Intent(activity.getApplicationContext(), ForegroundService.class));
		}
		super.onPageFinished(view, url);
	}

	private String readAssetFile(String filename) throws Exception {
		java.io.InputStream is = activity.getAssets().open(filename);
		java.util.Scanner scanner = new java.util.Scanner(is).useDelimiter("\\A");
		return scanner.hasNext() ? scanner.next() : "";
	}
}

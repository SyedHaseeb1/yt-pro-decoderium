package com.google.android.youtube.pro.utils;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

/**
 * Remembers what was playing, so a "Resume" notification can be offered when a Bluetooth
 * audio device reconnects after the app was closed. Written by the page every few seconds
 * (see ytproResumeTick in ytpro.js) and by the pause/ended events.
 */
public final class ResumeStore {

    /** A saved state older than this is considered stale and is never offered. */
    public static final long MAX_AGE_MS = 24L * 60 * 60 * 1000;

    private static final String PREFS = "YTPRO_RESUME";

    public static final class State {
        public final String url;
        public final long positionSec;
        public final String title;
        public final boolean playing;
        public final long savedAtMs;

        State(String url, long positionSec, String title, boolean playing, long savedAtMs) {
            this.url = url;
            this.positionSec = positionSec;
            this.title = title;
            this.playing = playing;
            this.savedAtMs = savedAtMs;
        }
    }

    private ResumeStore() {}

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static void save(Context c, String url, double positionSec, String title, boolean playing) {
        if (!isWatchUrl(url)) return;
        prefs(c).edit()
                .putString("url", url)
                .putLong("pos", Math.max(0, (long) positionSec))
                .putString("title", title == null ? "" : title)
                .putBoolean("playing", playing)
                .putLong("at", System.currentTimeMillis())
                .apply();
    }

    public static void clear(Context c) {
        prefs(c).edit().clear().apply();
    }

    /** The saved state, or null if nothing is saved. */
    public static State get(Context c) {
        SharedPreferences p = prefs(c);
        String url = p.getString("url", null);
        if (url == null) return null;
        return new State(url, p.getLong("pos", 0), p.getString("title", ""),
                p.getBoolean("playing", false), p.getLong("at", 0));
    }

    /** True if the app was closed while this was playing, and it is recent enough to offer. */
    public static boolean isResumable(State s, long nowMs) {
        return s != null && s.playing && nowMs - s.savedAtMs <= MAX_AGE_MS && nowMs >= s.savedAtMs;
    }

    static boolean isWatchUrl(String url) {
        if (url == null) return false;
        Uri u = Uri.parse(url);
        String host = u.getHost();
        if (host == null) return false;
        boolean yt = host.equals("youtube.com") || host.endsWith(".youtube.com");
        return yt && "/watch".equals(u.getPath()) && u.getQueryParameter("v") != null;
    }

    /** The saved watch URL with its start time (t=) replaced by the saved position. */
    public static String buildResumeUrl(String url, long positionSec) {
        Uri u = Uri.parse(url);
        Uri.Builder b = u.buildUpon().clearQuery();
        for (String name : u.getQueryParameterNames()) {
            if (name.equals("t") || name.equals("start")) continue;
            for (String v : u.getQueryParameters(name)) b.appendQueryParameter(name, v);
        }
        if (positionSec > 0) b.appendQueryParameter("t", positionSec + "s");
        return b.build().toString();
    }

    public static String formatPosition(long sec) {
        long h = sec / 3600, m = (sec % 3600) / 60, s = sec % 60;
        return h > 0 ? String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s)
                : String.format(java.util.Locale.US, "%d:%02d", m, s);
    }
}

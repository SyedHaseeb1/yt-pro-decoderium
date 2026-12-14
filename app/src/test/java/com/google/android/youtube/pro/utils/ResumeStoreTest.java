package com.google.android.youtube.pro.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class ResumeStoreTest {

    private Context ctx;
    private static final String WATCH = "https://m.youtube.com/watch?v=abc123";

    @Before
    public void setUp() {
        ctx = ApplicationProvider.getApplicationContext();
        ResumeStore.clear(ctx);
    }

    @Test
    public void nothingSaved_returnsNull() {
        assertNull(ResumeStore.get(ctx));
    }

    @Test
    public void saveThenGet_roundTrips() {
        ResumeStore.save(ctx, WATCH, 754.9, "My video", true);
        ResumeStore.State s = ResumeStore.get(ctx);
        assertNotNull(s);
        assertEquals(WATCH, s.url);
        assertEquals(754L, s.positionSec);
        assertEquals("My video", s.title);
        assertTrue(s.playing);
    }

    @Test
    public void nonWatchPages_areNotSaved() {
        ResumeStore.save(ctx, "https://m.youtube.com/", 10, "Home", true);
        ResumeStore.save(ctx, "https://m.youtube.com/shorts/xyz", 3, "Short", true);
        ResumeStore.save(ctx, "https://example.com/watch?v=abc", 10, "Other site", true);
        ResumeStore.save(ctx, "https://notyoutube.com/watch?v=abc", 10, "Lookalike", true);
        ResumeStore.save(ctx, null, 10, "x", true);
        assertNull(ResumeStore.get(ctx));
    }

    @Test
    public void laterSave_overwritesEarlier_soPauseMarksNotPlaying() {
        ResumeStore.save(ctx, WATCH, 10, "t", true);
        ResumeStore.save(ctx, WATCH, 20, "t", false);
        ResumeStore.State s = ResumeStore.get(ctx);
        assertFalse(s.playing);
        assertEquals(20L, s.positionSec);
    }

    @Test
    public void negativePosition_isClampedToZero() {
        ResumeStore.save(ctx, WATCH, -5, "t", true);
        assertEquals(0L, ResumeStore.get(ctx).positionSec);
    }

    @Test
    public void isResumable_onlyWhenPlayingAndFresh() {
        ResumeStore.save(ctx, WATCH, 10, "t", true);
        ResumeStore.State s = ResumeStore.get(ctx);
        long now = s.savedAtMs;

        assertTrue(ResumeStore.isResumable(s, now + 1_000));
        assertTrue(ResumeStore.isResumable(s, now + ResumeStore.MAX_AGE_MS));
        assertFalse("stale", ResumeStore.isResumable(s, now + ResumeStore.MAX_AGE_MS + 1));
        assertFalse("clock went backwards", ResumeStore.isResumable(s, now - 1));
        assertFalse(ResumeStore.isResumable(null, now));

        ResumeStore.save(ctx, WATCH, 10, "t", false);
        assertFalse("paused by the user", ResumeStore.isResumable(ResumeStore.get(ctx), now + 1_000));
    }

    @Test
    public void buildResumeUrl_addsStartTime() {
        assertEquals("https://m.youtube.com/watch?v=abc123&t=90s", ResumeStore.buildResumeUrl(WATCH, 90));
    }

    @Test
    public void buildResumeUrl_replacesOldTimeAndKeepsOtherParams() {
        String url = "https://m.youtube.com/watch?v=abc123&list=PL1&t=5s&start=7";
        String out = ResumeStore.buildResumeUrl(url, 125);
        android.net.Uri u = android.net.Uri.parse(out);
        assertEquals("abc123", u.getQueryParameter("v"));
        assertEquals("PL1", u.getQueryParameter("list"));
        assertEquals("125s", u.getQueryParameter("t"));
        assertNull(u.getQueryParameter("start"));
        assertEquals(1, u.getQueryParameters("t").size());
    }

    @Test
    public void buildResumeUrl_atZero_hasNoTimeParam() {
        assertEquals(WATCH, ResumeStore.buildResumeUrl(WATCH + "&t=30s", 0));
    }

    @Test
    public void formatPosition_usesMinutesAndHours() {
        assertEquals("0:05", ResumeStore.formatPosition(5));
        assertEquals("12:34", ResumeStore.formatPosition(754));
        assertEquals("1:01:01", ResumeStore.formatPosition(3661));
    }
}

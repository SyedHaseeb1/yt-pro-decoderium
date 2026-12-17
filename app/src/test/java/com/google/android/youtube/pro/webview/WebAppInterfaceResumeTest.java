package com.google.android.youtube.pro.webview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.android.youtube.pro.MainActivity;
import com.google.android.youtube.pro.R;
import com.google.android.youtube.pro.utils.ResumeStore;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

@RunWith(RobolectricTestRunner.class)
public class WebAppInterfaceResumeTest {

    private ActivityController<MainActivity> controller;
    private MainActivity activity;
    private WebAppInterface bridge;

    @Before
    public void setUp() {
        controller = Robolectric.buildActivity(MainActivity.class).create().start().resume();
        activity = controller.get();
        ResumeStore.clear(activity);
        bridge = new WebAppInterface(activity, activity.findViewById(R.id.web));
    }

    @Test
    public void saveProgress_storesWhatThePageReports() {
        bridge.saveProgress("https://m.youtube.com/watch?v=abc123", 61.7, true, "Title");
        ResumeStore.State s = ResumeStore.get(activity);
        assertNotNull(s);
        assertEquals(61L, s.positionSec);
        assertEquals("Title", s.title);
        assertTrue(s.playing);
    }

    @Test
    public void saveProgress_pauseOverwritesPlaying() {
        bridge.saveProgress("https://m.youtube.com/watch?v=abc123", 10, true, "Title");
        bridge.saveProgress("https://m.youtube.com/watch?v=abc123", 12, false, "Title");
        assertFalse(ResumeStore.get(activity).playing);
    }

    @Test
    public void saveProgress_ignoresNonWatchPages() {
        bridge.saveProgress("https://m.youtube.com/", 10, true, "Home");
        assertNull(ResumeStore.get(activity));
    }

    @Test
    public void getIdleMillis_exposesTheActivitysIdleTime() {
        assertEquals(0L, bridge.getIdleMillis());
        controller.pause();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMinutes(90));
        assertTrue(bridge.getIdleMillis() >= 60L * 60 * 1000);
    }

    @Test
    public void activityLifecycle_togglesIsRunning() {
        assertTrue(MainActivity.isRunning);
        controller.pause().stop().destroy();
        assertFalse(MainActivity.isRunning);
    }
}

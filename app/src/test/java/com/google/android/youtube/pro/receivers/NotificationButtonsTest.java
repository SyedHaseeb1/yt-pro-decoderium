package com.google.android.youtube.pro.receivers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.webkit.ValueCallback;

import androidx.test.core.app.ApplicationProvider;

import com.google.android.youtube.pro.webview.YTProWebView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
public class NotificationButtonsTest {

    private Context ctx;

    @Before
    public void setUp() {
        ctx = ApplicationProvider.getApplicationContext();
    }

    /** The notification's PendingIntents target this class explicitly, so it must be in the manifest. */
    @Test
    public void notificationActionReceiver_isDeclaredInManifest() throws Exception {
        ActivityInfo info = ctx.getPackageManager().getReceiverInfo(
                new ComponentName(ctx, NotificationActionReceiver.class), 0);
        assertNotNull(info);
        assertEquals(NotificationActionReceiver.class.getName(), info.name);
    }

    /** Every component named in the manifest must be a real class (a moved class breaks silently). */
    @Test
    public void everyManifestComponent_resolvesToAClass() throws Exception {
        PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(),
                PackageManager.GET_ACTIVITIES | PackageManager.GET_RECEIVERS | PackageManager.GET_SERVICES);
        List<String> names = new ArrayList<>();
        if (pi.activities != null) for (ActivityInfo a : pi.activities) names.add(a.name);
        if (pi.receivers != null) for (ActivityInfo a : pi.receivers) names.add(a.name);
        if (pi.services != null) for (ServiceInfo s : pi.services) names.add(s.name);
        assertTrue("manifest components not found", names.size() >= 5);
        for (String n : names) {
            try {
                Class.forName(n);
            } catch (ClassNotFoundException e) {
                throw new AssertionError("Manifest declares a class that doesn't exist: " + n, e);
            }
        }
    }

    @Test
    public void buttonPress_isForwardedAsAppScopedBroadcast() {
        new NotificationActionReceiver().onReceive(ctx, new Intent("PAUSE_ACTION"));

        List<Intent> sent = shadowOf((android.app.Application) ctx).getBroadcastIntents();
        assertEquals(1, sent.size());
        assertEquals("TRACKS_TRACKS", sent.get(0).getAction());
        assertEquals("PAUSE_ACTION", sent.get(0).getStringExtra("actionname"));
        assertEquals(ctx.getPackageName(), sent.get(0).getPackage());
    }

    static class RecordingWebView extends YTProWebView {
        final List<String> js = new ArrayList<>();
        RecordingWebView(Context c) { super(c); }
        @Override
        public void evaluateJavascript(String script, ValueCallback<String> cb) { js.add(script); }
    }

    /** Button -> NotificationActionReceiver -> broadcast -> MediaCommandReceiver -> page function. */
    @Test
    public void eachButton_endsUpCallingTheMatchingPageFunction() {
        String[][] cases = {
                {"PLAY_ACTION", "playVideo();"},
                {"PAUSE_ACTION", "pauseVideo();"},
                {"NEXT_ACTION", "ytproNext();"},
                {"PREV_ACTION", "ytproPrev();"},
        };
        RecordingWebView web = new RecordingWebView(ctx);
        MediaCommandReceiver media = new MediaCommandReceiver(web);

        for (String[] c : cases) {
            shadowOf((android.app.Application) ctx).clearBroadcastIntents();
            new NotificationActionReceiver().onReceive(ctx, new Intent(c[0]));
            Intent broadcast = shadowOf((android.app.Application) ctx).getBroadcastIntents().get(0);
            media.onReceive(ctx, broadcast);
            assertEquals(c[0], c[1], web.js.get(web.js.size() - 1));
        }
        assertEquals(4, web.js.size());
    }

    @Test
    public void seekFromSession_callsSeekTo() {
        RecordingWebView web = new RecordingWebView(ctx);
        new MediaCommandReceiver(web).onReceive(ctx,
                new Intent("TRACKS_TRACKS").putExtra("actionname", "SEEKTO").putExtra("pos", "42000"));
        assertEquals("seekTo('42000');", web.js.get(0));
    }
}

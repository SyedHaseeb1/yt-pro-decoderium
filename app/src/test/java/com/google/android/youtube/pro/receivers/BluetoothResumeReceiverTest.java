package com.google.android.youtube.pro.receivers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Notification;
import android.app.NotificationManager;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import androidx.test.core.app.ApplicationProvider;

import com.google.android.youtube.pro.MainActivity;
import com.google.android.youtube.pro.utils.ResumeStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowNotificationManager;
import org.robolectric.shadows.ShadowPendingIntent;

@RunWith(RobolectricTestRunner.class)
public class BluetoothResumeReceiverTest {

    private static final String WATCH = "https://m.youtube.com/watch?v=abc123";

    private Context ctx;
    private ShadowNotificationManager notifications;
    private final BluetoothResumeReceiver receiver = new BluetoothResumeReceiver();

    @Before
    public void setUp() {
        ctx = ApplicationProvider.getApplicationContext();
        ResumeStore.clear(ctx);
        MainActivity.isRunning = false;
        notifications = shadowOf((NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE));
    }

    @After
    public void tearDown() {
        MainActivity.isRunning = false;
    }

    private Intent connected() {
        return new Intent(BluetoothDevice.ACTION_ACL_CONNECTED);
    }

    @Test
    public void appClosedWhilePlaying_postsResumeNotificationWithTimestampedLink() {
        ResumeStore.save(ctx, WATCH, 754, "My video", true);

        receiver.onReceive(ctx, connected());

        Notification n = notifications.getNotification(BluetoothResumeReceiver.NOTIFICATION_ID);
        assertNotNull("expected a resume notification", n);
        assertEquals("My video · 12:34", n.extras.getCharSequence(Notification.EXTRA_TEXT).toString());

        Intent open = shadowOf(n.contentIntent).getSavedIntent();
        assertEquals(Intent.ACTION_VIEW, open.getAction());
        assertEquals(MainActivity.class.getName(), open.getComponent().getClassName());
        Uri link = open.getData();
        assertEquals("abc123", link.getQueryParameter("v"));
        assertEquals("754s", link.getQueryParameter("t"));
        assertTrue((n.flags & Notification.FLAG_AUTO_CANCEL) != 0);
    }

    @Test
    public void userHadPaused_noNotification() {
        ResumeStore.save(ctx, WATCH, 754, "My video", false);
        receiver.onReceive(ctx, connected());
        assertEquals(0, notifications.size());
    }

    @Test
    public void nothingSaved_noNotification() {
        receiver.onReceive(ctx, connected());
        assertEquals(0, notifications.size());
    }

    @Test
    public void appStillRunning_noNotification_becauseInAppResumeHandlesIt() {
        ResumeStore.save(ctx, WATCH, 754, "My video", true);
        MainActivity.isRunning = true;
        receiver.onReceive(ctx, connected());
        assertEquals(0, notifications.size());
    }

    @Test
    public void otherBroadcasts_areIgnored() {
        ResumeStore.save(ctx, WATCH, 754, "My video", true);
        receiver.onReceive(ctx, new Intent(BluetoothDevice.ACTION_ACL_DISCONNECTED));
        receiver.onReceive(ctx, new Intent("android.intent.action.BOOT_COMPLETED"));
        receiver.onReceive(ctx, null);
        assertEquals(0, notifications.size());
    }

    @Test
    public void unknownDevice_isAllowed() {
        assertTrue(BluetoothResumeReceiver.isAudioDevice(null));
    }

    @Test
    public void secondConnect_updatesTheSameNotification() {
        ResumeStore.save(ctx, WATCH, 100, "My video", true);
        receiver.onReceive(ctx, connected());
        receiver.onReceive(ctx, connected());
        assertEquals(1, notifications.size());
    }
}

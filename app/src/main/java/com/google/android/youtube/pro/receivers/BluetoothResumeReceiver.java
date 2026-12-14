package com.google.android.youtube.pro.receivers;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.util.Log;

import com.google.android.youtube.pro.MainActivity;
import com.google.android.youtube.pro.R;
import com.google.android.youtube.pro.utils.ResumeStore;

/**
 * Wakes up (even if the app was closed) when a Bluetooth device connects and, if the app was
 * closed while a video was playing, offers a "Resume" notification. A background receiver can't
 * open the app itself on Android 10+, so the user taps the notification to continue.
 */
public class BluetoothResumeReceiver extends BroadcastReceiver {

    private static final String TAG = "YTPRO_BTRESUME";
    public static final String CHANNEL_ID = "Resume";
    public static final int NOTIFICATION_ID = 4242;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !BluetoothDevice.ACTION_ACL_CONNECTED.equals(intent.getAction())) return;

        // If the app is alive, BluetoothAudioMonitor already resumes the video itself.
        if (MainActivity.isRunning) return;

        BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
        if (!isAudioDevice(device)) return;

        ResumeStore.State state = ResumeStore.get(context);
        if (!ResumeStore.isResumable(state, System.currentTimeMillis())) return;

        Log.d(TAG, "Offering resume at " + state.positionSec + "s");
        showNotification(context, state);
    }

    /** Watches, keyboards etc. shouldn't trigger it. Unknown class (null) is allowed. */
    static boolean isAudioDevice(BluetoothDevice device) {
        if (device == null) return true;
        BluetoothClass cls;
        try {
            cls = device.getBluetoothClass();
        } catch (SecurityException e) {
            return true; // permission not granted: can't tell, so don't block
        }
        return cls == null || cls.getMajorDeviceClass() == BluetoothClass.Device.Major.AUDIO_VIDEO;
    }

    static void showNotification(Context context, ResumeStore.State state) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(
                    CHANNEL_ID, context.getString(R.string.resume_channel), NotificationManager.IMPORTANCE_DEFAULT));
        }

        Intent open = new Intent(context, MainActivity.class)
                .setAction(Intent.ACTION_VIEW)
                .setData(Uri.parse(ResumeStore.buildResumeUrl(state.url, state.positionSec)))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(context, NOTIFICATION_ID, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        String detail = (state.title.isEmpty() ? "" : state.title + " · ")
                + ResumeStore.formatPosition(state.positionSec);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(context, CHANNEL_ID)
                : new Notification.Builder(context);
        b.setSmallIcon(Build.VERSION.SDK_INT >= 26 ? R.drawable.notification : R.mipmap.app_icon)
                .setContentTitle(context.getString(R.string.resume_title))
                .setContentText(detail)
                .setContentIntent(pi)
                .setAutoCancel(true);

        try {
            nm.notify(NOTIFICATION_ID, b.build());
        } catch (SecurityException e) {
            Log.w(TAG, "Notification permission not granted", e);
        }
    }
}

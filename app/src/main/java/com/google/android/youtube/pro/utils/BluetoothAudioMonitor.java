package com.google.android.youtube.pro.utils;

import android.content.Context;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.webkit.WebView;

/**
 * Pauses playback when a Bluetooth audio output (A2DP / BLE headset) goes away and
 * resumes it when one comes back, but only if that pause was caused by the disconnect
 * (a manual play in between cancels the pending resume).
 *
 * Uses AudioDeviceCallback, which needs no Bluetooth runtime permission. Requires API 23+;
 * on older versions this class does nothing.
 */
public class BluetoothAudioMonitor {

    private static final String TAG = "YTPRO_BT";

    private final Context context;
    private final WebView web;
    private AudioManager audioManager;
    private AudioDeviceCallback callback;
    private boolean resumeOnReconnect = false;

    public BluetoothAudioMonitor(Context context, WebView web) {
        this.context = context.getApplicationContext();
        this.web = web;
    }

    public void start() {
        if (Build.VERSION.SDK_INT < 23 || callback != null) return;

        audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (audioManager == null) return;

        callback = new AudioDeviceCallback() {
            @Override
            public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) {
                handleDevicesRemoved(removedDevices);
            }

            @Override
            public void onAudioDevicesAdded(AudioDeviceInfo[] addedDevices) {
                handleDevicesAdded(addedDevices);
            }
        };
        audioManager.registerAudioDeviceCallback(callback, new Handler(Looper.getMainLooper()));
    }

    public void stop() {
        if (Build.VERSION.SDK_INT >= 23 && audioManager != null && callback != null) {
            audioManager.unregisterAudioDeviceCallback(callback);
        }
        callback = null;
    }

    void handleDevicesRemoved(AudioDeviceInfo[] devices) {
        if (containsBluetoothOutput(devices)) {
            Log.d(TAG, "Bluetooth output removed");
            pauseForDisconnect();
        }
    }

    void handleDevicesAdded(AudioDeviceInfo[] devices) {
        if (containsBluetoothOutput(devices)) {
            Log.d(TAG, "Bluetooth output added");
            resumeAfterReconnect();
        }
    }

    static boolean containsBluetoothOutput(AudioDeviceInfo[] devices) {
        if (Build.VERSION.SDK_INT < 23 || devices == null) return false;
        for (AudioDeviceInfo d : devices) {
            if (!d.isSink()) continue;
            int type = d.getType();
            if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) return true;
            if (Build.VERSION.SDK_INT >= 31 && type == AudioDeviceInfo.TYPE_BLE_HEADSET) return true;
        }
        return false;
    }

    private void pauseForDisconnect() {
        // Arm the resume only if the page confirms the video was playing and we paused it.
        web.evaluateJavascript(
                "typeof ytproBtPause==='function'&&ytproBtPause();",
                value -> {
                    resumeOnReconnect = "true".equals(value);
                    Log.d(TAG, "Paused for disconnect=" + resumeOnReconnect);
                });
    }

    private void resumeAfterReconnect() {
        if (!resumeOnReconnect) return;
        resumeOnReconnect = false;
        web.evaluateJavascript("typeof ytproBtResume==='function'&&ytproBtResume();", null);
    }
}

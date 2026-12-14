package com.google.android.youtube.pro.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.webkit.ValueCallback;
import android.webkit.WebView;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.AudioDeviceInfoBuilder;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
public class BluetoothAudioMonitorTest {

    /** WebView that records scripts and answers evaluateJavascript with a canned value. */
    static class RecordingWebView extends WebView {
        final List<String> scripts = new ArrayList<>();
        String nextResult = "true";

        RecordingWebView(Context c) {
            super(c);
        }

        @Override
        public void evaluateJavascript(String script, ValueCallback<String> resultCallback) {
            scripts.add(script);
            if (resultCallback != null) resultCallback.onReceiveValue(nextResult);
        }
    }

    private RecordingWebView web;
    private BluetoothAudioMonitor monitor;

    private static final int ROLE_SOURCE = 1; // android.media.AudioPort.ROLE_SOURCE
    private static final int ROLE_SINK = 2;   // android.media.AudioPort.ROLE_SINK

    /** Robolectric's builder leaves the port role unset, so set it to make isSink() meaningful. */
    private static AudioDeviceInfo device(int type, boolean sink) {
        AudioDeviceInfo info = AudioDeviceInfoBuilder.newBuilder().setType(type).build();
        Object port = ReflectionHelpers.getField(info, "mPort");
        ReflectionHelpers.setField(port, "mRole", sink ? ROLE_SINK : ROLE_SOURCE);
        return info;
    }

    private static AudioDeviceInfo device(int type) {
        return device(type, true);
    }

    @Before
    public void setUp() {
        Context ctx = ApplicationProvider.getApplicationContext();
        web = new RecordingWebView(ctx);
        monitor = new BluetoothAudioMonitor(ctx, web);
    }

    @Test
    public void a2dpOutput_isDetected() {
        assertTrue(BluetoothAudioMonitor.containsBluetoothOutput(
                new AudioDeviceInfo[]{device(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)}));
    }

    @Test
    public void bleHeadsetOutput_isDetected() {
        assertTrue(BluetoothAudioMonitor.containsBluetoothOutput(
                new AudioDeviceInfo[]{device(AudioDeviceInfo.TYPE_BLE_HEADSET)}));
    }

    @Test
    public void nonBluetoothOrNonSinkDevices_areIgnored() {
        assertFalse(BluetoothAudioMonitor.containsBluetoothOutput(new AudioDeviceInfo[]{
                device(AudioDeviceInfo.TYPE_WIRED_HEADPHONES),
                device(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER),
                device(AudioDeviceInfo.TYPE_BLUETOOTH_SCO),
                device(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, false)}));
        assertFalse(BluetoothAudioMonitor.containsBluetoothOutput(null));
    }

    @Test
    public void disconnect_pausesViaPage() {
        monitor.handleDevicesRemoved(new AudioDeviceInfo[]{device(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)});
        assertEquals(1, web.scripts.size());
        assertTrue(web.scripts.get(0).contains("ytproBtPause()"));
    }

    @Test
    public void disconnectOfOtherDevice_doesNothing() {
        monitor.handleDevicesRemoved(new AudioDeviceInfo[]{device(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)});
        assertTrue(web.scripts.isEmpty());
    }

    @Test
    public void reconnect_resumesOnlyAfterOurPause() {
        AudioDeviceInfo[] bt = {device(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)};
        web.nextResult = "true"; // page says it paused a playing video
        monitor.handleDevicesRemoved(bt);
        monitor.handleDevicesAdded(bt);

        assertEquals(2, web.scripts.size());
        assertTrue(web.scripts.get(1).contains("ytproBtResume()"));

        // A second reconnect must not resume again.
        monitor.handleDevicesAdded(bt);
        assertEquals(2, web.scripts.size());
    }

    @Test
    public void reconnect_doesNotResumeIfVideoWasNotPlaying() {
        AudioDeviceInfo[] bt = {device(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)};
        web.nextResult = "false"; // nothing was playing, nothing paused
        monitor.handleDevicesRemoved(bt);
        monitor.handleDevicesAdded(bt);
        assertEquals(1, web.scripts.size());
    }

    @Test
    public void reconnectWithoutPriorDisconnect_doesNothing() {
        monitor.handleDevicesAdded(new AudioDeviceInfo[]{device(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)});
        assertTrue(web.scripts.isEmpty());
    }
}

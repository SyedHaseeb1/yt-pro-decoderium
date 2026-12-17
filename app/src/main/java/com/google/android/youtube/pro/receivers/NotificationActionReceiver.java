package com.google.android.youtube.pro.receivers;


import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public class NotificationActionReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        // Scoped to this app so only MainActivity's MediaCommandReceiver gets it.
        context.sendBroadcast(new Intent("TRACKS_TRACKS")
                .setPackage(context.getPackageName())
                .putExtra("actionname", intent.getAction()));
    }
}

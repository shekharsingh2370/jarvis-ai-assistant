package com.jarvis.assistant.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import com.jarvis.assistant.MainActivity;
import com.jarvis.assistant.R;

public class JarvisForegroundService extends Service {
    private static final String CHANNEL_ID = "jarvis_voice_channel";
    public static final String ACTION_STOP = "com.jarvis.assistant.STOP_SERVICE";

    @Override
    public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, getString(R.string.notification_channel_name), NotificationManager.IMPORTANCE_LOW);
            NotificationManager mgr = getSystemService(NotificationManager.class);
            if (mgr != null) mgr.createNotificationChannel(ch);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        open.putExtra("auto_listen", true);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification n = new Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_jarvis_logo)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText("Voice Lock Ready • Tap to speak to JARVIS")
            .setContentIntent(pi)
            .setOngoing(true)
            .build();
        startForeground(1001, n);
        return START_STICKY;
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}

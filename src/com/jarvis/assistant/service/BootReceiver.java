package com.jarvis.assistant.service;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import com.jarvis.assistant.core.Prefs;

/**
 * Restarts JARVIS background voice service automatically after device reboot
 * if the user enabled Background Mode + Auto-start.
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        Prefs prefs = new Prefs(context);
        if (prefs.isBgServiceEnabled() && prefs.isAutoStartOnBoot()) {
            Intent si = new Intent(context, JarvisForegroundService.class);
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(si);
                } else {
                    context.startService(si);
                }
            } catch (Exception ignored) {}
        }
    }
}

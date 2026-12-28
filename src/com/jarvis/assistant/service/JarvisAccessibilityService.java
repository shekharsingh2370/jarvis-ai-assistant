package com.jarvis.assistant.service;

import android.accessibilityservice.AccessibilityService;
import android.os.Build;
import android.view.accessibility.AccessibilityEvent;

public class JarvisAccessibilityService extends AccessibilityService {
    public static volatile JarvisAccessibilityService instance = null;

    @Override protected void onServiceConnected() { super.onServiceConnected(); instance = this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() {}
    @Override public void onDestroy() { super.onDestroy(); instance = null; }

    public boolean runAction(String name) {
        int a;
        switch (name) {
            case "back": a = GLOBAL_ACTION_BACK; break;
            case "home": a = GLOBAL_ACTION_HOME; break;
            case "recents": a = GLOBAL_ACTION_RECENTS; break;
            case "notifications": a = GLOBAL_ACTION_NOTIFICATIONS; break;
            case "quick_settings": a = GLOBAL_ACTION_QUICK_SETTINGS; break;
            case "lock": if (Build.VERSION.SDK_INT >= 28) a = GLOBAL_ACTION_LOCK_SCREEN; else return false; break;
            case "screenshot": if (Build.VERSION.SDK_INT >= 28) a = GLOBAL_ACTION_TAKE_SCREENSHOT; else return false; break;
            default: return false;
        }
        return performGlobalAction(a);
    }
}

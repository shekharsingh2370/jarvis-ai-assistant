package com.jarvis.assistant.core;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.provider.AlarmClock;
import android.provider.ContactsContract;
import android.provider.MediaStore;
import android.provider.Settings;
import com.jarvis.assistant.service.JarvisAccessibilityService;
import java.net.URLEncoder;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class PhoneController {
    private final Context ctx;
    private boolean torchOn = false;

    public PhoneController(Context ctx) { this.ctx = ctx; }
    public boolean isTorchOn() { return torchOn; }

    public String setFlashlight(boolean enable) {
        try {
            CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            String chosen = null;
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics c = cm.getCameraCharacteristics(id);
                Boolean flash = c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                Integer lens = c.get(CameraCharacteristics.LENS_FACING);
                if (Boolean.TRUE.equals(flash) && lens != null && lens == CameraCharacteristics.LENS_FACING_BACK) {
                    chosen = id; break;
                }
            }
            if (chosen == null && cm.getCameraIdList().length > 0) chosen = cm.getCameraIdList()[0];
            if (chosen == null) return "Is phone me flashlight nahi mili.";
            cm.setTorchMode(chosen, enable);
            torchOn = enable;
            return enable ? "Flashlight ON kar di hai, Boss." : "Flashlight OFF kar di hai.";
        } catch (Exception e) {
            return "Flashlight error: " + e.getMessage();
        }
    }

    public String adjustVolume(String mode, Integer percent) {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        int stream = AudioManager.STREAM_MUSIC;
        int max = am.getStreamMaxVolume(stream);
        int cur = am.getStreamVolume(stream);
        int target = cur;
        switch (mode) {
            case "UP": target = Math.min(max, cur + Math.max(1, max / 5)); break;
            case "DOWN": target = Math.max(0, cur - Math.max(1, max / 5)); break;
            case "MAX": target = max; break;
            case "MUTE": target = 0; break;
            case "SET":
                int p = Math.max(0, Math.min(100, percent == null ? 50 : percent));
                target = (max * p) / 100;
                break;
        }
        am.setStreamVolume(stream, target, AudioManager.FLAG_SHOW_UI);
        return "Volume " + (target * 100 / Math.max(1, max)) + "% set kar diya hai, Boss.";
    }

    public String adjustBrightness(Integer deltaPct, Integer absPct) {
        if (!Settings.System.canWrite(ctx)) {
            Intent i = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return "Brightness control ke liye 'Modify system settings' allow karein — settings khol di hai.";
        }
        try {
            Settings.System.putInt(ctx.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            int cur = Settings.System.getInt(ctx.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128);
            int target = absPct != null
                ? (Math.max(5, Math.min(100, absPct)) * 255) / 100
                : Math.max(10, Math.min(255, cur + ((deltaPct == null ? 0 : deltaPct) * 255) / 100));
            Settings.System.putInt(ctx.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, target);
            return "Screen brightness " + (target * 100 / 255) + "% set kar di hai, Boss.";
        } catch (Exception e) {
            return "Brightness error: " + e.getMessage();
        }
    }

    public String openApp(String rawQuery) {
        String q = rawQuery.toLowerCase(Locale.ROOT).trim();
        if (q.contains("camera") || q.contains("कैमरा")) return tryLaunch(new Intent(MediaStore.ACTION_IMAGE_CAPTURE), "Camera khol diya hai, Boss.");
        if (q.contains("setting") || q.contains("सेटिंग")) return tryLaunch(new Intent(Settings.ACTION_SETTINGS), "Settings khol di hai.");
        if (q.contains("dialer") || q.equals("phone")) return tryLaunch(new Intent(Intent.ACTION_DIAL), "Phone dialer khol diya hai.");
        if (q.contains("alarm") || q.contains("clock") || q.contains("घड़ी")) return tryLaunch(new Intent(AlarmClock.ACTION_SHOW_ALARMS), "Clock khol diya hai.");

        Map<String, String> aliases = new LinkedHashMap<>();
        aliases.put("whatsapp", "com.whatsapp");
        aliases.put("youtube", "com.google.android.youtube");
        aliases.put("instagram", "com.instagram.android");
        aliases.put("insta", "com.instagram.android");
        aliases.put("facebook", "com.facebook.katana");
        aliases.put("chrome", "com.android.chrome");
        aliases.put("maps", "com.google.android.apps.maps");
        aliases.put("gmail", "com.google.android.gm");
        aliases.put("spotify", "com.spotify.music");
        aliases.put("telegram", "org.telegram.messenger");
        aliases.put("snapchat", "com.snapchat.android");
        aliases.put("paytm", "net.one97.paytm");
        aliases.put("phonepe", "com.phonepe.app");
        aliases.put("gpay", "com.google.android.apps.nbu.paisa.user");
        aliases.put("play store", "com.android.vending");
        aliases.put("playstore", "com.android.vending");

        PackageManager pm = ctx.getPackageManager();
        for (Map.Entry<String, String> e : aliases.entrySet()) {
            if (q.contains(e.getKey())) {
                Intent launch = pm.getLaunchIntentForPackage(e.getValue());
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(launch);
                    return e.getKey().substring(0, 1).toUpperCase() + e.getKey().substring(1) + " khol diya hai, Boss.";
                }
            }
        }

        Intent main = new Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = pm.queryIntentActivities(main, 0);
        for (ResolveInfo info : apps) {
            String label = info.loadLabel(pm).toString().toLowerCase(Locale.ROOT);
            if (label.equals(q) || label.contains(q) || (q.length() >= 4 && q.contains(label))) {
                Intent l = pm.getLaunchIntentForPackage(info.activityInfo.packageName);
                if (l != null) {
                    l.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(l);
                    return info.loadLabel(pm).toString() + " khol diya hai, Boss.";
                }
            }
        }
        return "'" + rawQuery + "' app phone me nahi mila.";
    }

    public String makeCall(String target) {
        String digits = target.replaceAll("[^0-9+]", "");
        String number = digits.length() >= 6 ? digits : findContactNumber(target);
        if (number == null) return "Contact '" + target + "' nahi mila. Contacts permission check karein ya number boliye.";
        boolean hasCall = ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED;
        Intent i = new Intent(hasCall ? Intent.ACTION_CALL : Intent.ACTION_DIAL, Uri.parse("tel:" + number));
        return tryLaunch(i, hasCall ? target + " ko call laga raha hoon, Boss." : target + " ka dialer khol diya hai.");
    }

    public String sendWhatsApp(String recipient, String message) {
        String digits = recipient.replaceAll("[^0-9]", "");
        if (digits.length() < 10) {
            String found = findContactNumber(recipient);
            if (found != null) digits = found.replaceAll("[^0-9]", "");
        }
        if (digits.length() == 10) digits = "91" + digits;
        try {
            String enc = URLEncoder.encode(message == null ? "" : message, "UTF-8");
            String url = digits.length() >= 11 ? "https://wa.me/" + digits + "?text=" + enc : "https://wa.me/?text=" + enc;
            return tryLaunch(new Intent(Intent.ACTION_VIEW, Uri.parse(url)), "WhatsApp message ready hai, Boss.");
        } catch (Exception e) {
            return "WhatsApp khol nahi saka.";
        }
    }

    public String sendSms(String msg) {
        Intent i = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"));
        i.putExtra("sms_body", msg);
        return tryLaunch(i, "SMS ready kar diya hai, Boss.");
    }

    public String setAlarm(int h, int m) {
        Intent i = new Intent(AlarmClock.ACTION_SET_ALARM);
        i.putExtra(AlarmClock.EXTRA_HOUR, Math.max(0, Math.min(23, h)));
        i.putExtra(AlarmClock.EXTRA_MINUTES, Math.max(0, Math.min(59, m)));
        i.putExtra(AlarmClock.EXTRA_MESSAGE, "JARVIS Alarm");
        return tryLaunch(i, String.format(Locale.US, "%02d:%02d ka alarm set kar diya hai, Boss.", h, m));
    }

    public String setTimer(int secs) {
        Intent i = new Intent(AlarmClock.ACTION_SET_TIMER);
        i.putExtra(AlarmClock.EXTRA_LENGTH, Math.max(1, secs));
        i.putExtra(AlarmClock.EXTRA_MESSAGE, "JARVIS Timer");
        String desc = secs >= 60 ? (secs / 60) + " minute" : secs + " second";
        return tryLaunch(i, desc + " ka timer start kar raha hoon, Boss.");
    }

    public String searchYouTube(String q) {
        try {
            String url = "https://www.youtube.com/results?search_query=" + URLEncoder.encode(q, "UTF-8");
            return tryLaunch(new Intent(Intent.ACTION_VIEW, Uri.parse(url)), "YouTube par '" + q + "' search kar diya.");
        } catch (Exception e) { return "YouTube open nahi hua."; }
    }

    public String searchGoogle(String q) {
        try {
            String url = "https://www.google.com/search?q=" + URLEncoder.encode(q, "UTF-8");
            return tryLaunch(new Intent(Intent.ACTION_VIEW, Uri.parse(url)), "Google par '" + q + "' search kar diya.");
        } catch (Exception e) { return "Google open nahi hua."; }
    }

    public String openMaps(String dest) {
        try {
            String url = "geo:0,0?q=" + URLEncoder.encode(dest, "UTF-8");
            return tryLaunch(new Intent(Intent.ACTION_VIEW, Uri.parse(url)), "Maps par '" + dest + "' ka rasta dikha raha hoon.");
        } catch (Exception e) { return "Maps open nahi hua."; }
    }

    public String openSettingsPanel(String panel) {
        String action;
        switch (panel) {
            case "wifi": action = Build.VERSION.SDK_INT >= 29 ? Settings.Panel.ACTION_WIFI : Settings.ACTION_WIFI_SETTINGS; break;
            case "internet": action = Build.VERSION.SDK_INT >= 29 ? Settings.Panel.ACTION_INTERNET_CONNECTIVITY : Settings.ACTION_WIRELESS_SETTINGS; break;
            case "bluetooth": action = Settings.ACTION_BLUETOOTH_SETTINGS; break;
            case "airplane": action = Settings.ACTION_AIRPLANE_MODE_SETTINGS; break;
            case "sound": action = Build.VERSION.SDK_INT >= 29 ? Settings.Panel.ACTION_VOLUME : Settings.ACTION_SOUND_SETTINGS; break;
            case "display": action = Settings.ACTION_DISPLAY_SETTINGS; break;
            case "battery": action = Settings.ACTION_BATTERY_SAVER_SETTINGS; break;
            case "location": action = Settings.ACTION_LOCATION_SOURCE_SETTINGS; break;
            default: action = Settings.ACTION_SETTINGS;
        }
        return tryLaunch(new Intent(action), panel.substring(0, 1).toUpperCase() + panel.substring(1) + " panel khol diya hai.");
    }

    public String accessibilityAction(String name) {
        JarvisAccessibilityService svc = JarvisAccessibilityService.instance;
        if (svc == null) {
            tryLaunch(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), "");
            return "Is control ke liye Settings → Accessibility me JARVIS ON karo. Maine settings khol di hai.";
        }
        return svc.runAction(name) ? name + " kar diya, Boss." : "Ye action is Android version pe supported nahi hai.";
    }

    public String searchInCurrentApp(String query) {
        JarvisAccessibilityService svc = JarvisAccessibilityService.instance;
        if (svc == null) {
            tryLaunch(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), "");
            return "Dusre apps me search karne ke liye Settings → Accessibility me JARVIS ON karo.";
        }
        return svc.searchInCurrentApp(query);
    }

    public String typeInCurrentApp(String text) {
        JarvisAccessibilityService svc = JarvisAccessibilityService.instance;
        if (svc == null) {
            tryLaunch(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), "");
            return "Typing ke liye Settings → Accessibility me JARVIS ON karo.";
        }
        return svc.typeInFocusedBox(text);
    }

    public String clickInCurrentApp(String label) {
        JarvisAccessibilityService svc = JarvisAccessibilityService.instance;
        if (svc == null) {
            tryLaunch(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), "");
            return "Click control ke liye Settings → Accessibility me JARVIS ON karo.";
        }
        return svc.clickByText(label);
    }

    public String scrollCurrentApp(boolean down) {
        JarvisAccessibilityService svc = JarvisAccessibilityService.instance;
        if (svc == null) {
            tryLaunch(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), "");
            return "Scroll ke liye Settings → Accessibility me JARVIS ON karo.";
        }
        return svc.scrollScreen(down) ? (down ? "Neeche scroll kar diya, Boss." : "Upar scroll kar diya, Boss.") : "Scroll nahi ho saka.";
    }

    public String getBatteryStatus() {
        Intent s = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (s == null) return "Battery status read nahi ho paya.";
        int lvl = s.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = s.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int plug = s.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        int pct = (lvl >= 0 && scale > 0) ? (lvl * 100) / scale : -1;
        return pct >= 0 ? ("Battery " + pct + "% hai" + (plug != 0 ? " aur phone charge ho raha hai, Boss." : ", Boss.")) : "Battery status unavailable.";
    }

    private String findContactNumber(String name) {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null;
        String q = name.trim();
        if (q.isEmpty()) return null;
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER},
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?",
                new String[]{"%" + q + "%"}, null
            );
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return null;
    }

    private String tryLaunch(Intent i, String ok) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return ok;
        } catch (Exception e) {
            return "Ye action is device par open nahi ho saka.";
        }
    }
}

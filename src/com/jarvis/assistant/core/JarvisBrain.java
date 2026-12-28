package com.jarvis.assistant.core;

import android.os.Build;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class JarvisBrain {
    public static class Result {
        public final String reply;
        public final String tag;
        public final String openSearchQuery;
        public final String openSearchMode;
        public final boolean stopVoiceMode;
        public final boolean needsUnlock;
        public final boolean wakeScreen;

        public Result(String reply, String tag) {
            this(reply, tag, null, null, false, false, false);
        }
        public Result(String reply, String tag, String openSearchQuery, String openSearchMode) {
            this(reply, tag, openSearchQuery, openSearchMode, false, false, false);
        }
        public Result(String reply, String tag, String openSearchQuery, String openSearchMode, boolean stopVoiceMode) {
            this(reply, tag, openSearchQuery, openSearchMode, stopVoiceMode, false, false);
        }
        public Result(String reply, String tag, String openSearchQuery, String openSearchMode, boolean stopVoiceMode, boolean needsUnlock, boolean wakeScreen) {
            this.reply = reply;
            this.tag = tag;
            this.openSearchQuery = openSearchQuery;
            this.openSearchMode = openSearchMode;
            this.stopVoiceMode = stopVoiceMode;
            this.needsUnlock = needsUnlock;
            this.wakeScreen = wakeScreen;
        }
    }

    private final PhoneController ctrl;
    private final Prefs prefs;
    private final Random rng = new Random();

    public JarvisBrain(PhoneController ctrl, Prefs prefs) {
        this.ctrl = ctrl;
        this.prefs = prefs;
    }

    public Result process(String raw) {
        return process(raw, false);
    }

    public Result process(String raw, boolean isLocked) {
        String text = raw == null ? "" : raw.trim();
        String lower = text.toLowerCase(Locale.ROOT);
        String boss = prefs.getOwnerName();
        if (lower.isEmpty()) return new Result("Bolo " + boss + ", main sun raha hoon.", "READY");

        // Wake screen command (works even when phone is locked)
        if (hasAny(lower, "wake up", "screen on", "display on", "uth jao", "jaag jao")) {
            return new Result("Haan " + boss + ", main jaag raha hoon! Bataiye kya karna hai.", "WAKE", null, null, false, false, true);
        }

        // Hands-free Voice Command Mode stop trigger
        if (hasAny(lower, "voice mode off", "stop listening", "band karo sunna", "chup ho jao", "listening band", "सुनना बंद")) {
            return new Result("Thik hai " + boss + ", Voice Command Mode band kar diya hai.", "VOICE_OFF", null, null, true);
        }

        // SAFE lock-screen actions (work immediately even when phone is locked!)
        if (hasAny(lower, "torch", "flashlight", "flash light", "टॉर्च", "light on", "light off", "light jala", "light band")) {
            boolean off = hasAny(lower, "off", "band", "bujha", "बंद");
            return new Result(ctrl.setFlashlight(!off), off ? "TORCH_OFF" : "TORCH_ON");
        }
        if (hasAny(lower, "volume", "awaz", "awaaz", "sound", "वॉल्यूम")) {
            Matcher m = Pattern.compile("(\\d{1,3})").matcher(lower);
            Integer pct = m.find() ? Integer.parseInt(m.group(1)) : null;
            if (hasAny(lower, "mute", "zero", "silent", "म्यूट")) return new Result(ctrl.adjustVolume("MUTE", null), "VOLUME");
            if (hasAny(lower, "full", "max", "फुल")) return new Result(ctrl.adjustVolume("MAX", null), "VOLUME");
            if (pct != null) return new Result(ctrl.adjustVolume("SET", pct), "VOLUME");
            if (hasAny(lower, "kam", "down", "low", "कम")) return new Result(ctrl.adjustVolume("DOWN", null), "VOLUME");
            return new Result(ctrl.adjustVolume("UP", null), "VOLUME");
        }
        if (hasAny(lower, "battery", "charge", "बैटरी")) return new Result(ctrl.getBatteryStatus(), "BATTERY");
        if (hasAny(lower, "phone model", "device info")) return new Result("Phone: " + Build.MANUFACTURER + " " + Build.MODEL + " (Android " + Build.VERSION.RELEASE + ").", "DEVICE");
        if (hasAny(lower, "time", "baje", "samay", "टाइम")) {
            return new Result("Abhi " + new SimpleDateFormat("hh:mm a", Locale.US).format(new Date()) + " ho rahe hain, " + boss + ".", "TIME");
        }
        if (hasAny(lower, "date", "tarikh", "tareekh", "aaj kya din")) {
            return new Result("Aaj " + new SimpleDateFormat("EEEE, d MMMM yyyy", Locale.US).format(new Date()) + " hai, " + boss + ".", "DATE");
        }
        if (hasAny(lower, "alarm", "अलार्म")) {
            Matcher m = Pattern.compile("(\\d{1,2})(?::(\\d{2}))?").matcher(lower);
            if (m.find()) {
                int h = Integer.parseInt(m.group(1));
                int min = m.group(2) != null ? Integer.parseInt(m.group(2)) : 0;
                if (hasAny(lower, "pm", "shaam", "raat", "शाम", "रात") && h < 12) h += 12;
                if (hasAny(lower, "am", "subah", "सुबह") && h == 12) h = 0;
                return new Result(ctrl.setAlarm(h, min), "ALARM");
            }
            if (isLocked) return lockPrompt("Alarms kholne");
            return new Result(ctrl.openApp("alarm"), "ALARM");
        }
        if (hasAny(lower, "timer", "टाइमर")) {
            Matcher m = Pattern.compile("(\\d+)").matcher(lower);
            int n = m.find() ? Integer.parseInt(m.group(1)) : 1;
            int secs = hasAny(lower, "hour", "ghante") ? n * 3600 : hasAny(lower, "sec", "second") ? n : n * 60;
            return new Result(ctrl.setTimer(secs), "TIMER");
        }

        // In-app actions (require unlocked phone + Accessibility ON)
        if (hasAny(lower, "isme ", "is app me", "in this app", "yahan search", "yaha search", "inside app", "app me search")) {
            if (isLocked) return lockPrompt("App ke andar search karne");
            String q = text.replaceAll("(?i)(isme|is app me|in this app|yahan search karo|yaha search karo|yahan search|inside app|app me search|search karo|search|dhoondho|jarvis|करो|सर्च)", " ").replaceAll("\\s+", " ").trim();
            if (!q.isEmpty()) return new Result(ctrl.searchInCurrentApp(q), "IN_APP_SEARCH");
        }
        if (lower.startsWith("type ") || lower.startsWith("likho ") || lower.contains("type karo")) {
            if (isLocked) return lockPrompt("Text type karne");
            String txt = text.replaceAll("(?i)(^type\\s+|^likho\\s+|type karo|likh do|jarvis)", " ").trim();
            if (!txt.isEmpty()) return new Result(ctrl.typeInCurrentApp(txt), "IN_APP_TYPE");
        }
        if (lower.startsWith("click ") || lower.startsWith("tap ") || lower.contains("dabao") || lower.contains("click karo")) {
            if (isLocked) return lockPrompt("Button click karne");
            String lbl = text.replaceAll("(?i)(^click\\s+|^tap\\s+|click karo|par click karo|pe click karo|dabao|jarvis)", " ").trim();
            if (!lbl.isEmpty()) return new Result(ctrl.clickInCurrentApp(lbl), "IN_APP_CLICK");
        }
        if (hasAny(lower, "scroll down", "neeche scroll", "niche scroll", "scroll niche", "नीचे स्क्रॉल")) {
            if (isLocked) return lockPrompt("Scroll karne");
            return new Result(ctrl.scrollCurrentApp(true), "SCROLL_DOWN");
        }
        if (hasAny(lower, "scroll up", "upar scroll", "scroll upar", "ऊपर स्क्रॉल")) {
            if (isLocked) return lockPrompt("Scroll karne");
            return new Result(ctrl.scrollCurrentApp(false), "SCROLL_UP");
        }

        if (hasAny(lower, "brightness", "roshni", "ब्राइटनेस")) {
            if (isLocked) return lockPrompt("Brightness change karne");
            Matcher m = Pattern.compile("(\\d{1,3})").matcher(lower);
            if (m.find()) return new Result(ctrl.adjustBrightness(null, Integer.parseInt(m.group(1))), "BRIGHTNESS");
            if (hasAny(lower, "full", "max")) return new Result(ctrl.adjustBrightness(null, 100), "BRIGHTNESS");
            if (hasAny(lower, "kam", "low", "down")) return new Result(ctrl.adjustBrightness(-25, null), "BRIGHTNESS");
            return new Result(ctrl.adjustBrightness(25, null), "BRIGHTNESS");
        }
        if (hasAny(lower, "home screen", "go home", "home jao")) {
            if (isLocked) return lockPrompt("Home screen par jaane");
            return new Result(ctrl.accessibilityAction("home"), "NAV_HOME");
        }
        if (hasAny(lower, "go back", "peeche jao", "back karo")) {
            if (isLocked) return lockPrompt("Back jaane");
            return new Result(ctrl.accessibilityAction("back"), "NAV_BACK");
        }
        if (hasAny(lower, "recent apps", "recents")) {
            if (isLocked) return lockPrompt("Recent apps dekhne");
            return new Result(ctrl.accessibilityAction("recents"), "NAV_RECENTS");
        }
        if (hasAny(lower, "notification panel", "notifications dikhao")) {
            if (isLocked) return lockPrompt("Notifications dekhne");
            return new Result(ctrl.accessibilityAction("notifications"), "NAV_NOTIF");
        }
        if (hasAny(lower, "quick settings")) {
            if (isLocked) return lockPrompt("Quick settings kholne");
            return new Result(ctrl.accessibilityAction("quick_settings"), "NAV_QUICK");
        }
        if (hasAny(lower, "lock screen", "phone lock", "screen lock")) {
            return new Result(ctrl.accessibilityAction("lock"), "LOCK");
        }
        if (hasAny(lower, "screenshot", "screen shot")) {
            if (isLocked) return lockPrompt("Screenshot lene");
            return new Result(ctrl.accessibilityAction("screenshot"), "SCREENSHOT");
        }

        if (hasAny(lower, "wifi", "wi-fi", "वाईफाई")) {
            if (isLocked) return lockPrompt("Wi-Fi settings kholne");
            return new Result(ctrl.openSettingsPanel("wifi"), "WIFI");
        }
        if (hasAny(lower, "bluetooth", "ब्लूटूथ")) {
            if (isLocked) return lockPrompt("Bluetooth settings kholne");
            return new Result(ctrl.openSettingsPanel("bluetooth"), "BLUETOOTH");
        }
        if (hasAny(lower, "airplane", "flight mode")) {
            if (isLocked) return lockPrompt("Airplane mode kholne");
            return new Result(ctrl.openSettingsPanel("airplane"), "AIRPLANE");
        }
        if (hasAny(lower, "location", "gps")) {
            if (isLocked) return lockPrompt("Location settings kholne");
            return new Result(ctrl.openSettingsPanel("location"), "LOCATION");
        }
        if (hasAny(lower, "mobile data", "internet settings")) {
            if (isLocked) return lockPrompt("Mobile data settings kholne");
            return new Result(ctrl.openSettingsPanel("internet"), "INTERNET");
        }
        if (hasAny(lower, "call ", "call lagao", "call karo", "कॉल")) {
            if (isLocked) return lockPrompt("Call lagane");
            String target = text.replaceAll("(?i)(call lagao|call karo|call to|call|phone lagao|ko|please|jarvis|कॉल करो|कॉल लगाओ|कॉल)", " ").trim();
            if (!target.isEmpty()) return new Result(ctrl.makeCall(target), "CALL");
        }
        if (lower.contains("whatsapp") && hasAny(lower, "message", "msg", "bhejo", "send")) {
            if (isLocked) return lockPrompt("WhatsApp message bhejne");
            String clean = text.replaceAll("(?i)(whatsapp|message|msg|bhejo|send|pe|par|jarvis)", " ").trim();
            String[] parts = clean.split("(?i)\\b(ko|to|saying)\\b", 2);
            return new Result(ctrl.sendWhatsApp(parts[0].trim(), parts.length > 1 ? parts[1].trim() : ""), "WHATSAPP");
        }
        if (hasAny(lower, "sms ", "text message")) {
            if (isLocked) return lockPrompt("SMS bhejne");
            return new Result(ctrl.sendSms(text.replaceAll("(?i)(sms|bhejo|send|text message)", "").trim()), "SMS");
        }
        if (lower.contains("youtube") && hasAny(lower, "search", "play", "bajao", "chalao", "pe", "par")) {
            if (isLocked) return lockPrompt("YouTube kholne");
            String q = text.replaceAll("(?i)(youtube|pe|par|search karo|search|play|bajao|chalao|dikhao|jarvis)", " ").trim();
            if (!q.isEmpty()) return new Result(ctrl.searchYouTube(q), "YOUTUBE");
        }
        if (lower.startsWith("play ") || lower.contains("gaana bajao")) {
            if (isLocked) return lockPrompt("Gaana play karne");
            String q = text.replaceAll("(?i)(play|gaana bajao|jarvis)", "").trim();
            if (!q.isEmpty()) return new Result(ctrl.searchYouTube(q), "YOUTUBE");
        }

        // Built-in News Search (speaks headline even when locked!)
        if (hasAny(lower, "news", "khabar", "samachar", "headlines", "खबर", "समाचार")) {
            String q = text.replaceAll("(?i)(latest|aaj ki|news|khabar|samachar|headlines|batao|dikhao|search|ki|ka|jarvis|खबर|समाचार)", " ").replaceAll("\\s+", " ").trim();
            if (q.isEmpty()) q = "India";
            SearchEngine.BundleResult br = SearchEngine.searchAll(q, "NEWS");
            return new Result(br.topSummary, "NEWS_SEARCH", isLocked ? null : q, "NEWS");
        }

        // Built-in Wiki Search (speaks summary even when locked!)
        if (hasAny(lower, "wikipedia", "wiki ")) {
            String q = text.replaceAll("(?i)(wikipedia|wiki|pe|par|search|batao|jarvis)", " ").replaceAll("\\s+", " ").trim();
            if (!q.isEmpty()) {
                SearchEngine.BundleResult br = SearchEngine.searchAll(q, "WIKI");
                return new Result(br.topSummary, "WIKI_SEARCH", isLocked ? null : q, "WIKI");
            }
        }

        // Built-in Multi-Source Search Engine (speaks answer even when locked!)
        if (hasAny(lower, "google pe", "google par", "search karo", "google search", "search ", "dhoondho", "find ", "सर्च", "खोजो")) {
            String q = text.replaceAll("(?i)(google pe|google par|google search|search karo|search for|search|dhoondho|find|karo|batao|jarvis|सर्च|खोजो)", " ").replaceAll("\\s+", " ").trim();
            if (!q.isEmpty()) {
                SearchEngine.BundleResult br = SearchEngine.searchAll(q, "ALL");
                return new Result(br.topSummary, "SEARCH_ENGINE", isLocked ? null : q, "ALL");
            }
        }

        if (hasAny(lower, "directions to", "navigate to", "ka rasta", "route to")) {
            if (isLocked) return lockPrompt("Maps navigation kholne");
            String d = text.replaceAll("(?i)(directions to|navigate to|route to|ka rasta dikhao|ka rasta|dikhao|jarvis)", "").trim();
            if (!d.isEmpty()) return new Result(ctrl.openMaps(d), "MAPS");
        }
        if (hasAny(lower, "open ", "kholo", "khol do", "chalao", "launch ", "ओपन", "खोलो")) {
            if (isLocked) return lockPrompt("App kholne");
            String app = text.replaceAll("(?i)(open|launch|kholo|khol do|chalao|please|jarvis|app|karo|ओपन|खोलो|ऐप)", " ").trim();
            if (!app.isEmpty()) return new Result(ctrl.openApp(app), "OPEN_APP");
        }
        if (hasAny(lower, "weather", "mausam", "temperature", "मौसम")) {
            String city = text.replaceAll("(?i)(weather|mausam|temperature|in|of|at|ka|ki|kaisa|hai|aaj|batao|jarvis|मौसम)", " ").replaceAll("\\s+", " ").trim();
            return new Result(fetchWeather(city.length() >= 2 ? city : "Delhi"), "WEATHER");
        }

        String math = evalMath(lower);
        if (math != null) return new Result("Iska answer hai " + math + ", " + boss + ".", "MATH");

        if (hasAny(lower, "tumhara naam", "who are you", "kaun ho")) {
            return new Result("Main JARVIS hoon — " + boss + " ka personal voice-locked AI assistant!", "IDENTITY");
        }
        if (hasAny(lower, "hello", "hey jarvis", "namaste", "kaise ho", "kya haal") || lower.equals("hi")) {
            return new Result("Namaste " + boss + "! Main ready hoon. Bataiye kya karna hai ya kya poochna hai?", "CHAT");
        }
        if (hasAny(lower, "joke", "chutkula", "funny")) {
            String[] jokes = {
                "Teacher: Ghar me sabse zyada padhai kaun karta hai? Student: Papa… WhatsApp university ke topper hain!",
                "Dost: Tu itna serious kyu hai? Main: Battery 2% hai aur charger dusre kamre me!",
                "Jarvis ko neend kyu nahi aati? Kyunki Boss kabhi bhi bol dete hain — 'Torch jala do'!"
            };
            return new Result(jokes[rng.nextInt(jokes.length)], "JOKE");
        }
        if (hasAny(lower, "motivat", "quote", "vichar")) {
            return new Result("Kamyabi roz thoda-thoda behtar banne se milti hai, " + boss + ". Keep going!", "QUOTE");
        }

        String key = prefs.getGeminiApiKey();
        if (!key.isEmpty()) {
            String gem = askGemini(text, key, boss);
            if (gem != null) return new Result(gem, "GEMINI_AI");
        }

        String wiki = fetchLiveAnswer(text);
        if (wiki != null) return new Result(wiki, "WEB_AI");

        return new Result("Iska exact answer nahi mila. Settings me free Gemini API key daal dein toh main har sawaal ka smart jawab de sakunga, " + boss + "!", "FALLBACK");
    }

    private Result lockPrompt(String actionLabel) {
        String msg = actionLabel + " ke liye phone unlock karna hoga, " + prefs.getOwnerName() + ". Unlock screen khol raha hoon.";
        return new Result(msg, "NEEDS_UNLOCK", null, null, false, true, true);
    }

    private String askGemini(String q, String key, String boss) {
        try {
            URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=" + key);
            HttpURLConnection c = (HttpURLConnection) url.openConnection();
            c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", "application/json");
            c.setConnectTimeout(8000);
            c.setReadTimeout(15000);
            c.setDoOutput(true);
            JSONObject body = new JSONObject().put("contents", new JSONArray().put(
                new JSONObject().put("parts", new JSONArray().put(
                    new JSONObject().put("text", "You are JARVIS on " + boss + "'s phone. Reply briefly in Hinglish/Hindi or English matching the question: " + q)
                ))
            ));
            try (OutputStreamWriter w = new OutputStreamWriter(c.getOutputStream())) { w.write(body.toString()); }
            if (c.getResponseCode() >= 200 && c.getResponseCode() < 300) {
                String resp = readAll(c);
                return new JSONObject(resp).getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text").trim();
            }
        } catch (Exception ignored) {}
        return null;
    }

    private String fetchWeather(String city) {
        try {
            String gj = httpGet("https://geocoding-api.open-meteo.com/v1/search?name=" + URLEncoder.encode(city, "UTF-8") + "&count=1&format=json");
            if (gj == null) return "Mausam fetch nahi ho saka. Internet check karein.";
            JSONArray arr = new JSONObject(gj).optJSONArray("results");
            if (arr == null || arr.length() == 0) return "'" + city + "' shehar nahi mila.";
            JSONObject p = arr.getJSONObject(0);
            String wj = httpGet("https://api.open-meteo.com/v1/forecast?latitude=" + p.getDouble("latitude")
                + "&longitude=" + p.getDouble("longitude") + "&current=temperature_2m,relative_humidity_2m,wind_speed_10m");
            if (wj == null) return p.optString("name", city) + " ka mausam load nahi hua.";
            JSONObject cur = new JSONObject(wj).getJSONObject("current");
            return p.optString("name", city) + " ka mausam: Temperature " + cur.optDouble("temperature_2m")
                + "°C, Humidity " + cur.optInt("relative_humidity_2m") + "%, Hawa " + cur.optDouble("wind_speed_10m") + " km/h.";
        } catch (Exception e) {
            return "Weather fetch error.";
        }
    }

    private String fetchLiveAnswer(String raw) {
        String clean = raw.replaceAll("(?i)(what is|who is|tell me about|kya hai|kaun hai|batao|jarvis|please)", " ").trim();
        if (clean.isEmpty()) clean = raw;
        boolean devanagari = false;
        for (char ch : clean.toCharArray()) if (ch >= '\u0900' && ch <= '\u097F') { devanagari = true; break; }
        String[] langs = devanagari ? new String[]{"hi", "en"} : new String[]{"en", "hi"};
        for (String lang : langs) {
            try {
                String sj = httpGet("https://" + lang + ".wikipedia.org/w/api.php?action=query&list=search&srsearch=" + URLEncoder.encode(clean, "UTF-8") + "&srlimit=1&format=json");
                if (sj == null) continue;
                JSONArray arr = new JSONObject(sj).getJSONObject("query").optJSONArray("search");
                if (arr != null && arr.length() > 0) {
                    String title = arr.getJSONObject(0).getString("title").replace(" ", "_");
                    String sum = httpGet("https://" + lang + ".wikipedia.org/api/rest_v1/page/summary/" + URLEncoder.encode(title, "UTF-8"));
                    if (sum != null) {
                        String ex = new JSONObject(sum).optString("extract", "").trim();
                        if (ex.length() > 20) return firstSentences(ex, 3);
                    }
                }
            } catch (Exception ignored) {}
        }
        try {
            String ddg = httpGet("https://api.duckduckgo.com/?q=" + URLEncoder.encode(clean, "UTF-8") + "&format=json&no_html=1&skip_disambig=1");
            if (ddg != null) {
                JSONObject o = new JSONObject(ddg);
                String abs = o.optString("AbstractText", "").trim();
                if (!abs.isEmpty()) return firstSentences(abs, 3);
            }
        } catch (Exception ignored) {}
        return null;
    }

    private String httpGet(String urlStr) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setRequestProperty("User-Agent", "JarvisAndroid/1.0");
            c.setConnectTimeout(6000);
            c.setReadTimeout(8000);
            if (c.getResponseCode() >= 200 && c.getResponseCode() < 300) return readAll(c);
        } catch (Exception ignored) {}
        return null;
    }

    private String readAll(HttpURLConnection c) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream()))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
        }
        return sb.toString();
    }

    private String evalMath(String lower) {
        String e = lower.replace("plus", "+").replace("minus", "-").replace("into", "*")
            .replace("multiply by", "*").replace("times", "*").replace("x", "*").replace("divided by", "/");
        Matcher m = Pattern.compile("(-?\\d+(?:\\.\\d+)?)\\s*([+\\-*/])\\s*(-?\\d+(?:\\.\\d+)?)").matcher(e);
        if (!m.find()) return null;
        double a = Double.parseDouble(m.group(1)), b = Double.parseDouble(m.group(3));
        String op = m.group(2);
        double r;
        switch (op) {
            case "+": r = a + b; break;
            case "-": r = a - b; break;
            case "*": r = a * b; break;
            case "/": if (b == 0) return "infinity"; r = a / b; break;
            default: return null;
        }
        return (r % 1 == 0) ? String.valueOf((long) r) : String.format(Locale.US, "%.2f", r);
    }

    private String firstSentences(String s, int n) {
        String[] parts = s.split("(?<=[.!?।])\\s+");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(n, parts.length); i++) {
            if (i > 0) sb.append(' ');
            sb.append(parts[i]);
        }
        return sb.toString().trim();
    }

    private boolean hasAny(String s, String... keys) {
        for (String k : keys) if (s.contains(k)) return true;
        return false;
    }
}

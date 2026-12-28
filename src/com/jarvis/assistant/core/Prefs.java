package com.jarvis.assistant.core;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;

public class Prefs {
    private final SharedPreferences prefs;

    public static class VoiceProfile {
        public final float[] vector;
        public final float pitchHz;
        public final int samples;

        public VoiceProfile(float[] vector, float pitchHz, int samples) {
            this.vector = vector;
            this.pitchHz = pitchHz;
            this.samples = samples;
        }
    }

    public Prefs(Context ctx) {
        prefs = ctx.getSharedPreferences("jarvis_secure_prefs", Context.MODE_PRIVATE);
    }

    public String getOwnerName() { return prefs.getString("owner_name", "Boss"); }
    public void setOwnerName(String v) {
        String s = (v == null || v.trim().isEmpty()) ? "Boss" : v.trim();
        prefs.edit().putString("owner_name", s).apply();
    }

    public boolean isVoiceLockEnabled() { return prefs.getBoolean("voice_lock_enabled", true); }
    public void setVoiceLockEnabled(boolean v) { prefs.edit().putBoolean("voice_lock_enabled", v).apply(); }

    public float getVoiceThreshold() { return prefs.getFloat("voice_threshold", 0.70f); }
    public void setVoiceThreshold(float v) {
        float c = Math.max(0.55f, Math.min(0.92f, v));
        prefs.edit().putFloat("voice_threshold", c).apply();
    }

    public int getSessionUnlockSeconds() { return prefs.getInt("session_unlock_sec", 60); }
    public void setSessionUnlockSeconds(int v) {
        int c = Math.max(0, Math.min(300, v));
        prefs.edit().putInt("session_unlock_sec", c).apply();
    }

    public boolean isHandsFreeMode() { return prefs.getBoolean("hands_free_mode", false); }
    public void setHandsFreeMode(boolean v) { prefs.edit().putBoolean("hands_free_mode", v).apply(); }

    public boolean isWakeWordRequired() { return prefs.getBoolean("wake_word_req", true); }
    public void setWakeWordRequired(boolean v) { prefs.edit().putBoolean("wake_word_req", v).apply(); }

    public boolean isFloatingBubbleEnabled() { return prefs.getBoolean("floating_bubble", false); }
    public void setFloatingBubbleEnabled(boolean v) { prefs.edit().putBoolean("floating_bubble", v).apply(); }

    public boolean isLockScreenAllowed() { return prefs.getBoolean("lock_screen_mode", true); }
    public void setLockScreenAllowed(boolean v) { prefs.edit().putBoolean("lock_screen_mode", v).apply(); }

    public boolean isAutoStartOnBoot() { return prefs.getBoolean("auto_boot", true); }
    public void setAutoStartOnBoot(boolean v) { prefs.edit().putBoolean("auto_boot", v).apply(); }

    public void saveSearchQuery(String query) {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) return;
        JSONArray existing = getSearchHistory();
        JSONArray out = new JSONArray();
        for (int i = 0; i < existing.length(); i++) {
            String prev = existing.optString(i, "");
            if (!prev.equalsIgnoreCase(q)) out.put(prev);
        }
        out.put(q);
        JSONArray trimmed = new JSONArray();
        int start = Math.max(0, out.length() - 20);
        for (int i = start; i < out.length(); i++) trimmed.put(out.optString(i));
        prefs.edit().putString("search_history", trimmed.toString()).apply();
    }

    public JSONArray getSearchHistory() {
        try { return new JSONArray(prefs.getString("search_history", "[]")); }
        catch (Exception e) { return new JSONArray(); }
    }

    public void clearSearchHistory() { prefs.edit().remove("search_history").apply(); }

    public String getLanguageCode() { return prefs.getString("lang_code", "hi-IN"); }
    public void setLanguageCode(String v) { prefs.edit().putString("lang_code", v).apply(); }

    public boolean isSpeakReplies() { return prefs.getBoolean("speak_replies", true); }
    public void setSpeakReplies(boolean v) { prefs.edit().putBoolean("speak_replies", v).apply(); }

    public boolean isBgServiceEnabled() { return prefs.getBoolean("bg_service_enabled", false); }
    public void setBgServiceEnabled(boolean v) { prefs.edit().putBoolean("bg_service_enabled", v).apply(); }

    public String getGeminiApiKey() { return prefs.getString("gemini_api_key", ""); }
    public void setGeminiApiKey(String v) {
        prefs.edit().putString("gemini_api_key", v == null ? "" : v.trim()).apply();
    }

    public void saveVoiceProfile(float[] vec, float pitchHz, int count) {
        JSONArray arr = new JSONArray();
        for (float f : vec) {
            try { arr.put(f); } catch (Exception ignored) {}
        }
        prefs.edit()
            .putString("voice_profile_vec", arr.toString())
            .putFloat("voice_profile_pitch", pitchHz)
            .putInt("voice_profile_samples", count)
            .apply();
    }

    public VoiceProfile getVoiceProfile() {
        String raw = prefs.getString("voice_profile_vec", null);
        if (raw == null) return null;
        try {
            JSONArray arr = new JSONArray(raw);
            float[] vec = new float[arr.length()];
            for (int i = 0; i < arr.length(); i++) vec[i] = (float) arr.getDouble(i);
            if (vec.length == 0) return null;
            return new VoiceProfile(vec, prefs.getFloat("voice_profile_pitch", 0f), prefs.getInt("voice_profile_samples", 0));
        } catch (Exception e) {
            return null;
        }
    }

    public boolean hasVoiceProfile() { return getVoiceProfile() != null; }

    public void clearVoiceProfile() {
        prefs.edit()
            .remove("voice_profile_vec")
            .remove("voice_profile_pitch")
            .remove("voice_profile_samples")
            .apply();
    }

    public void saveHistory(String speaker, String text, String badge) {
        JSONArray arr = getHistory();
        try {
            JSONObject obj = new JSONObject();
            obj.put("speaker", speaker);
            obj.put("text", text);
            obj.put("badge", badge);
            arr.put(obj);
            JSONArray trimmed = new JSONArray();
            int start = Math.max(0, arr.length() - 60);
            for (int i = start; i < arr.length(); i++) trimmed.put(arr.getJSONObject(i));
            prefs.edit().putString("chat_history", trimmed.toString()).apply();
        } catch (Exception ignored) {}
    }

    public JSONArray getHistory() {
        try { return new JSONArray(prefs.getString("chat_history", "[]")); }
        catch (Exception e) { return new JSONArray(); }
    }

    public void clearHistory() { prefs.edit().remove("chat_history").apply(); }
}

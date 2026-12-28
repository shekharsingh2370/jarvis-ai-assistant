package com.jarvis.assistant;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import com.jarvis.assistant.core.Prefs;
import com.jarvis.assistant.service.JarvisForegroundService;

public class SettingsActivity extends Activity {
    private Prefs prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        getWindow().setStatusBarColor(Color.parseColor("#040914"));
        getWindow().setNavigationBarColor(Color.parseColor("#040914"));
        setContentView(buildUi());
    }

    private int dp(int v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }
    private GradientDrawable box(String fill, String stroke, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.parseColor(fill));
        g.setCornerRadius(dp(r));
        if (stroke != null) g.setStroke(dp(1), Color.parseColor(stroke));
        return g;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(box("#10203A", "#1E3A5F", 14));
        c.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        c.setLayoutParams(lp);
        return c;
    }

    private View buildUi() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.parseColor("#040914"));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(20), dp(20), dp(24));

        TextView title = new TextView(this);
        title.setText("JARVIS SETTINGS");
        title.setTextColor(Color.parseColor("#00E5FF"));
        title.setTextSize(20);
        title.setTypeface(null, Typeface.BOLD);
        title.setLetterSpacing(0.14f);
        root.addView(title);

        // Owner Name
        LinearLayout c1 = card();
        c1.addView(label("Aapka Naam (How Jarvis calls you)"));
        EditText etOwner = field("Boss", false);
        etOwner.setText(prefs.getOwnerName());
        c1.addView(etOwner);
        root.addView(c1);

        // Voice Lock
        LinearLayout c2 = card();
        Switch swLock = makeSwitch("Sirf Meri Voice Par Run Kare (Voice Lock)", prefs.isVoiceLockEnabled());
        c2.addView(swLock);

        int tp = Math.max(0, Math.min(35, (int) ((prefs.getVoiceThreshold() - 0.55f) * 100f)));
        TextView tvThresh = small("Voice Lock Strictness: " + (55 + tp) + "%");
        c2.addView(tvThresh);
        SeekBar sbThresh = new SeekBar(this);
        sbThresh.setMax(35);
        sbThresh.setProgress(tp);
        sbThresh.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean f) { tvThresh.setText("Voice Lock Strictness: " + (55 + p) + "%"); }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        c2.addView(sbThresh);

        TextView tvSess = small("Unlock Window: " + prefs.getSessionUnlockSeconds() + "s after verify (0 = every command)");
        c2.addView(tvSess);
        SeekBar sbSess = new SeekBar(this);
        sbSess.setMax(120);
        sbSess.setProgress(Math.min(120, prefs.getSessionUnlockSeconds()));
        sbSess.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean f) { tvSess.setText("Unlock Window: " + p + "s after verify (0 = every command)"); }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        c2.addView(sbSess);
        root.addView(c2);

        // Speech & Voice Command Mode
        LinearLayout c3 = card();
        Switch swHandsFree = makeSwitch("Hands-Free Voice Command Mode (Auto Listen)", prefs.isHandsFreeMode());
        Switch swWake = makeSwitch("Require Wake Word (\"Jarvis <command>\")", prefs.isWakeWordRequired());
        Switch swSpeak = makeSwitch("Speak Replies Aloud (Voice Output)", prefs.isSpeakReplies());
        Switch swHindi = makeSwitch("Hindi / Hinglish Mic Mode (OFF = English IN)", "hi-IN".equals(prefs.getLanguageCode()));
        Switch swBg = makeSwitch("Background Voice Mode (Other Apps & Locked)", prefs.isBgServiceEnabled());
        Switch swBubble = makeSwitch("Floating Bubble Over Other Apps", prefs.isFloatingBubbleEnabled());
        Switch swLockMode = makeSwitch("Work While Phone Is Locked (Safe Actions)", prefs.isLockScreenAllowed());
        Switch swBoot = makeSwitch("Auto-Start Background Mode After Reboot", prefs.isAutoStartOnBoot());
        c3.addView(swHandsFree); c3.addView(swWake); c3.addView(swSpeak); c3.addView(swHindi);
        c3.addView(swBg); c3.addView(swBubble); c3.addView(swLockMode); c3.addView(swBoot);
        root.addView(c3);

        // Gemini optional key
        LinearLayout c4 = card();
        c4.addView(label("Optional AI Upgrade (Gemini API Key)"));
        c4.addView(small("Without a key, JARVIS uses built-in Search Engine + Wikipedia + News + Weather. Stored only on this device."));
        EditText etKey = field("AIza... (optional)", true);
        etKey.setText(prefs.getGeminiApiKey());
        c4.addView(etKey);
        root.addView(c4);

        // Permissions
        LinearLayout c5 = card();
        c5.addView(label("Tools, Overlay & Phone Control Permissions"));
        Button btnSearchOpen = outlineBtn("Open Built-in Search Engine");
        btnSearchOpen.setOnClickListener(v -> startActivity(new Intent(this, SearchActivity.class)));
        c5.addView(btnSearchOpen);

        Button btnAcc = outlineBtn("Enable Accessibility (In-App Search/Type/Scroll/Lock)");
        btnAcc.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        c5.addView(btnAcc);

        Button btnOverlay = outlineBtn("Allow Floating Bubble (Display Over Apps)");
        btnOverlay.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        c5.addView(btnOverlay);

        Button btnBattery = outlineBtn("Disable Battery Optimization (Keep Alive)");
        btnBattery.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            }
        });
        c5.addView(btnBattery);

        Button btnWrite = outlineBtn("Allow Brightness Control (Write Settings)");
        btnWrite.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName()))));
        c5.addView(btnWrite);

        Button btnClear = new Button(this);
        btnClear.setText("Clear Conversation & Search History");
        btnClear.setAllCaps(false);
        btnClear.setBackgroundColor(Color.TRANSPARENT);
        btnClear.setTextColor(Color.parseColor("#FF1744"));
        btnClear.setOnClickListener(v -> {
            prefs.clearHistory();
            prefs.clearSearchHistory();
            Toast.makeText(this, "History cleared.", Toast.LENGTH_SHORT).show();
        });
        c5.addView(btnClear);
        root.addView(c5);

        Button btnSave = new Button(this);
        btnSave.setText("Save Settings");
        btnSave.setAllCaps(false);
        btnSave.setTypeface(null, Typeface.BOLD);
        btnSave.setBackground(box("#00E5FF", null, 12));
        btnSave.setTextColor(Color.parseColor("#040914"));
        btnSave.setOnClickListener(v -> {
            prefs.setOwnerName(etOwner.getText().toString());
            prefs.setVoiceLockEnabled(swLock.isChecked());
            prefs.setVoiceThreshold((55 + sbThresh.getProgress()) / 100f);
            prefs.setSessionUnlockSeconds(sbSess.getProgress());
            prefs.setHandsFreeMode(swHandsFree.isChecked());
            prefs.setWakeWordRequired(swWake.isChecked());
            prefs.setSpeakReplies(swSpeak.isChecked());
            prefs.setLanguageCode(swHindi.isChecked() ? "hi-IN" : "en-IN");
            prefs.setBgServiceEnabled(swBg.isChecked());
            prefs.setFloatingBubbleEnabled(swBubble.isChecked());
            prefs.setLockScreenAllowed(swLockMode.isChecked());
            prefs.setAutoStartOnBoot(swBoot.isChecked());
            prefs.setGeminiApiKey(etKey.getText().toString());
            Intent si = new Intent(this, JarvisForegroundService.class);
            if (prefs.isBgServiceEnabled()) {
                si.setAction(JarvisForegroundService.ACTION_REFRESH_OVERLAY);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(si); else startService(si);
            } else stopService(si);
            if (swBubble.isChecked() && !Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Floating bubble ke liye 'Display over other apps' allow karein!", Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(this, "Settings saved!", Toast.LENGTH_SHORT).show();
            }
            finish();
        });
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(50));
        sLp.topMargin = dp(16);
        root.addView(btnSave, sLp);

        sv.addView(root);
        return sv;
    }

    private TextView label(String s) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextColor(Color.parseColor("#EAF6FF")); t.setTextSize(14); t.setTypeface(null, Typeface.BOLD);
        return t;
    }
    private TextView small(String s) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextColor(Color.parseColor("#7EA3C4")); t.setTextSize(12);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6); t.setLayoutParams(lp);
        return t;
    }
    private EditText field(String hint, boolean secret) {
        EditText e = new EditText(this);
        e.setHint(hint); e.setHintTextColor(Color.parseColor("#4E6E8E")); e.setTextColor(Color.parseColor("#EAF6FF"));
        e.setBackground(box("#091322", "#1E3A5F", 10)); e.setPadding(dp(12), dp(8), dp(12), dp(8));
        if (secret) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44));
        lp.topMargin = dp(6); e.setLayoutParams(lp);
        return e;
    }
    private Switch makeSwitch(String text, boolean checked) {
        Switch s = new Switch(this);
        s.setText(text); s.setChecked(checked); s.setTextColor(Color.parseColor("#EAF6FF")); s.setPadding(0, dp(6), 0, dp(6));
        return s;
    }
    private Button outlineBtn(String text) {
        Button b = new Button(this);
        b.setText(text); b.setAllCaps(false); b.setTextSize(12);
        b.setBackground(box("#0B1628", "#00E5FF", 10)); b.setTextColor(Color.parseColor("#00E5FF"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42));
        lp.topMargin = dp(8); b.setLayoutParams(lp);
        return b;
    }
}

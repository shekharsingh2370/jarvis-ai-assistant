package com.jarvis.assistant;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.jarvis.assistant.core.JarvisBrain;
import com.jarvis.assistant.core.PhoneController;
import com.jarvis.assistant.core.Prefs;
import com.jarvis.assistant.core.VoiceBiometrics;
import com.jarvis.assistant.service.JarvisForegroundService;
import com.jarvis.assistant.ui.ArcReactorView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity implements TextToSpeech.OnInitListener {
    private static final int REQ_PERMS = 101;
    private Prefs prefs;
    private PhoneController ctrl;
    private JarvisBrain brain;
    private TextToSpeech tts;
    private SpeechRecognizer recognizer;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    private ArcReactorView reactor;
    private TextView tvLockBadge, tvStatus, tvSubStatus;
    private LinearLayout llChat;
    private ScrollView scrollLog;
    private EditText etCmd;

    private boolean ttsReady = false;
    private boolean isBusy = false;
    private long lastVerifiedAt = 0L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        ctrl = new PhoneController(this);
        brain = new JarvisBrain(ctrl, prefs);
        tts = new TextToSpeech(this, this);

        getWindow().setStatusBarColor(Color.parseColor("#040914"));
        getWindow().setNavigationBarColor(Color.parseColor("#040914"));
        setContentView(buildUi());
        loadHistory();
        updateLockBadge();

        if (getIntent() != null && getIntent().getBooleanExtra("auto_listen", false)) {
            main.postDelayed(this::onReactorTap, 400);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent != null && intent.getBooleanExtra("auto_listen", false)) onReactorTap();
    }

    @Override protected void onResume() { super.onResume(); updateLockBadge(); }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private GradientDrawable box(String fillHex, String strokeHex, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(fillHex));
        gd.setCornerRadius(dp(radiusDp));
        if (strokeHex != null) gd.setStroke(dp(1), Color.parseColor(strokeHex));
        return gd;
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#040914"));
        root.setPadding(dp(16), dp(14), dp(16), dp(14));

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(this);
        title.setText("J.A.R.V.I.S");
        title.setTextColor(Color.parseColor("#00E5FF"));
        title.setTextSize(21);
        title.setTypeface(null, Typeface.BOLD);
        title.setLetterSpacing(0.18f);
        titleBox.addView(title);

        tvLockBadge = new TextView(this);
        tvLockBadge.setTextSize(10.5f);
        tvLockBadge.setTypeface(null, Typeface.BOLD);
        titleBox.addView(tvLockBadge);
        header.addView(titleBox);

        Button btnLock = smallBtn("Voice Lock", "#132D4E", "#00E5FF");
        btnLock.setOnClickListener(v -> startActivity(new Intent(this, VoiceEnrollActivity.class)));
        LinearLayout.LayoutParams lpLock = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(38));
        lpLock.rightMargin = dp(6);
        header.addView(btnLock, lpLock);

        Button btnSet = smallBtn("Settings", "#132D4E", "#EAF6FF");
        btnSet.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        header.addView(btnSet, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(38)));
        root.addView(header);

        // Arc Reactor
        FrameLayout rWrap = new FrameLayout(this);
        reactor = new ArcReactorView(this);
        reactor.setOnClickListener(v -> onReactorTap());
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(dp(200), dp(200), Gravity.CENTER);
        rWrap.addView(reactor, rlp);
        LinearLayout.LayoutParams rWrapLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(212));
        rWrapLp.topMargin = dp(6);
        root.addView(rWrap, rWrapLp);

        tvStatus = new TextView(this);
        tvStatus.setText("Tap Arc Reactor to Speak");
        tvStatus.setTextColor(Color.parseColor("#00E5FF"));
        tvStatus.setTextSize(15);
        tvStatus.setTypeface(null, Typeface.BOLD);
        tvStatus.setGravity(Gravity.CENTER);
        root.addView(tvStatus);

        tvSubStatus = new TextView(this);
        tvSubStatus.setText("Hindi • Hinglish • English Supported");
        tvSubStatus.setTextColor(Color.parseColor("#7EA3C4"));
        tvSubStatus.setTextSize(12);
        tvSubStatus.setGravity(Gravity.CENTER);
        root.addView(tvSubStatus);

        // Quick action chips
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        String[][] items = {
            {"Torch", "__TORCH__"},
            {"Battery", "battery status"},
            {"Time", "time kya hua hai"},
            {"Mausam", "Delhi ka mausam batao"},
            {"WhatsApp", "WhatsApp kholo"},
            {"YouTube", "YouTube kholo"},
            {"Joke", "ek joke sunao"}
        };
        for (String[] it : items) {
            TextView c = new TextView(this);
            c.setText(it[0]);
            c.setTextColor(Color.parseColor("#EAF6FF"));
            c.setTextSize(12);
            c.setBackground(box("#152B4A", "#285584", 99));
            c.setPadding(dp(14), dp(8), dp(14), dp(8));
            c.setOnClickListener(v -> {
                if ("__TORCH__".equals(it[1])) runCommand(ctrl.isTorchOn() ? "torch off" : "torch on");
                else runCommand(it[1]);
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            clp.rightMargin = dp(8);
            chips.addView(c, clp);
        }
        hsv.addView(chips);
        LinearLayout.LayoutParams hsvLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hsvLp.topMargin = dp(12);
        root.addView(hsv, hsvLp);

        // Chat log
        scrollLog = new ScrollView(this);
        scrollLog.setBackground(box("#0B182D", "#1E3A5F", 16));
        scrollLog.setPadding(dp(12), dp(12), dp(12), dp(12));
        llChat = new LinearLayout(this);
        llChat.setOrientation(LinearLayout.VERTICAL);
        scrollLog.addView(llChat);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        sLp.topMargin = dp(12);
        root.addView(scrollLog, sLp);

        // Bottom input bar
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        etCmd = new EditText(this);
        etCmd.setHint("Type command ya sawaal...");
        etCmd.setHintTextColor(Color.parseColor("#4E6E8E"));
        etCmd.setTextColor(Color.parseColor("#EAF6FF"));
        etCmd.setTextSize(14);
        etCmd.setSingleLine(true);
        etCmd.setImeOptions(EditorInfo.IME_ACTION_SEND);
        etCmd.setBackground(box("#10203A", "#1E3A5F", 12));
        etCmd.setPadding(dp(14), dp(10), dp(14), dp(10));
        etCmd.setOnEditorActionListener((v, act, ev) -> {
            if (act == EditorInfo.IME_ACTION_SEND) { submitText(); return true; }
            return false;
        });
        bar.addView(etCmd, new LinearLayout.LayoutParams(0, dp(46), 1f));

        Button btnAsk = smallBtn("Ask", "#00E5FF", "#040914");
        btnAsk.setTypeface(null, Typeface.BOLD);
        btnAsk.setOnClickListener(v -> submitText());
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(dp(72), dp(46));
        aLp.leftMargin = dp(8);
        bar.addView(btnAsk, aLp);

        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        barLp.topMargin = dp(10);
        root.addView(bar, barLp);
        return root;
    }

    private Button smallBtn(String text, String bgHex, String fgHex) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.parseColor(fgHex));
        b.setTextSize(12);
        b.setBackground(box(bgHex, null, 10));
        b.setPadding(dp(12), 0, dp(12), 0);
        return b;
    }

    private void updateLockBadge() {
        if (!prefs.isVoiceLockEnabled()) {
            tvLockBadge.setText("VOICE LOCK: OFF (ANY VOICE)");
            tvLockBadge.setTextColor(Color.parseColor("#FFD740"));
        } else if (prefs.hasVoiceProfile()) {
            tvLockBadge.setText("VOICE LOCK: ACTIVE (" + (int) (prefs.getVoiceThreshold() * 100) + "% STRICT)");
            tvLockBadge.setTextColor(Color.parseColor("#00E676"));
        } else {
            tvLockBadge.setText("VOICE LOCK: TAP 'VOICE LOCK' TO SETUP");
            tvLockBadge.setTextColor(Color.parseColor("#FFD740"));
        }
    }

    private void requestPerms() {
        ArrayList<String> list = new ArrayList<>();
        list.add(Manifest.permission.RECORD_AUDIO);
        list.add(Manifest.permission.CALL_PHONE);
        list.add(Manifest.permission.READ_CONTACTS);
        list.add(Manifest.permission.CAMERA);
        if (Build.VERSION.SDK_INT >= 33) list.add(Manifest.permission.POST_NOTIFICATIONS);
        requestPermissions(list.toArray(new String[0]), REQ_PERMS);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] grants) {
        if (req == REQ_PERMS && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            onReactorTap();
        } else {
            Toast.makeText(this, "Mic permission zaroori hai JARVIS ke liye.", Toast.LENGTH_LONG).show();
        }
    }

    private void onReactorTap() {
        if (isBusy) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPerms();
            return;
        }
        Prefs.VoiceProfile profile = prefs.getVoiceProfile();
        if (prefs.isVoiceLockEnabled() && profile == null) {
            tvStatus.setText("Pehle Voice Lock Set Karo");
            startActivity(new Intent(this, VoiceEnrollActivity.class));
            return;
        }
        long unlockMs = prefs.getSessionUnlockSeconds() * 1000L;
        boolean sessionValid = unlockMs > 0 && (System.currentTimeMillis() - lastVerifiedAt) < unlockMs;
        if (!prefs.isVoiceLockEnabled() || sessionValid) startSpeech();
        else verifyThenListen(profile);
    }

    private void verifyThenListen(Prefs.VoiceProfile profile) {
        isBusy = true;
        if (tts != null) tts.stop();
        reactor.setState(ArcReactorView.State.VERIFYING);
        tvStatus.setText("Bolo: \"Hey Jarvis\"");
        tvSubStatus.setText("Verifying your voiceprint...");

        bg.execute(() -> {
            VoiceBiometrics.CaptureResult cap = VoiceBiometrics.recordSample(1900L,
                lvl -> main.post(() -> reactor.setAudioLevel(lvl)));
            VoiceBiometrics.MatchResult res = VoiceBiometrics.verify(cap, profile, prefs.getVoiceThreshold());
            main.post(() -> {
                reactor.setAudioLevel(0f);
                if (res.matched) {
                    lastVerifiedAt = System.currentTimeMillis();
                    reactor.setState(ArcReactorView.State.VERIFIED);
                    tvStatus.setText("Voice Verified (" + (int) (res.finalScore * 100) + "%)");
                    tvSubStatus.setText("Welcome back, " + prefs.getOwnerName() + "!");
                    main.postDelayed(() -> { isBusy = false; startSpeech(); }, 400);
                } else {
                    reactor.setState(ArcReactorView.State.DENIED);
                    tvStatus.setText("ACCESS DENIED");
                    tvSubStatus.setText(res.reason);
                    String msg = "Access denied! Ye aawaz aapki nahi lag rahi, " + prefs.getOwnerName() + ".";
                    addBubble("JARVIS", msg, "LOCKED");
                    speak(msg);
                    main.postDelayed(() -> { reactor.setState(ArcReactorView.State.IDLE); isBusy = false; }, 1600);
                }
            });
        });
    }

    private void startSpeech() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "Speech service unavailable on this device.", Toast.LENGTH_LONG).show();
            return;
        }
        isBusy = true;
        if (tts != null) tts.stop();
        if (recognizer != null) { try { recognizer.destroy(); } catch (Exception ignored) {} }

        reactor.setState(ArcReactorView.State.LISTENING);
        tvStatus.setText("Listening...");
        tvSubStatus.setText("Command ya sawaal bolo, " + prefs.getOwnerName());

        recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle b) {}
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float rms) { reactor.setAudioLevel(Math.max(0f, Math.min(1f, (rms + 2f) / 12f))); }
            @Override public void onBufferReceived(byte[] b) {}
            @Override public void onEndOfSpeech() { reactor.setAudioLevel(0f); reactor.setState(ArcReactorView.State.THINKING); tvStatus.setText("Processing..."); }
            @Override public void onError(int err) {
                reactor.setAudioLevel(0f);
                reactor.setState(ArcReactorView.State.IDLE);
                tvStatus.setText("Tap Arc Reactor to Speak");
                tvSubStatus.setText("Sunai nahi diya — dubara tap karo.");
                isBusy = false;
            }
            @Override public void onResults(Bundle r) {
                reactor.setAudioLevel(0f);
                ArrayList<String> list = r != null ? r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) : null;
                String text = (list != null && !list.isEmpty()) ? list.get(0) : "";
                if (!text.isEmpty()) execute(text);
                else { reactor.setState(ArcReactorView.State.IDLE); tvStatus.setText("Tap Arc Reactor to Speak"); isBusy = false; }
            }
            @Override public void onPartialResults(Bundle p) {
                ArrayList<String> list = p != null ? p.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) : null;
                if (list != null && !list.isEmpty()) tvSubStatus.setText("\"" + list.get(0) + "\"");
            }
            @Override public void onEvent(int t, Bundle b) {}
        });

        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, prefs.getLanguageCode());
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        recognizer.startListening(i);
    }

    private void submitText() {
        String t = etCmd.getText().toString().trim();
        if (t.isEmpty() || isBusy) return;
        etCmd.setText("");
        runCommand(t);
    }

    private void runCommand(String t) { if (!isBusy) execute(t); }

    private void execute(String text) {
        isBusy = true;
        reactor.setState(ArcReactorView.State.THINKING);
        tvStatus.setText("Thinking...");
        tvSubStatus.setText("\"" + text + "\"");
        addBubble(prefs.getOwnerName().toUpperCase(), text, "CMD");
        prefs.saveHistory(prefs.getOwnerName().toUpperCase(), text, "CMD");

        bg.execute(() -> {
            JarvisBrain.Result res = brain.process(text);
            main.post(() -> {
                addBubble("JARVIS", res.reply, res.tag);
                prefs.saveHistory("JARVIS", res.reply, res.tag);
                tvStatus.setText("Tap Arc Reactor to Speak");
                tvSubStatus.setText(res.tag.replace('_', ' '));
                reactor.setState(ArcReactorView.State.IDLE);
                speak(res.reply);
                isBusy = false;
            });
        });
    }

    @Override
    public void onInit(int status) {
        if (status == TextToSpeech.SUCCESS) {
            Locale loc = "hi-IN".equals(prefs.getLanguageCode()) ? new Locale("hi", "IN") : new Locale("en", "IN");
            int r = tts.setLanguage(loc);
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) tts.setLanguage(new Locale("en", "IN"));
            tts.setPitch(0.92f);
            tts.setSpeechRate(1.02f);
            ttsReady = true;
        }
    }

    private void speak(String text) {
        if (prefs.isSpeakReplies() && ttsReady && tts != null) {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "j_" + System.currentTimeMillis());
        }
    }

    private void loadHistory() {
        llChat.removeAllViews();
        JSONArray arr = prefs.getHistory();
        if (arr.length() == 0) {
            addBubble("JARVIS", "Welcome " + prefs.getOwnerName() + "! Pehle upar 'Voice Lock' tap karke apni aawaz register kar lein, phir Arc Reactor dabakar boliye: \"Torch jala do\", \"WhatsApp kholo\", \"Delhi ka mausam batao\", ya kuchh bhi poochhiye!", "READY");
            return;
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null) addBubble(o.optString("speaker"), o.optString("text"), o.optString("badge"));
        }
    }

    private void addBubble(String speaker, String text, String badge) {
        boolean isJ = "JARVIS".equals(speaker);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(isJ ? Gravity.START : Gravity.END);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        wlp.bottomMargin = dp(10);

        TextView head = new TextView(this);
        head.setText(badge == null || badge.isEmpty() ? speaker : speaker + " • " + badge);
        head.setTextSize(10);
        head.setTypeface(null, Typeface.BOLD);
        head.setTextColor("LOCKED".equals(badge) ? Color.parseColor("#FF1744") : isJ ? Color.parseColor("#00E5FF") : Color.parseColor("#88A9C8"));
        wrap.addView(head);

        TextView body = new TextView(this);
        body.setText(text);
        body.setTextSize(13.5f);
        body.setTextColor(Color.parseColor("#EAF6FF"));
        body.setPadding(dp(12), dp(8), dp(12), dp(8));
        body.setBackground(box(isJ ? "#0D213B" : "#163458", isJ ? "#1E3A5F" : "#2D649C", 12));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(3);
        wrap.addView(body, blp);

        llChat.addView(wrap, wlp);
        scrollLog.post(() -> scrollLog.fullScroll(View.FOCUS_DOWN));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (recognizer != null) try { recognizer.destroy(); } catch (Exception ignored) {}
        if (tts != null) tts.shutdown();
        bg.shutdownNow();
        if (!prefs.isBgServiceEnabled()) stopService(new Intent(this, JarvisForegroundService.class));
    }
}

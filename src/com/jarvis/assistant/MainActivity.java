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
import android.speech.tts.UtteranceProgressListener;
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
    private static final int REQ_VOICE_FALLBACK = 102;

    private Prefs prefs;
    private PhoneController ctrl;
    private JarvisBrain brain;
    private TextToSpeech tts;
    private SpeechRecognizer recognizer;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    private ArcReactorView reactor;
    private TextView tvLockBadge, tvStatus, tvSubStatus, tvVoiceModePill;
    private LinearLayout llChat;
    private ScrollView scrollLog;
    private EditText etCmd;

    private boolean ttsReady = false;
    private boolean isBusy = false;
    private boolean isListening = false;
    private boolean activityVisible = false;
    private boolean awaitingTtsResume = false;
    private int consecutiveRecErrors = 0;
    private long lastVerifiedAt = 0L;

    private final Runnable restartVoiceTask = () -> {
        if (activityVisible && prefs.isHandsFreeMode() && !isBusy && !isListening && !awaitingTtsResume) {
            startSpeech(true);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(
                android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                    | android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            );
        }
        prefs = new Prefs(this);
        ctrl = new PhoneController(this);
        brain = new JarvisBrain(ctrl, prefs);
        tts = new TextToSpeech(this, this);

        getWindow().setStatusBarColor(Color.parseColor("#040914"));
        getWindow().setNavigationBarColor(Color.parseColor("#040914"));
        setContentView(buildUi());
        loadHistory();
        updateLockBadge();
        updateVoiceModeUi();
        handleSpecialIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleSpecialIntent(intent);
    }

    private void handleSpecialIntent(Intent intent) {
        if (intent == null) return;
        if (intent.getBooleanExtra("request_unlock", false)) {
            android.app.KeyguardManager km = (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
            if (km != null && km.isKeyguardLocked()) {
                km.requestDismissKeyguard(this, null);
            }
        }
        if (intent.getBooleanExtra("auto_listen", false)) {
            main.postDelayed(this::onReactorTap, 400);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityVisible = true;
        JarvisForegroundService.notifyMainVisibility(this, true);
        updateLockBadge();
        updateVoiceModeUi();
        if (prefs.isHandsFreeMode() && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            if (!prefs.isVoiceLockEnabled() || !prefs.hasVoiceProfile() || isSessionUnlocked()) {
                scheduleHandsFreeRestart(500);
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        activityVisible = false;
        main.removeCallbacks(restartVoiceTask);
        stopRecognizerClean();
        JarvisForegroundService.notifyMainVisibility(this, false);
        if (prefs.isBgServiceEnabled() && !JarvisForegroundService.isRunning) {
            Intent si = new Intent(this, JarvisForegroundService.class);
            try {
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(si); else startService(si);
            } catch (Exception ignored) {}
        }
    }

    private boolean isSessionUnlocked() {
        long unlockMs = prefs.getSessionUnlockSeconds() * 1000L;
        return unlockMs > 0 && (System.currentTimeMillis() - lastVerifiedAt) < unlockMs;
    }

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
        root.setPadding(dp(14), dp(12), dp(14), dp(12));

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
        title.setTextSize(20);
        title.setTypeface(null, Typeface.BOLD);
        title.setLetterSpacing(0.16f);
        titleBox.addView(title);

        tvLockBadge = new TextView(this);
        tvLockBadge.setTextSize(10f);
        tvLockBadge.setTypeface(null, Typeface.BOLD);
        titleBox.addView(tvLockBadge);
        header.addView(titleBox);

        Button btnSearch = smallBtn("Search", "#132D4E", "#00E5FF");
        btnSearch.setOnClickListener(v -> startActivity(new Intent(this, SearchActivity.class)));
        LinearLayout.LayoutParams lpS = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36));
        lpS.rightMargin = dp(5);
        header.addView(btnSearch, lpS);

        Button btnLock = smallBtn("Voice Lock", "#132D4E", "#EAF6FF");
        btnLock.setOnClickListener(v -> startActivity(new Intent(this, VoiceEnrollActivity.class)));
        LinearLayout.LayoutParams lpLock = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36));
        lpLock.rightMargin = dp(5);
        header.addView(btnLock, lpLock);

        Button btnSet = smallBtn("⚙", "#132D4E", "#EAF6FF");
        btnSet.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        header.addView(btnSet, new LinearLayout.LayoutParams(dp(40), dp(36)));
        root.addView(header);

        // Voice Command Mode Toggle Pill
        tvVoiceModePill = new TextView(this);
        tvVoiceModePill.setGravity(Gravity.CENTER);
        tvVoiceModePill.setTextSize(12);
        tvVoiceModePill.setTypeface(null, Typeface.BOLD);
        tvVoiceModePill.setPadding(dp(14), dp(8), dp(14), dp(8));
        tvVoiceModePill.setOnClickListener(v -> toggleVoiceCommandMode());
        LinearLayout.LayoutParams vmLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        vmLp.topMargin = dp(10);
        root.addView(tvVoiceModePill, vmLp);

        // Arc Reactor
        FrameLayout rWrap = new FrameLayout(this);
        reactor = new ArcReactorView(this);
        reactor.setOnClickListener(v -> onReactorTap());
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(dp(188), dp(188), Gravity.CENTER);
        rWrap.addView(reactor, rlp);
        LinearLayout.LayoutParams rWrapLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(196));
        rWrapLp.topMargin = dp(4);
        root.addView(rWrap, rWrapLp);

        tvStatus = new TextView(this);
        tvStatus.setText("Tap Arc Reactor to Speak");
        tvStatus.setTextColor(Color.parseColor("#00E5FF"));
        tvStatus.setTextSize(14.5f);
        tvStatus.setTypeface(null, Typeface.BOLD);
        tvStatus.setGravity(Gravity.CENTER);
        root.addView(tvStatus);

        tvSubStatus = new TextView(this);
        tvSubStatus.setText("Hindi • Hinglish • English • Built-in Search");
        tvSubStatus.setTextColor(Color.parseColor("#7EA3C4"));
        tvSubStatus.setTextSize(11.5f);
        tvSubStatus.setGravity(Gravity.CENTER);
        root.addView(tvSubStatus);

        // Quick action chips
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        String[][] items = {
            {"🔎 Search", "__SEARCH__"},
            {"Torch", "__TORCH__"},
            {"News", "India news batao"},
            {"Battery", "battery status"},
            {"Time", "time kya hua hai"},
            {"Mausam", "Delhi ka mausam batao"},
            {"WhatsApp", "WhatsApp kholo"},
            {"Joke", "ek joke sunao"}
        };
        for (String[] it : items) {
            TextView c = new TextView(this);
            c.setText(it[0]);
            c.setTextColor(Color.parseColor("#EAF6FF"));
            c.setTextSize(12);
            c.setBackground(box("#152B4A", "#285584", 99));
            c.setPadding(dp(13), dp(7), dp(13), dp(7));
            c.setOnClickListener(v -> {
                if ("__SEARCH__".equals(it[1])) startActivity(new Intent(this, SearchActivity.class));
                else if ("__TORCH__".equals(it[1])) runCommand(ctrl.isTorchOn() ? "torch off" : "torch on");
                else runCommand(it[1]);
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            clp.rightMargin = dp(7);
            chips.addView(c, clp);
        }
        hsv.addView(chips);
        LinearLayout.LayoutParams hsvLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hsvLp.topMargin = dp(10);
        root.addView(hsv, hsvLp);

        // Chat log
        scrollLog = new ScrollView(this);
        scrollLog.setBackground(box("#0B182D", "#1E3A5F", 16));
        scrollLog.setPadding(dp(12), dp(12), dp(12), dp(12));
        llChat = new LinearLayout(this);
        llChat.setOrientation(LinearLayout.VERTICAL);
        scrollLog.addView(llChat);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        sLp.topMargin = dp(10);
        root.addView(scrollLog, sLp);

        // Bottom input bar
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        etCmd = new EditText(this);
        etCmd.setHint("Command, search, ya sawaal...");
        etCmd.setHintTextColor(Color.parseColor("#4E6E8E"));
        etCmd.setTextColor(Color.parseColor("#EAF6FF"));
        etCmd.setTextSize(14);
        etCmd.setSingleLine(true);
        etCmd.setImeOptions(EditorInfo.IME_ACTION_SEND);
        etCmd.setBackground(box("#10203A", "#1E3A5F", 12));
        etCmd.setPadding(dp(12), dp(10), dp(12), dp(10));
        etCmd.setOnEditorActionListener((v, act, ev) -> {
            if (act == EditorInfo.IME_ACTION_SEND) { submitText(); return true; }
            return false;
        });
        bar.addView(etCmd, new LinearLayout.LayoutParams(0, dp(45), 1f));

        Button btnAsk = smallBtn("Ask", "#00E5FF", "#040914");
        btnAsk.setTypeface(null, Typeface.BOLD);
        btnAsk.setOnClickListener(v -> submitText());
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(dp(64), dp(45));
        aLp.leftMargin = dp(6);
        bar.addView(btnAsk, aLp);

        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        barLp.topMargin = dp(8);
        root.addView(bar, barLp);
        return root;
    }

    private Button smallBtn(String text, String bgHex, String fgHex) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.parseColor(fgHex));
        b.setTextSize(11.5f);
        b.setBackground(box(bgHex, "#1E3A5F", 10));
        b.setPadding(dp(10), 0, dp(10), 0);
        return b;
    }

    private void updateLockBadge() {
        if (!prefs.isVoiceLockEnabled()) {
            tvLockBadge.setText("VOICE LOCK: OFF");
            tvLockBadge.setTextColor(Color.parseColor("#FFD740"));
        } else if (prefs.hasVoiceProfile()) {
            tvLockBadge.setText("VOICE LOCK: ACTIVE (" + (int) (prefs.getVoiceThreshold() * 100) + "%)");
            tvLockBadge.setTextColor(Color.parseColor("#00E676"));
        } else {
            tvLockBadge.setText("VOICE LOCK: SETUP KARO");
            tvLockBadge.setTextColor(Color.parseColor("#FFD740"));
        }
    }

    private void updateVoiceModeUi() {
        boolean on = prefs.isHandsFreeMode();
        boolean wake = prefs.isWakeWordRequired();
        if (on) {
            tvVoiceModePill.setText(wake ? "🎙 VOICE COMMAND MODE: ON  (Bolo \"Jarvis ...\")  • Tap to Stop" : "🎙 VOICE COMMAND MODE: ON  (Direct Bolte Raho)  • Tap to Stop");
            tvVoiceModePill.setTextColor(Color.parseColor("#040914"));
            tvVoiceModePill.setBackground(box("#00E676", "#00E676", 99));
        } else {
            tvVoiceModePill.setText("🎙 Voice Command Mode: OFF  • Tap to Enable Hands-Free");
            tvVoiceModePill.setTextColor(Color.parseColor("#00E5FF"));
            tvVoiceModePill.setBackground(box("#0C2038", "#00E5FF", 99));
        }
    }

    private void toggleVoiceCommandMode() {
        boolean next = !prefs.isHandsFreeMode();
        prefs.setHandsFreeMode(next);
        updateVoiceModeUi();
        if (next) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPerms();
                return;
            }
            if (prefs.isVoiceLockEnabled() && prefs.hasVoiceProfile() && !isSessionUnlocked()) {
                verifyThenListen(prefs.getVoiceProfile());
            } else {
                consecutiveRecErrors = 0;
                startSpeech(true);
            }
        } else {
            main.removeCallbacks(restartVoiceTask);
            stopRecognizerClean();
            reactor.setState(ArcReactorView.State.IDLE);
            tvStatus.setText("Tap Arc Reactor to Speak");
            tvSubStatus.setText("Voice Command Mode OFF");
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
            if (prefs.isHandsFreeMode()) startSpeech(true); else onReactorTap();
        } else {
            prefs.setHandsFreeMode(false);
            updateVoiceModeUi();
            Toast.makeText(this, "Mic permission zaroori hai Voice Command Mode ke liye.", Toast.LENGTH_LONG).show();
        }
    }

    private void onReactorTap() {
        if (isBusy) return;
        if (isListening) {
            stopRecognizerClean();
            reactor.setState(ArcReactorView.State.IDLE);
            tvStatus.setText("Tap Arc Reactor to Speak");
            return;
        }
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
        if (!prefs.isVoiceLockEnabled() || isSessionUnlocked()) startSpeech(prefs.isHandsFreeMode());
        else verifyThenListen(profile);
    }

    private void verifyThenListen(Prefs.VoiceProfile profile) {
        isBusy = true;
        main.removeCallbacks(restartVoiceTask);
        stopRecognizerClean();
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
                    tvSubStatus.setText("Unlocked! Listening for commands...");
                    main.postDelayed(() -> { isBusy = false; startSpeech(prefs.isHandsFreeMode()); }, 380);
                } else {
                    reactor.setState(ArcReactorView.State.DENIED);
                    tvStatus.setText("ACCESS DENIED");
                    tvSubStatus.setText(res.reason);
                    String msg = "Access denied! Ye aawaz aapki nahi lag rahi, " + prefs.getOwnerName() + ".";
                    addBubble("JARVIS", msg, "LOCKED", null, null);
                    speak(msg, false);
                    main.postDelayed(() -> { reactor.setState(ArcReactorView.State.IDLE); isBusy = false; }, 1500);
                }
            });
        });
    }

    private void startSpeech(boolean handsFreeLoop) {
        if (!activityVisible) return;
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            launchVoiceIntentFallback();
            return;
        }
        main.removeCallbacks(restartVoiceTask);
        stopRecognizerClean();
        if (tts != null) tts.stop();
        awaitingTtsResume = false;
        isListening = true;

        reactor.setState(ArcReactorView.State.LISTENING);
        tvStatus.setText(handsFreeLoop ? "Voice Mode Listening..." : "Listening...");
        tvSubStatus.setText(prefs.isWakeWordRequired() && handsFreeLoop
            ? "Bolo: \"Jarvis <command>\""
            : "Command, search ya sawaal bolo, " + prefs.getOwnerName());

        try {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle b) { consecutiveRecErrors = 0; }
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float rms) {
                    reactor.setAudioLevel(Math.max(0f, Math.min(1f, (rms + 2f) / 12f)));
                }
                @Override public void onBufferReceived(byte[] b) {}
                @Override public void onEndOfSpeech() {
                    reactor.setAudioLevel(0f);
                    tvStatus.setText("Processing...");
                }
                @Override public void onError(int err) {
                    isListening = false;
                    reactor.setAudioLevel(0f);
                    if (prefs.isHandsFreeMode() && activityVisible && !isBusy && !awaitingTtsResume) {
                        consecutiveRecErrors++;
                        if (err == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                            prefs.setHandsFreeMode(false);
                            updateVoiceModeUi();
                            Toast.makeText(MainActivity.this, "Mic permission allow karein.", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        long delayMs = (err == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) ? 1400
                            : (consecutiveRecErrors > 5 ? 2000 : 500);
                        reactor.setState(ArcReactorView.State.IDLE);
                        tvStatus.setText("Voice Mode Ready...");
                        tvSubStatus.setText("Listening dubara start ho raha hai...");
                        scheduleHandsFreeRestart(delayMs);
                    } else {
                        reactor.setState(ArcReactorView.State.IDLE);
                        tvStatus.setText("Tap Arc Reactor to Speak");
                        if (err == SpeechRecognizer.ERROR_NO_MATCH || err == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                            tvSubStatus.setText("Sunai nahi diya — dubara bolo.");
                        } else {
                            tvSubStatus.setText("Mic error (" + err + ") — tap to retry.");
                        }
                    }
                }
                @Override public void onResults(Bundle r) {
                    isListening = false;
                    reactor.setAudioLevel(0f);
                    ArrayList<String> list = r != null ? r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) : null;
                    String text = (list != null && !list.isEmpty()) ? list.get(0).trim() : "";
                    if (text.isEmpty()) {
                        if (prefs.isHandsFreeMode()) scheduleHandsFreeRestart(450);
                        else { reactor.setState(ArcReactorView.State.IDLE); tvStatus.setText("Tap Arc Reactor to Speak"); }
                        return;
                    }
                    handleSpokenText(text, handsFreeLoop);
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
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, prefs.getLanguageCode());
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false);
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            recognizer.startListening(i);
        } catch (Exception e) {
            isListening = false;
            launchVoiceIntentFallback();
        }
    }

    private void handleSpokenText(String raw, boolean fromHandsFree) {
        String cmd = raw.trim();
        if (fromHandsFree && prefs.isWakeWordRequired()) {
            String low = cmd.toLowerCase(Locale.ROOT);
            String[] wakes = {"hey jarvis", "ok jarvis", "hello jarvis", "jarvis", "हे जार्विस", "जार्विस"};
            boolean matched = false;
            for (String w : wakes) {
                if (low.contains(w)) {
                    int idx = low.indexOf(w);
                    cmd = cmd.substring(idx + w.length()).replaceAll("^[,\\s.!]+", "").trim();
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                tvSubStatus.setText("Wake word 'Jarvis' ka intezaar...");
                scheduleHandsFreeRestart(350);
                return;
            }
            if (cmd.isEmpty()) {
                String greet = "Ji " + prefs.getOwnerName() + ", boliye!";
                addBubble("JARVIS", greet, "WAKE", null, null);
                speak(greet, true);
                return;
            }
        }
        // Refresh session window while owner keeps talking
        if (isSessionUnlocked()) lastVerifiedAt = System.currentTimeMillis();
        execute(cmd);
    }

    private void launchVoiceIntentFallback() {
        try {
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, prefs.getLanguageCode());
            i.putExtra(RecognizerIntent.EXTRA_PROMPT, "JARVIS sun raha hai — command bolo...");
            startActivityForResult(i, REQ_VOICE_FALLBACK);
        } catch (Exception e) {
            Toast.makeText(this, "Is device par Speech Recognition service install nahi hai.", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == REQ_VOICE_FALLBACK && res == RESULT_OK && data != null) {
            ArrayList<String> list = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (list != null && !list.isEmpty()) execute(list.get(0));
        }
    }

    private void scheduleHandsFreeRestart(long delayMs) {
        main.removeCallbacks(restartVoiceTask);
        main.postDelayed(restartVoiceTask, delayMs);
    }

    private void stopRecognizerClean() {
        isListening = false;
        if (recognizer != null) {
            try { recognizer.stopListening(); } catch (Exception ignored) {}
            try { recognizer.cancel(); } catch (Exception ignored) {}
            try { recognizer.destroy(); } catch (Exception ignored) {}
            recognizer = null;
        }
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
        main.removeCallbacks(restartVoiceTask);
        stopRecognizerClean();
        reactor.setState(ArcReactorView.State.THINKING);
        tvStatus.setText("Thinking...");
        tvSubStatus.setText("\"" + text + "\"");
        addBubble(prefs.getOwnerName().toUpperCase(), text, "CMD", null, null);
        prefs.saveHistory(prefs.getOwnerName().toUpperCase(), text, "CMD");

        final boolean lockedNow;
        android.app.KeyguardManager kmExec = (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        lockedNow = kmExec != null && kmExec.isKeyguardLocked();

        bg.execute(() -> {
            JarvisBrain.Result res = brain.process(text, lockedNow);
            main.post(() -> {
                if (res.stopVoiceMode) {
                    prefs.setHandsFreeMode(false);
                    updateVoiceModeUi();
                }
                if (res.needsUnlock && kmExec != null && kmExec.isKeyguardLocked()) {
                    kmExec.requestDismissKeyguard(MainActivity.this, null);
                }
                addBubble("JARVIS", res.reply, res.tag, res.openSearchQuery, res.openSearchMode);
                prefs.saveHistory("JARVIS", res.reply, res.tag);
                tvStatus.setText(prefs.isHandsFreeMode() ? "Voice Mode Active" : "Tap Arc Reactor to Speak");
                tvSubStatus.setText(res.tag.replace('_', ' '));
                reactor.setState(ArcReactorView.State.IDLE);
                isBusy = false;

                boolean resumeAfterSpeech = prefs.isHandsFreeMode() && !res.stopVoiceMode && res.openSearchQuery == null && !res.needsUnlock;
                speak(res.reply, resumeAfterSpeech);

                if (res.openSearchQuery != null && !res.openSearchQuery.isEmpty() && !lockedNow) {
                    Intent si = new Intent(MainActivity.this, SearchActivity.class);
                    si.putExtra(SearchActivity.EXTRA_QUERY, res.openSearchQuery);
                    si.putExtra(SearchActivity.EXTRA_MODE, res.openSearchMode == null ? "ALL" : res.openSearchMode);
                    startActivity(si);
                }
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
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String utteranceId) {}
                @Override public void onDone(String utteranceId) {
                    main.post(() -> {
                        if (awaitingTtsResume) {
                            awaitingTtsResume = false;
                            scheduleHandsFreeRestart(450);
                        }
                    });
                }
                @Override public void onError(String utteranceId) {
                    main.post(() -> {
                        if (awaitingTtsResume) {
                            awaitingTtsResume = false;
                            scheduleHandsFreeRestart(650);
                        }
                    });
                }
            });
            ttsReady = true;
        }
    }

    private void speak(String text, boolean resumeHandsFreeAfter) {
        if (prefs.isSpeakReplies() && ttsReady && tts != null) {
            awaitingTtsResume = resumeHandsFreeAfter;
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "j_" + System.currentTimeMillis());
            if (resumeHandsFreeAfter) {
                // Safety fallback timer in case TTS callback doesn't fire on some OEM voices
                main.postDelayed(() -> {
                    if (awaitingTtsResume) {
                        awaitingTtsResume = false;
                        scheduleHandsFreeRestart(450);
                    }
                }, 9000);
            }
        } else if (resumeHandsFreeAfter) {
            scheduleHandsFreeRestart(600);
        }
    }

    private void loadHistory() {
        llChat.removeAllViews();
        JSONArray arr = prefs.getHistory();
        if (arr.length() == 0) {
            addBubble("JARVIS", "Welcome " + prefs.getOwnerName() + "! Upar 'Voice Command Mode' ON karke seedha boliye: \"Torch jala do\", \"Search ISRO news\", \"Delhi ka mausam batao\", ya kuchh bhi poochhiye!", "READY", null, null);
            return;
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null) addBubble(o.optString("speaker"), o.optString("text"), o.optString("badge"), null, null);
        }
    }

    private void addBubble(String speaker, String text, String badge, String searchQ, String searchMode) {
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

        if (searchQ != null && !searchQ.isEmpty()) {
            TextView link = new TextView(this);
            link.setText("🔎  Open full search results for \"" + searchQ + "\"");
            link.setTextSize(11.5f);
            link.setTypeface(null, Typeface.BOLD);
            link.setTextColor(Color.parseColor("#00E5FF"));
            link.setPadding(dp(10), dp(6), dp(10), dp(6));
            link.setBackground(box("#0C253E", "#00E5FF", 99));
            link.setOnClickListener(v -> {
                Intent si = new Intent(this, SearchActivity.class);
                si.putExtra(SearchActivity.EXTRA_QUERY, searchQ);
                si.putExtra(SearchActivity.EXTRA_MODE, searchMode == null ? "ALL" : searchMode);
                startActivity(si);
            });
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            llp.topMargin = dp(4);
            wrap.addView(link, llp);
        }

        llChat.addView(wrap, wlp);
        scrollLog.post(() -> scrollLog.fullScroll(View.FOCUS_DOWN));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacks(restartVoiceTask);
        stopRecognizerClean();
        if (tts != null) tts.shutdown();
        bg.shutdownNow();
        if (!prefs.isBgServiceEnabled()) stopService(new Intent(this, JarvisForegroundService.class));
    }
}

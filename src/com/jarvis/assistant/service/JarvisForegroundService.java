package com.jarvis.assistant.service;

import android.Manifest;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import com.jarvis.assistant.MainActivity;
import com.jarvis.assistant.R;
import com.jarvis.assistant.SearchActivity;
import com.jarvis.assistant.core.JarvisBrain;
import com.jarvis.assistant.core.PhoneController;
import com.jarvis.assistant.core.Prefs;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Real Always-On Background Voice Service for JARVIS:
 *  - Works even when another app is open OR when the phone is locked (PARTIAL_WAKE_LOCK)
 *  - Hands off mic automatically when MainActivity is visible so both never fight
 *  - Optional draggable Floating Arc Reactor bubble over other apps (SYSTEM_ALERT_WINDOW)
 *  - Executes safe lock-screen commands immediately & speaks replies aloud
 *  - Wakes screen & opens JARVIS/unlock prompt only when requested or needed
 */
public class JarvisForegroundService extends Service implements TextToSpeech.OnInitListener {
    private static final String CHANNEL_ID = "jarvis_bg_channel";
    private static final int NOTIF_ID = 1001;

    public static final String ACTION_STOP = "com.jarvis.assistant.STOP_SERVICE";
    public static final String ACTION_TOGGLE_PAUSE = "com.jarvis.assistant.TOGGLE_PAUSE";
    public static final String ACTION_LISTEN_NOW = "com.jarvis.assistant.LISTEN_NOW";
    public static final String ACTION_REFRESH_OVERLAY = "com.jarvis.assistant.REFRESH_OVERLAY";

    public static volatile boolean isRunning = false;
    public static volatile boolean mainActivityVisible = false;

    private Prefs prefs;
    private PhoneController ctrl;
    private JarvisBrain brain;
    private TextToSpeech tts;
    private SpeechRecognizer recognizer;
    private PowerManager.WakeLock wakeLock;
    private WindowManager windowManager;
    private TextView bubbleView;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    private boolean ttsReady = false;
    private boolean paused = false;
    private boolean listening = false;
    private boolean busy = false;
    private boolean awaitingTts = false;
    private boolean forceNextCommandNoWake = false;
    private int errorStreak = 0;

    private final Runnable listenLoopTask = () -> {
        if (isRunning && !paused && !mainActivityVisible && !busy && !listening && !awaitingTts) {
            startBgListen();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        isRunning = true;
        prefs = new Prefs(this);
        ctrl = new PhoneController(this);
        brain = new JarvisBrain(ctrl, prefs);
        tts = new TextToSpeech(this, this);
        createChannel();
        acquireWakeLock();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action)) {
            prefs.setBgServiceEnabled(false);
            stopSelfClean();
            return START_NOT_STICKY;
        }
        if (ACTION_TOGGLE_PAUSE.equals(action)) {
            paused = !paused;
            if (paused) {
                main.removeCallbacks(listenLoopTask);
                destroyRecognizer();
                setBubbleColor("#FFD740", "⏸");
            } else {
                setBubbleColor("#00E5FF", "J");
                scheduleListen(350);
            }
            updateNotification(paused ? "Paused • Tap Resume" : "Listening in background...");
            return START_STICKY;
        }
        if (ACTION_LISTEN_NOW.equals(action)) {
            paused = false;
            forceNextCommandNoWake = true;
            wakeScreenBriefly();
            destroyRecognizer();
            scheduleListen(180);
        }
        if (ACTION_REFRESH_OVERLAY.equals(action)) {
            syncFloatingBubble();
        }

        startForeground(NOTIF_ID, buildNotification(paused ? "Paused • Tap Resume" : "Background Active • Say \"Jarvis ...\""));
        syncFloatingBubble();
        if (!paused && !mainActivityVisible) scheduleListen(600);
        return START_STICKY;
    }

    public static void notifyMainVisibility(Context ctx, boolean visible) {
        mainActivityVisible = visible;
        if (visible && isRunning) {
            // MainActivity takes over the mic while open
            Intent i = new Intent(ctx, JarvisForegroundService.class);
            i.setAction(ACTION_REFRESH_OVERLAY);
            try { ctx.startService(i); } catch (Exception ignored) {}
        }
    }

    private void acquireWakeLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Jarvis::BgVoiceLock");
                wakeLock.setReferenceCounted(false);
                wakeLock.acquire();
            }
        } catch (Exception ignored) {}
    }

    private void wakeScreenBriefly() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) {
                @SuppressWarnings("deprecation")
                PowerManager.WakeLock screenWl = pm.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP | PowerManager.ON_AFTER_RELEASE,
                    "Jarvis::WakeScreen"
                );
                screenWl.acquire(6000L);
            }
        } catch (Exception ignored) {}
    }

    private void startBgListen() {
        if (!isRunning || paused || mainActivityVisible || busy || awaitingTts) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            updateNotification("Mic permission missing — open JARVIS");
            return;
        }
        KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        if (km != null && km.isKeyguardLocked() && !prefs.isLockScreenAllowed()) {
            scheduleListen(3000);
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            updateNotification("Google Speech service not available");
            return;
        }

        destroyRecognizer();
        listening = true;
        setBubbleColor("#00E5FF", "●");

        try {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle b) { errorStreak = 0; }
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float rms) {}
                @Override public void onBufferReceived(byte[] b) {}
                @Override public void onEndOfSpeech() { setBubbleColor("#FFB300", "…"); }
                @Override public void onError(int err) {
                    listening = false;
                    errorStreak++;
                    setBubbleColor("#00E5FF", "J");
                    if (!paused && !mainActivityVisible && !busy && !awaitingTts) {
                        long delay = (err == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) ? 1800
                            : (errorStreak > 6 ? 3500 : 750);
                        scheduleListen(delay);
                    }
                }
                @Override public void onResults(Bundle r) {
                    listening = false;
                    ArrayList<String> list = r != null ? r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) : null;
                    String text = (list != null && !list.isEmpty()) ? list.get(0).trim() : "";
                    if (text.isEmpty()) {
                        forceNextCommandNoWake = false;
                        setBubbleColor("#00E5FF", "J");
                        scheduleListen(500);
                        return;
                    }
                    handleBgUtterance(text);
                }
                @Override public void onPartialResults(Bundle p) {}
                @Override public void onEvent(int t, Bundle b) {}
            });

            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, prefs.getLanguageCode());
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, prefs.getLanguageCode());
            i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false);
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            recognizer.startListening(i);
        } catch (Exception e) {
            listening = false;
            scheduleListen(2000);
        }
    }

    private void handleBgUtterance(String raw) {
        String cmd = raw.trim();
        boolean bypassWake = forceNextCommandNoWake;
        forceNextCommandNoWake = false;

        if (!bypassWake) {
            // In background mode, always listen for Wake Word so normal phone/TV talk doesn't accidentally trigger
            String low = cmd.toLowerCase(Locale.ROOT);
            String[] wakes = {"hey jarvis", "ok jarvis", "hello jarvis", "jarvis", "हे जार्विस", "जार्विस"};
            boolean hit = false;
            for (String w : wakes) {
                if (low.contains(w)) {
                    int idx = low.indexOf(w);
                    cmd = cmd.substring(idx + w.length()).replaceAll("^[,\\s.!]+", "").trim();
                    hit = true;
                    break;
                }
            }
            if (!hit) {
                setBubbleColor("#00E5FF", "J");
                scheduleListen(400);
                return;
            }
            if (cmd.isEmpty()) {
                wakeScreenBriefly();
                forceNextCommandNoWake = true;
                String greet = "Ji " + prefs.getOwnerName() + ", boliye!";
                updateNotification("Listening for command...");
                setBubbleColor("#00E676", "!");
                speak(greet, true);
                return;
            }
        }

        // Process command in background
        busy = true;
        destroyRecognizer();
        setBubbleColor("#FFB300", "⚡");
        updateNotification("Running: " + cmd);

        final String finalCmd = cmd;
        KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        final boolean locked = km != null && km.isKeyguardLocked();

        bg.execute(() -> {
            JarvisBrain.Result res = brain.process(finalCmd, locked);
            main.post(() -> {
                prefs.saveHistory(prefs.getOwnerName().toUpperCase(), finalCmd, "BG");
                prefs.saveHistory("JARVIS", res.reply, res.tag);
                updateNotification(res.reply);
                setBubbleColor("#00E676", "✓");

                if (res.wakeScreen || (locked && res.needsUnlock)) {
                    wakeScreenBriefly();
                    Intent open = new Intent(this, MainActivity.class);
                    open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    if (res.needsUnlock) open.putExtra("request_unlock", true);
                    open.putExtra("last_reply", res.reply);
                    startActivity(open);
                } else if (res.openSearchQuery != null && !res.openSearchQuery.isEmpty() && !locked) {
                    Intent si = new Intent(this, SearchActivity.class);
                    si.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    si.putExtra(SearchActivity.EXTRA_QUERY, res.openSearchQuery);
                    si.putExtra(SearchActivity.EXTRA_MODE, res.openSearchMode == null ? "ALL" : res.openSearchMode);
                    startActivity(si);
                }

                if (res.stopVoiceMode) {
                    paused = true;
                    updateNotification("Paused • Tap Resume");
                    setBubbleColor("#FFD740", "⏸");
                }
                busy = false;
                speak(res.reply, !paused && !mainActivityVisible);
                main.postDelayed(() -> setBubbleColor(paused ? "#FFD740" : "#00E5FF", paused ? "⏸" : "J"), 1800);
            });
        });
    }

    private void syncFloatingBubble() {
        boolean want = prefs.isFloatingBubbleEnabled() && prefs.isBgServiceEnabled() && Settings.canDrawOverlays(this);
        if (!want) {
            removeFloatingBubble();
            return;
        }
        if (bubbleView != null) return;
        try {
            windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
            int size = dp(52);
            int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                size, size, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            );
            params.gravity = Gravity.TOP | Gravity.END;
            params.x = dp(12);
            params.y = dp(180);

            bubbleView = new TextView(this);
            bubbleView.setText("J");
            bubbleView.setTextColor(Color.parseColor("#040914"));
            bubbleView.setTextSize(19);
            bubbleView.setTypeface(null, Typeface.BOLD);
            bubbleView.setGravity(Gravity.CENTER);
            setBubbleColor("#00E5FF", "J");

            bubbleView.setOnTouchListener(new View.OnTouchListener() {
                private int startX, startY;
                private float touchX, touchY;
                private boolean moved;
                @Override
                public boolean onTouch(View v, MotionEvent e) {
                    switch (e.getAction()) {
                        case MotionEvent.ACTION_DOWN:
                            startX = params.x; startY = params.y;
                            touchX = e.getRawX(); touchY = e.getRawY();
                            moved = false;
                            return true;
                        case MotionEvent.ACTION_MOVE:
                            int dx = (int) (touchX - e.getRawX());
                            int dy = (int) (e.getRawY() - touchY);
                            if (Math.abs(dx) > 8 || Math.abs(dy) > 8) moved = true;
                            params.x = startX + dx;
                            params.y = startY + dy;
                            try { windowManager.updateViewLayout(bubbleView, params); } catch (Exception ignored) {}
                            return true;
                        case MotionEvent.ACTION_UP:
                            if (!moved) {
                                // Single tap: listen immediately inside whichever app is open!
                                paused = false;
                                forceNextCommandNoWake = true;
                                updateNotification("Listening for command...");
                                setBubbleColor("#00E676", "●");
                                destroyRecognizer();
                                scheduleListen(150);
                            }
                            return true;
                    }
                    return false;
                }
            });
            windowManager.addView(bubbleView, params);
        } catch (Exception ignored) {
            bubbleView = null;
        }
    }

    private void setBubbleColor(String hex, String text) {
        if (bubbleView == null) return;
        main.post(() -> {
            if (bubbleView == null) return;
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.OVAL);
            gd.setColor(Color.parseColor(hex));
            gd.setStroke(dp(2), Color.WHITE);
            bubbleView.setBackground(gd);
            bubbleView.setText(text);
        });
    }

    private void removeFloatingBubble() {
        if (bubbleView != null && windowManager != null) {
            try { windowManager.removeView(bubbleView); } catch (Exception ignored) {}
        }
        bubbleView = null;
    }

    private void scheduleListen(long delayMs) {
        main.removeCallbacks(listenLoopTask);
        main.postDelayed(listenLoopTask, delayMs);
    }

    private void destroyRecognizer() {
        listening = false;
        if (recognizer != null) {
            try { recognizer.stopListening(); } catch (Exception ignored) {}
            try { recognizer.cancel(); } catch (Exception ignored) {}
            try { recognizer.destroy(); } catch (Exception ignored) {}
            recognizer = null;
        }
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
                @Override public void onStart(String id) {}
                @Override public void onDone(String id) {
                    main.post(() -> {
                        if (awaitingTts) { awaitingTts = false; scheduleListen(550); }
                    });
                }
                @Override public void onError(String id) {
                    main.post(() -> {
                        if (awaitingTts) { awaitingTts = false; scheduleListen(800); }
                    });
                }
            });
            ttsReady = true;
        }
    }

    private void speak(String text, boolean resumeAfter) {
        if (prefs.isSpeakReplies() && ttsReady && tts != null) {
            awaitingTts = resumeAfter;
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "bg_" + System.currentTimeMillis());
            if (resumeAfter) {
                main.postDelayed(() -> {
                    if (awaitingTts) { awaitingTts = false; scheduleListen(550); }
                }, 9500);
            }
        } else if (resumeAfter) {
            scheduleListen(600);
        }
    }

    private void updateNotification(String text) {
        NotificationManager mgr = getSystemService(NotificationManager.class);
        if (mgr != null) mgr.notify(NOTIF_ID, buildNotification(text));
    }

    private Notification buildNotification(String status) {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        PendingIntent listenPi = PendingIntent.getService(this, 1,
            new Intent(this, JarvisForegroundService.class).setAction(ACTION_LISTEN_NOW),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        PendingIntent pausePi = PendingIntent.getService(this, 2,
            new Intent(this, JarvisForegroundService.class).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        PendingIntent stopPi = PendingIntent.getService(this, 3,
            new Intent(this, JarvisForegroundService.class).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_jarvis_logo)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(status)
            .setContentIntent(openPi)
            .setOngoing(true)
            .addAction(new Notification.Action.Builder(null, "Listen", listenPi).build())
            .addAction(new Notification.Action.Builder(null, paused ? "Resume" : "Pause", pausePi).build())
            .addAction(new Notification.Action.Builder(null, "Stop", stopPi).build())
            .build();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, getString(R.string.notification_channel_name), NotificationManager.IMPORTANCE_LOW);
            NotificationManager mgr = getSystemService(NotificationManager.class);
            if (mgr != null) mgr.createNotificationChannel(ch);
        }
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private void stopSelfClean() {
        isRunning = false;
        main.removeCallbacks(listenLoopTask);
        destroyRecognizer();
        removeFloatingBubble();
        if (tts != null) tts.shutdown();
        if (wakeLock != null && wakeLock.isHeld()) try { wakeLock.release(); } catch (Exception ignored) {}
        bg.shutdownNow();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        isRunning = false;
        main.removeCallbacks(listenLoopTask);
        destroyRecognizer();
        removeFloatingBubble();
        if (tts != null) tts.shutdown();
        if (wakeLock != null && wakeLock.isHeld()) try { wakeLock.release(); } catch (Exception ignored) {}
        bg.shutdownNow();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}

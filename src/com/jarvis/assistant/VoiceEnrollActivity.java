package com.jarvis.assistant;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import com.jarvis.assistant.core.Prefs;
import com.jarvis.assistant.core.VoiceBiometrics;
import com.jarvis.assistant.ui.ArcReactorView;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class VoiceEnrollActivity extends Activity {
    private Prefs prefs;
    private final List<VoiceBiometrics.FeatureVector> samples = new ArrayList<>();
    private final String[] phrases = {
        "\"Hey Jarvis, ye meri aawaz hai\"",
        "\"Jarvis, mera phone control karo\"",
        "\"Hello Jarvis, bas meri voice par run karna\""
    };
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private boolean recording = false;

    private ArcReactorView reactor;
    private TextView tvStep, tvPhrase, tvInfo;
    private ProgressBar pb;
    private Button btnRecord;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        getWindow().setStatusBarColor(Color.parseColor("#040914"));
        getWindow().setNavigationBarColor(Color.parseColor("#040914"));
        setContentView(buildUi());
        updateUi();
    }

    private int dp(int v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }
    private GradientDrawable box(String fill, String stroke, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.parseColor(fill));
        g.setCornerRadius(dp(r));
        if (stroke != null) g.setStroke(dp(1), Color.parseColor(stroke));
        return g;
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#040914"));
        root.setPadding(dp(20), dp(20), dp(20), dp(20));

        TextView title = new TextView(this);
        title.setText("VOICE LOCK SETUP");
        title.setTextColor(Color.parseColor("#00E5FF"));
        title.setTextSize(20);
        title.setTypeface(null, Typeface.BOLD);
        title.setLetterSpacing(0.14f);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Apni aawaz ke 3 sample record karo. Iske baad JARVIS aapki voice verify karke hi phone control karega.");
        sub.setTextColor(Color.parseColor("#7EA3C4"));
        sub.setTextSize(13);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(6);
        root.addView(sub, slp);

        reactor = new ArcReactorView(this);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(dp(176), dp(176));
        rlp.gravity = Gravity.CENTER_HORIZONTAL;
        rlp.topMargin = dp(18);
        root.addView(reactor, rlp);

        tvStep = new TextView(this);
        tvStep.setTextColor(Color.parseColor("#00E5FF"));
        tvStep.setTextSize(18);
        tvStep.setTypeface(null, Typeface.BOLD);
        tvStep.setGravity(Gravity.CENTER);
        root.addView(tvStep);

        tvPhrase = new TextView(this);
        tvPhrase.setBackground(box("#10203A", "#1E3A5F", 14));
        tvPhrase.setTextColor(Color.parseColor("#EAF6FF"));
        tvPhrase.setTextSize(16);
        tvPhrase.setTypeface(null, Typeface.BOLD);
        tvPhrase.setGravity(Gravity.CENTER);
        tvPhrase.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        plp.topMargin = dp(10);
        root.addView(tvPhrase, plp);

        pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(10));
        pblp.topMargin = dp(14);
        root.addView(pb, pblp);

        tvInfo = new TextView(this);
        tvInfo.setText("Shant jagah par phone ke paas bolkar button dabayein.");
        tvInfo.setTextColor(Color.parseColor("#7EA3C4"));
        tvInfo.setTextSize(12);
        tvInfo.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = dp(10);
        root.addView(tvInfo, ilp);

        View spacer = new View(this);
        root.addView(spacer, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        btnRecord = new Button(this);
        btnRecord.setAllCaps(false);
        btnRecord.setBackground(box("#00E5FF", null, 12));
        btnRecord.setTextColor(Color.parseColor("#040914"));
        btnRecord.setTypeface(null, Typeface.BOLD);
        btnRecord.setOnClickListener(v -> startRecord());
        root.addView(btnRecord, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(50)));

        Button btnTest = new Button(this);
        btnTest.setText("Test My Voice Match");
        btnTest.setAllCaps(false);
        btnTest.setBackground(box("#0B1628", "#00E5FF", 12));
        btnTest.setTextColor(Color.parseColor("#00E5FF"));
        btnTest.setOnClickListener(v -> testVoice());
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46));
        tlp.topMargin = dp(10);
        root.addView(btnTest, tlp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button btnReset = new Button(this);
        btnReset.setText("Reset Profile");
        btnReset.setAllCaps(false);
        btnReset.setBackgroundColor(Color.TRANSPARENT);
        btnReset.setTextColor(Color.parseColor("#FF1744"));
        btnReset.setOnClickListener(v -> {
            samples.clear(); prefs.clearVoiceProfile(); reactor.setState(ArcReactorView.State.IDLE);
            tvInfo.setText("Profile reset ho gaya. Naye 3 samples record karein."); updateUi();
        });
        row.addView(btnReset, new LinearLayout.LayoutParams(0, dp(44), 1f));

        Button btnDone = new Button(this);
        btnDone.setText("Done");
        btnDone.setAllCaps(false);
        btnDone.setBackgroundColor(Color.TRANSPARENT);
        btnDone.setTextColor(Color.parseColor("#00E676"));
        btnDone.setOnClickListener(v -> finish());
        row.addView(btnDone, new LinearLayout.LayoutParams(0, dp(44), 1f));
        root.addView(row);

        TextView note = new TextView(this);
        note.setText("Note: On-device voiceprint protects everyday access; loud noise or speakers can reduce accuracy.");
        note.setTextColor(Color.parseColor("#4E6E8E"));
        note.setTextSize(10.5f);
        note.setGravity(Gravity.CENTER);
        root.addView(note);
        return root;
    }

    private void updateUi() {
        if (samples.size() < 3) {
            int next = samples.size() + 1;
            tvStep.setText("Sample " + next + " of 3");
            tvPhrase.setText(phrases[samples.size()]);
            btnRecord.setText("Record Sample " + next);
            pb.setProgress((samples.size() * 100) / 3);
            if (prefs.hasVoiceProfile() && samples.isEmpty()) {
                tvInfo.setText("Voice Lock active hai! Test dabakar check karo ya naya profile record karo.");
            }
        } else {
            tvStep.setText("VOICE LOCK ACTIVE ✓");
            tvPhrase.setText("Aapki voiceprint save ho gayi hai!");
            btnRecord.setText("Re-record All 3 Samples");
            pb.setProgress(100);
        }
    }

    private void startRecord() {
        if (recording) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 201);
            return;
        }
        if (samples.size() >= 3) samples.clear();
        recording = true;
        btnRecord.setEnabled(false);
        reactor.setState(ArcReactorView.State.LISTENING);
        tvInfo.setText("Abhi bolna shuru karo... (2.8 sec recording)");

        bg.execute(() -> {
            VoiceBiometrics.CaptureResult cap = VoiceBiometrics.recordSample(2800L, lvl -> main.post(() -> reactor.setAudioLevel(lvl)));
            main.post(() -> {
                reactor.setAudioLevel(0f);
                if (cap.features == null || cap.voicedFrames < 8) {
                    reactor.setState(ArcReactorView.State.DENIED);
                    tvInfo.setText("Aawaz bahut dheemi thi. Thoda zor aur saaf bolo!");
                } else {
                    samples.add(cap.features);
                    reactor.setState(ArcReactorView.State.VERIFIED);
                    tvInfo.setText("Sample " + samples.size() + "/3 saved! (Frames: " + cap.voicedFrames + ", Pitch: " + (int) cap.features.pitchHz + " Hz)");
                    if (samples.size() == 3) {
                        VoiceBiometrics.FeatureVector avg = VoiceBiometrics.averageProfiles(samples);
                        prefs.saveVoiceProfile(avg.vector, avg.pitchHz, 3);
                        prefs.setVoiceLockEnabled(true);
                        Toast.makeText(this, "Voice Lock Activated!", Toast.LENGTH_LONG).show();
                    }
                    updateUi();
                }
                btnRecord.setEnabled(true);
                recording = false;
            });
        });
    }

    private void testVoice() {
        if (recording) return;
        Prefs.VoiceProfile profile = prefs.getVoiceProfile();
        if (profile == null) { Toast.makeText(this, "Pehle 3 samples record karo!", Toast.LENGTH_SHORT).show(); return; }
        recording = true;
        reactor.setState(ArcReactorView.State.VERIFYING);
        tvInfo.setText("Test: Bolo \"Hey Jarvis\"");
        bg.execute(() -> {
            VoiceBiometrics.CaptureResult cap = VoiceBiometrics.recordSample(2100L, lvl -> main.post(() -> reactor.setAudioLevel(lvl)));
            VoiceBiometrics.MatchResult res = VoiceBiometrics.verify(cap, profile, prefs.getVoiceThreshold());
            main.post(() -> {
                reactor.setAudioLevel(0f);
                reactor.setState(res.matched ? ArcReactorView.State.VERIFIED : ArcReactorView.State.DENIED);
                tvInfo.setText((res.matched ? "MATCHED ✓ " : "BLOCKED ✕ ") + "Score: " + (int) (res.finalScore * 100) + "% (Need " + (int) (prefs.getVoiceThreshold() * 100) + "%)");
                recording = false;
            });
        });
    }

    @Override protected void onDestroy() { super.onDestroy(); bg.shutdownNow(); }
}

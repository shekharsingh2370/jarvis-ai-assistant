package com.jarvis.assistant;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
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
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.jarvis.assistant.core.Prefs;
import com.jarvis.assistant.core.SearchEngine;
import org.json.JSONArray;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Built-in JARVIS Search Engine screen with:
 *  - Tabs: All / Wiki / News / Web
 *  - Voice Search mic button (with RecognizerIntent fallback)
 *  - Read-aloud TTS button for instant answers
 *  - Recent search history
 *  - One-tap external browser actions (Google, YouTube, Bing, DuckDuckGo)
 */
public class SearchActivity extends Activity implements TextToSpeech.OnInitListener {
    public static final String EXTRA_QUERY = "search_query";
    public static final String EXTRA_MODE = "search_mode";
    private static final int REQ_VOICE_INTENT = 301;
    private static final int REQ_MIC_PERM = 302;

    private Prefs prefs;
    private TextToSpeech tts;
    private SpeechRecognizer recognizer;
    private boolean ttsReady = false;
    private String currentMode = "ALL";
    private String lastSummary = "";

    private EditText etQuery;
    private TextView tvStatus;
    private LinearLayout llResults;
    private final List<TextView> tabViews = new ArrayList<>();
    private final String[] tabModes = {"ALL", "WIKI", "NEWS", "WEB"};
    private final String[] tabLabels = {"All", "Wiki", "News", "Web"};

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        tts = new TextToSpeech(this, this);
        getWindow().setStatusBarColor(Color.parseColor("#040914"));
        getWindow().setNavigationBarColor(Color.parseColor("#040914"));
        setContentView(buildUi());

        String initMode = getIntent() != null ? getIntent().getStringExtra(EXTRA_MODE) : null;
        if (initMode != null && !initMode.isEmpty()) setActiveMode(initMode);

        String initQuery = getIntent() != null ? getIntent().getStringExtra(EXTRA_QUERY) : null;
        if (initQuery != null && !initQuery.trim().isEmpty()) {
            etQuery.setText(initQuery.trim());
            runSearch(initQuery.trim());
        } else {
            renderHistory();
        }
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
        root.setPadding(dp(16), dp(14), dp(16), dp(14));

        // Top Bar
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        Button btnBack = smallBtn("←", "#132D4E", "#EAF6FF");
        btnBack.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(42), dp(38));
        blp.rightMargin = dp(10);
        top.addView(btnBack, blp);

        TextView title = new TextView(this);
        title.setText("JARVIS SEARCH ENGINE");
        title.setTextColor(Color.parseColor("#00E5FF"));
        title.setTextSize(17);
        title.setTypeface(null, Typeface.BOLD);
        title.setLetterSpacing(0.10f);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(title);

        Button btnRead = smallBtn("Speak", "#132D4E", "#00E676");
        btnRead.setOnClickListener(v -> {
            if (!lastSummary.isEmpty()) speak(lastSummary);
            else Toast.makeText(this, "Pehle kuch search karein.", Toast.LENGTH_SHORT).show();
        });
        top.addView(btnRead, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36)));
        root.addView(top);

        // Search input bar
        LinearLayout searchBar = new LinearLayout(this);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        etQuery = new EditText(this);
        etQuery.setHint("Kuch bhi search karo (Web, Wiki, News)...");
        etQuery.setHintTextColor(Color.parseColor("#4E6E8E"));
        etQuery.setTextColor(Color.parseColor("#EAF6FF"));
        etQuery.setTextSize(14);
        etQuery.setSingleLine(true);
        etQuery.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        etQuery.setBackground(box("#10203A", "#00E5FF", 12));
        etQuery.setPadding(dp(12), dp(10), dp(12), dp(10));
        etQuery.setOnEditorActionListener((v, a, e) -> {
            if (a == EditorInfo.IME_ACTION_SEARCH) {
                runSearch(etQuery.getText().toString().trim());
                return true;
            }
            return false;
        });
        searchBar.addView(etQuery, new LinearLayout.LayoutParams(0, dp(46), 1f));

        Button btnMic = smallBtn("Mic", "#132D4E", "#00E5FF");
        btnMic.setOnClickListener(v -> startVoiceSearch());
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(56), dp(46));
        mlp.leftMargin = dp(6);
        searchBar.addView(btnMic, mlp);

        Button btnGo = smallBtn("Go", "#00E5FF", "#040914");
        btnGo.setTypeface(null, Typeface.BOLD);
        btnGo.setOnClickListener(v -> runSearch(etQuery.getText().toString().trim()));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(54), dp(46));
        glp.leftMargin = dp(6);
        searchBar.addView(btnGo, glp);

        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sblp.topMargin = dp(12);
        root.addView(searchBar, sblp);

        // Mode Tabs
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < tabModes.length; i++) {
            final String mode = tabModes[i];
            TextView tv = new TextView(this);
            tv.setText(tabLabels[i]);
            tv.setTextSize(12.5f);
            tv.setTypeface(null, Typeface.BOLD);
            tv.setPadding(dp(16), dp(7), dp(16), dp(7));
            tv.setOnClickListener(v -> {
                setActiveMode(mode);
                String q = etQuery.getText().toString().trim();
                if (!q.isEmpty()) runSearch(q);
            });
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            tlp.rightMargin = dp(8);
            tabs.addView(tv, tlp);
            tabViews.add(tv);
        }
        hsv.addView(tabs);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(10);
        root.addView(hsv, hlp);
        updateTabStyles();

        tvStatus = new TextView(this);
        tvStatus.setText("Type ya Mic dabakar search karein");
        tvStatus.setTextColor(Color.parseColor("#7EA3C4"));
        tvStatus.setTextSize(12);
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        stlp.topMargin = dp(8);
        root.addView(tvStatus, stlp);

        // Results Scroll
        ScrollView sv = new ScrollView(this);
        llResults = new LinearLayout(this);
        llResults.setOrientation(LinearLayout.VERTICAL);
        sv.addView(llResults);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        rlp.topMargin = dp(8);
        root.addView(sv, rlp);

        // Bottom external engine bar
        LinearLayout engines = new LinearLayout(this);
        engines.setOrientation(LinearLayout.HORIZONTAL);
        String[][] eng = {
            {"Google", "https://www.google.com/search?q="},
            {"YouTube", "https://www.youtube.com/results?search_query="},
            {"Images", "https://www.google.com/search?tbm=isch&q="},
            {"Bing", "https://www.bing.com/search?q="}
        };
        for (String[] e : eng) {
            Button b = smallBtn(e[0], "#0F223D", "#7EA3C4");
            b.setOnClickListener(v -> {
                String q = etQuery.getText().toString().trim();
                if (q.isEmpty()) { Toast.makeText(this, "Pehle search term likhein.", Toast.LENGTH_SHORT).show(); return; }
                try { openUrl(e[1] + URLEncoder.encode(q, "UTF-8")); } catch (Exception ignored) {}
            });
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(0, dp(38), 1f);
            elp.rightMargin = dp(4);
            engines.addView(b, elp);
        }
        LinearLayout.LayoutParams eblp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        eblp.topMargin = dp(8);
        root.addView(engines, eblp);

        return root;
    }

    private void setActiveMode(String mode) {
        currentMode = mode.toUpperCase(Locale.ROOT);
        updateTabStyles();
    }

    private void updateTabStyles() {
        for (int i = 0; i < tabModes.length; i++) {
            boolean active = tabModes[i].equals(currentMode);
            TextView tv = tabViews.get(i);
            tv.setBackground(box(active ? "#00E5FF" : "#10203A", active ? "#00E5FF" : "#1E3A5F", 99));
            tv.setTextColor(Color.parseColor(active ? "#040914" : "#EAF6FF"));
        }
    }

    private Button smallBtn(String text, String bgHex, String fgHex) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.parseColor(fgHex));
        b.setTextSize(12);
        b.setBackground(box(bgHex, "#1E3A5F", 10));
        b.setPadding(dp(10), 0, dp(10), 0);
        return b;
    }

    private void runSearch(String query) {
        if (query.isEmpty()) { renderHistory(); return; }
        prefs.saveSearchQuery(query);
        tvStatus.setText("Searching '" + query + "' (" + currentMode + ")...");
        llResults.removeAllViews();

        bg.execute(() -> {
            SearchEngine.BundleResult res = SearchEngine.searchAll(query, currentMode);
            main.post(() -> renderResults(res));
        });
    }

    private void renderResults(SearchEngine.BundleResult res) {
        llResults.removeAllViews();
        lastSummary = res.topSummary;
        tvStatus.setText(res.items.size() + " results for \"" + res.query + "\"");

        if (!res.topSummary.isEmpty()) {
            LinearLayout hero = new LinearLayout(this);
            hero.setOrientation(LinearLayout.VERTICAL);
            hero.setBackground(box("#0C253E", "#00E5FF", 14));
            hero.setPadding(dp(14), dp(12), dp(14), dp(12));
            TextView lbl = new TextView(this);
            lbl.setText("INSTANT SUMMARY • TAP TO LISTEN");
            lbl.setTextColor(Color.parseColor("#00E5FF"));
            lbl.setTextSize(10);
            lbl.setTypeface(null, Typeface.BOLD);
            hero.addView(lbl);
            TextView body = new TextView(this);
            body.setText(res.topSummary);
            body.setTextColor(Color.parseColor("#EAF6FF"));
            body.setTextSize(13.5f);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            blp.topMargin = dp(4);
            hero.addView(body, blp);
            hero.setOnClickListener(v -> speak(res.topSummary));
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            hlp.bottomMargin = dp(10);
            llResults.addView(hero, hlp);
        }

        for (SearchEngine.SearchResult item : res.items) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(box("#10203A", "#1E3A5F", 12));
            card.setPadding(dp(13), dp(10), dp(13), dp(10));

            TextView meta = new TextView(this);
            meta.setText(item.category + " • " + item.source);
            meta.setTextSize(10);
            meta.setTypeface(null, Typeface.BOLD);
            meta.setTextColor("NEWS".equals(item.category) ? Color.parseColor("#FFD740")
                : "ANSWER".equals(item.category) ? Color.parseColor("#00E676")
                : Color.parseColor("#00E5FF"));
            card.addView(meta);

            TextView title = new TextView(this);
            title.setText(item.title);
            title.setTextColor(Color.parseColor("#EAF6FF"));
            title.setTextSize(14.5f);
            title.setTypeface(null, Typeface.BOLD);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = dp(2);
            card.addView(title, tlp);

            TextView snip = new TextView(this);
            snip.setText(item.snippet);
            snip.setTextColor(Color.parseColor("#9AB8D4"));
            snip.setTextSize(12.5f);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(3);
            card.addView(snip, slp);

            card.setOnClickListener(v -> openUrl(item.url));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            clp.bottomMargin = dp(8);
            llResults.addView(card, clp);
        }
    }

    private void renderHistory() {
        llResults.removeAllViews();
        JSONArray hist = prefs.getSearchHistory();
        if (hist.length() == 0) {
            TextView empty = new TextView(this);
            empty.setText("Try searching:\n• \"ISRO Chandrayaan\"\n• \"India cricket news\"\n• \"AI kya hota hai\"\n• \"Python tutorial\"");
            empty.setTextColor(Color.parseColor("#7EA3C4"));
            empty.setTextSize(13.5f);
            empty.setPadding(dp(12), dp(14), dp(12), dp(14));
            empty.setBackground(box("#10203A", "#1E3A5F", 12));
            llResults.addView(empty);
            return;
        }
        TextView hdr = new TextView(this);
        hdr.setText("RECENT SEARCHES");
        hdr.setTextColor(Color.parseColor("#00E5FF"));
        hdr.setTextSize(11);
        hdr.setTypeface(null, Typeface.BOLD);
        llResults.addView(hdr);

        for (int i = hist.length() - 1; i >= 0; i--) {
            String q = hist.optString(i, "");
            if (q.isEmpty()) continue;
            TextView row = new TextView(this);
            row.setText("🔎  " + q);
            row.setTextColor(Color.parseColor("#EAF6FF"));
            row.setTextSize(14);
            row.setPadding(dp(12), dp(11), dp(12), dp(11));
            row.setBackground(box("#10203A", "#1E3A5F", 10));
            row.setOnClickListener(v -> { etQuery.setText(q); runSearch(q); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(6);
            llResults.addView(row, lp);
        }
        Button clear = new Button(this);
        clear.setText("Clear Search History");
        clear.setAllCaps(false);
        clear.setBackgroundColor(Color.TRANSPARENT);
        clear.setTextColor(Color.parseColor("#FF1744"));
        clear.setOnClickListener(v -> { prefs.clearSearchHistory(); renderHistory(); });
        llResults.addView(clear);
    }

    private void startVoiceSearch() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC_PERM);
            return;
        }
        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            if (recognizer != null) try { recognizer.destroy(); } catch (Exception ignored) {}
            tvStatus.setText("Listening for search query...");
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle b) {}
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float r) {}
                @Override public void onBufferReceived(byte[] b) {}
                @Override public void onEndOfSpeech() { tvStatus.setText("Searching..."); }
                @Override public void onError(int e) { launchVoiceIntentFallback(); }
                @Override public void onResults(Bundle r) {
                    ArrayList<String> list = r != null ? r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) : null;
                    if (list != null && !list.isEmpty()) {
                        String q = list.get(0);
                        etQuery.setText(q);
                        runSearch(q);
                    }
                }
                @Override public void onPartialResults(Bundle p) {
                    ArrayList<String> list = p != null ? p.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) : null;
                    if (list != null && !list.isEmpty()) etQuery.setText(list.get(0));
                }
                @Override public void onEvent(int t, Bundle b) {}
            });
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, prefs.getLanguageCode());
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            recognizer.startListening(i);
        } else {
            launchVoiceIntentFallback();
        }
    }

    private void launchVoiceIntentFallback() {
        try {
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, prefs.getLanguageCode());
            i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Bolo kya search karna hai...");
            startActivityForResult(i, REQ_VOICE_INTENT);
        } catch (Exception e) {
            Toast.makeText(this, "Voice search is phone par available nahi hai.", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == REQ_VOICE_INTENT && res == RESULT_OK && data != null) {
            ArrayList<String> list = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (list != null && !list.isEmpty()) {
                etQuery.setText(list.get(0));
                runSearch(list.get(0));
            }
        }
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(this, "Link open nahi ho saka.", Toast.LENGTH_SHORT).show();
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
            ttsReady = true;
        }
    }

    private void speak(String s) {
        if (ttsReady && tts != null) tts.speak(s, TextToSpeech.QUEUE_FLUSH, null, "s_" + System.currentTimeMillis());
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (recognizer != null) try { recognizer.destroy(); } catch (Exception ignored) {}
        if (tts != null) tts.shutdown();
        bg.shutdownNow();
    }
}

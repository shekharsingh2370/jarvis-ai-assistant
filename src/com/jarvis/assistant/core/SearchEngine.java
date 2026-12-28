package com.jarvis.assistant.core;

import android.util.Xml;
import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/**
 * Zero-key multi-source live search engine for JARVIS:
 *  - DuckDuckGo Instant Answer API (instant summary + related topics)
 *  - Wikipedia Search API (Hindi + English)
 *  - Google News RSS Search (India Hindi/English headlines)
 *  - Direct engine URLs (Google, YouTube, Bing, Images, DuckDuckGo)
 */
public class SearchEngine {

    public static class SearchResult {
        public final String title;
        public final String snippet;
        public final String url;
        public final String source;
        public final String category; // "ANSWER" | "WIKI" | "NEWS" | "WEB"

        public SearchResult(String title, String snippet, String url, String source, String category) {
            this.title = title;
            this.snippet = snippet;
            this.url = url;
            this.source = source;
            this.category = category;
        }
    }

    public static class BundleResult {
        public final String query;
        public final String topSummary;
        public final List<SearchResult> items;

        public BundleResult(String query, String topSummary, List<SearchResult> items) {
            this.query = query;
            this.topSummary = topSummary;
            this.items = items;
        }
    }

    public static BundleResult searchAll(String rawQuery, String mode) {
        String q = rawQuery == null ? "" : rawQuery.trim();
        List<SearchResult> items = new ArrayList<>();
        String topSummary = "";
        if (q.isEmpty()) return new BundleResult("", "", items);

        String m = mode == null ? "ALL" : mode.toUpperCase();
        boolean isHindi = containsDevanagari(q);

        // 1. DuckDuckGo Instant Answer (for ALL or WEB)
        if ("ALL".equals(m) || "WEB".equals(m)) {
            SearchResult ddg = fetchDuckDuckGo(q, items);
            if (ddg != null) {
                items.add(0, ddg);
                topSummary = ddg.snippet;
            }
        }

        // 2. Wikipedia (HI + EN)
        if ("ALL".equals(m) || "WIKI".equals(m) || "WEB".equals(m)) {
            String primaryLang = isHindi ? "hi" : "en";
            String secondaryLang = isHindi ? "en" : "hi";
            List<SearchResult> wikiPrimary = fetchWikipedia(q, primaryLang, 4);
            items.addAll(wikiPrimary);
            if (wikiPrimary.size() < 2) {
                items.addAll(fetchWikipedia(q, secondaryLang, 2));
            }
            if (topSummary.isEmpty() && !items.isEmpty()) {
                topSummary = items.get(0).snippet;
            }
        }

        // 3. Google News RSS
        if ("ALL".equals(m) || "NEWS".equals(m)) {
            List<SearchResult> news = fetchNewsRss(q, isHindi ? "hi-IN" : "en-IN", "NEWS".equals(m) ? 8 : 4);
            items.addAll(news);
            if (topSummary.isEmpty() && !news.isEmpty()) {
                topSummary = "Latest news: " + news.get(0).title;
            }
        }

        // 4. Direct web engine shortcuts so user always gets usable links even offline/niche queries
        if ("ALL".equals(m) || "WEB".equals(m)) {
            try {
                String enc = URLEncoder.encode(q, "UTF-8");
                items.add(new SearchResult("Google Search: " + q, "Full Google web results kholne ke liye tap karein.", "https://www.google.com/search?q=" + enc, "Google", "WEB"));
                items.add(new SearchResult("YouTube Videos: " + q, "YouTube par videos aur tutorials dekhein.", "https://www.youtube.com/results?search_query=" + enc, "YouTube", "WEB"));
                items.add(new SearchResult("DuckDuckGo Web: " + q, "Privacy-first web results kholein.", "https://duckduckgo.com/?q=" + enc, "DuckDuckGo", "WEB"));
                items.add(new SearchResult("Google Images: " + q, "Is topic ki photos aur images dekhein.", "https://www.google.com/search?tbm=isch&q=" + enc, "Images", "WEB"));
            } catch (Exception ignored) {}
        }

        if (topSummary.isEmpty()) {
            topSummary = "Maine '" + q + "' ke liye " + items.size() + " search results aur links dhoondhe hain.";
        }
        return new BundleResult(q, topSummary, items);
    }

    private static SearchResult fetchDuckDuckGo(String q, List<SearchResult> relatedOut) {
        try {
            String enc = URLEncoder.encode(q, "UTF-8");
            String raw = httpGet("https://api.duckduckgo.com/?q=" + enc + "&format=json&no_html=1&skip_disambig=1");
            if (raw == null) return null;
            JSONObject obj = new JSONObject(raw);
            String abs = cleanHtml(obj.optString("AbstractText", "").trim());
            String absUrl = obj.optString("AbstractURL", "").trim();
            String heading = obj.optString("Heading", q).trim();
            String source = obj.optString("AbstractSource", "DuckDuckGo").trim();
            String directAns = cleanHtml(obj.optString("Answer", "").trim());

            JSONArray rel = obj.optJSONArray("RelatedTopics");
            if (rel != null) {
                int added = 0;
                for (int i = 0; i < rel.length() && added < 3; i++) {
                    JSONObject item = rel.optJSONObject(i);
                    if (item == null) continue;
                    String txt = cleanHtml(item.optString("Text", "").trim());
                    String u = item.optString("FirstURL", "").trim();
                    if (txt.length() > 12 && u.startsWith("http")) {
                        String title = txt.contains(" - ") ? txt.substring(0, txt.indexOf(" - ")) : (txt.length() > 48 ? txt.substring(0, 48) + "…" : txt);
                        relatedOut.add(new SearchResult(title, txt, u, "DuckDuckGo", "WEB"));
                        added++;
                    }
                }
            }

            if (!abs.isEmpty()) {
                return new SearchResult(heading.isEmpty() ? q : heading, abs, absUrl.isEmpty() ? "https://duckduckgo.com/?q=" + enc : absUrl, source, "ANSWER");
            }
            if (!directAns.isEmpty()) {
                return new SearchResult("Instant Answer", directAns, "https://duckduckgo.com/?q=" + enc, "DuckDuckGo", "ANSWER");
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static List<SearchResult> fetchWikipedia(String q, String lang, int limit) {
        List<SearchResult> out = new ArrayList<>();
        try {
            String enc = URLEncoder.encode(q, "UTF-8");
            String raw = httpGet("https://" + lang + ".wikipedia.org/w/api.php?action=query&list=search&srsearch=" + enc + "&srlimit=" + limit + "&format=json");
            if (raw == null) return out;
            JSONArray arr = new JSONObject(raw).getJSONObject("query").optJSONArray("search");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String title = o.optString("title", "").trim();
                String snippet = cleanHtml(o.optString("snippet", "").trim());
                if (!title.isEmpty()) {
                    String pageUrl = "https://" + lang + ".wikipedia.org/wiki/" + URLEncoder.encode(title.replace(" ", "_"), "UTF-8");
                    out.add(new SearchResult(title, snippet.isEmpty() ? "Wikipedia article kholein." : snippet, pageUrl, "Wikipedia (" + lang.toUpperCase() + ")", "WIKI"));
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static List<SearchResult> fetchNewsRss(String q, String hl, int limit) {
        List<SearchResult> out = new ArrayList<>();
        try {
            String enc = URLEncoder.encode(q, "UTF-8");
            String xml = httpGet("https://news.google.com/rss/search?q=" + enc + "&hl=" + hl + "&gl=IN&ceid=IN:" + (hl.startsWith("hi") ? "hi" : "en"));
            if (xml == null) return out;
            XmlPullParser p = Xml.newPullParser();
            p.setInput(new StringReader(xml));
            boolean inItem = false;
            String title = "", link = "", pubDate = "", source = "Google News";
            int ev = p.getEventType();
            while (ev != XmlPullParser.END_DOCUMENT && out.size() < limit) {
                if (ev == XmlPullParser.START_TAG) {
                    String tag = p.getName();
                    if ("item".equals(tag)) {
                        inItem = true; title = ""; link = ""; pubDate = ""; source = "Google News";
                    } else if (inItem) {
                        if ("title".equals(tag)) title = safeNextText(p);
                        else if ("link".equals(tag)) link = safeNextText(p);
                        else if ("pubDate".equals(tag)) pubDate = safeNextText(p);
                        else if ("source".equals(tag)) source = safeNextText(p);
                    }
                } else if (ev == XmlPullParser.END_TAG && "item".equals(p.getName()) && inItem) {
                    inItem = false;
                    if (!title.isEmpty() && link.startsWith("http")) {
                        String shortDate = pubDate.length() > 16 ? pubDate.substring(0, 16) : pubDate;
                        out.add(new SearchResult(cleanHtml(title), shortDate.isEmpty() ? source : (source + " • " + shortDate), link, source, "NEWS"));
                    }
                }
                ev = p.next();
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static String safeNextText(XmlPullParser p) {
        try { return p.nextText().trim(); } catch (Exception e) { return ""; }
    }

    private static String cleanHtml(String s) {
        if (s == null) return "";
        return s.replaceAll("<[^>]+>", "")
            .replace("&quot;", "\"")
            .replace("&amp;", "&")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replaceAll("\\s+", " ")
            .trim();
    }

    private static boolean containsDevanagari(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '\u0900' && c <= '\u097F') return true;
        }
        return false;
    }

    private static String httpGet(String urlStr) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setRequestProperty("User-Agent", "JarvisAndroidSearch/1.1");
            c.setConnectTimeout(6000);
            c.setReadTimeout(8000);
            if (c.getResponseCode() >= 200 && c.getResponseCode() < 300) {
                StringBuilder sb = new StringBuilder();
                try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"))) {
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line);
                }
                return sb.toString();
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.disconnect();
        }
        return null;
    }
}

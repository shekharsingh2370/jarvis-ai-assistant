package com.jarvis.assistant.service;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Path;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;

/**
 * AccessibilityService providing:
 *  - Global actions: Back, Home, Recents, Notifications, Quick Settings, Lock Screen, Screenshot
 *  - In-app actions inside ANY open app:
 *      * searchInCurrentApp(query) -> finds search icon/box, types query, submits Enter/Search
 *      * typeInFocusedBox(text)    -> types text into focused or editable input
 *      * clickByText(label)        -> clicks visible button/item matching spoken text
 *      * scrollScreen(down)        -> smooth gesture scroll up/down
 */
public class JarvisAccessibilityService extends AccessibilityService {
    public static volatile JarvisAccessibilityService instance = null;
    private static volatile String activePackage = "";
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event != null && event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            CharSequence pkg = event.getPackageName();
            if (pkg != null) activePackage = pkg.toString();
        }
    }

    @Override public void onInterrupt() {}
    @Override public void onDestroy() { super.onDestroy(); instance = null; }

    public static String getActivePackage() { return activePackage; }

    public boolean runAction(String name) {
        int a;
        switch (name) {
            case "back": a = GLOBAL_ACTION_BACK; break;
            case "home": a = GLOBAL_ACTION_HOME; break;
            case "recents": a = GLOBAL_ACTION_RECENTS; break;
            case "notifications": a = GLOBAL_ACTION_NOTIFICATIONS; break;
            case "quick_settings": a = GLOBAL_ACTION_QUICK_SETTINGS; break;
            case "lock": if (Build.VERSION.SDK_INT >= 28) a = GLOBAL_ACTION_LOCK_SCREEN; else return false; break;
            case "screenshot": if (Build.VERSION.SDK_INT >= 28) a = GLOBAL_ACTION_TAKE_SCREENSHOT; else return false; break;
            default: return false;
        }
        return performGlobalAction(a);
    }

    /**
     * Searches for [query] inside whichever app is currently open on screen.
     */
    public String searchInCurrentApp(String query) {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) return "Kya search karna hai, Boss?";
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "Current app ki screen read nahi ho paayi.";

        // 1) Try finding an already-visible search box or focused input
        AccessibilityNodeInfo target = findEditableSearchNode(root);
        if (target != null) {
            boolean typed = setTextOrPaste(target, q);
            if (typed) {
                submitNode(target);
                return "Is app me '" + q + "' search kar diya hai, Boss.";
            }
        }

        // 2) Try clicking a Search icon/button first, then fill the newly opened search box
        AccessibilityNodeInfo searchBtn = findSearchTrigger(root);
        if (searchBtn != null) {
            clickNodeOrParent(searchBtn);
            main.postDelayed(() -> {
                AccessibilityNodeInfo newRoot = getRootInActiveWindow();
                if (newRoot != null) {
                    AccessibilityNodeInfo box = findEditableSearchNode(newRoot);
                    if (box != null && setTextOrPaste(box, q)) {
                        submitNode(box);
                    }
                }
            }, 480);
            return "Search box kholkar '" + q + "' type aur search kar raha hoon, Boss.";
        }

        return "Is screen par search box nahi mila. Pehle search icon tap karein ya 'built-in search' bolein.";
    }

    /**
     * Types text into whichever input box currently has focus (or first editable box).
     */
    public String typeInFocusedBox(String text) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "Active screen read nahi ho saki.";
        AccessibilityNodeInfo target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (target == null || !target.isEditable()) target = findEditableSearchNode(root);
        if (target == null) return "Koi typing box open nahi mila.";
        boolean ok = setTextOrPaste(target, text);
        return ok ? "Type kar diya: '" + text + "'" : "Is box me text type nahi ho saka.";
    }

    /**
     * Clicks a visible button/tab/item matching spoken text.
     */
    public String clickByText(String label) {
        String target = label == null ? "" : label.trim().toLowerCase(Locale.ROOT);
        if (target.isEmpty()) return "Kis button par click karna hai?";
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "Current screen read nahi ho paayi.";

        Deque<AccessibilityNodeInfo> stack = new ArrayDeque<>();
        stack.push(root);
        AccessibilityNodeInfo bestPartial = null;

        while (!stack.isEmpty()) {
            AccessibilityNodeInfo node = stack.pop();
            if (node == null) continue;
            String txt = safeLower(node.getText());
            String desc = safeLower(node.getContentDescription());
            if (txt.equals(target) || desc.equals(target)) {
                if (clickNodeOrParent(node)) return "'" + label + "' par click kar diya, Boss.";
            } else if (bestPartial == null && (txt.contains(target) || desc.contains(target))) {
                bestPartial = node;
            }
            for (int i = 0; i < node.getChildCount(); i++) stack.push(node.getChild(i));
        }

        if (bestPartial != null && clickNodeOrParent(bestPartial)) {
            return "'" + label + "' open kar diya, Boss.";
        }
        return "'" + label + "' screen par nahi mila.";
    }

    /**
     * Performs a smooth swipe scroll up or down.
     */
    public boolean scrollScreen(boolean down) {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        float cx = dm.widthPixels * 0.5f;
        float startY = down ? dm.heightPixels * 0.76f : dm.heightPixels * 0.28f;
        float endY = down ? dm.heightPixels * 0.26f : dm.heightPixels * 0.78f;

        Path p = new Path();
        p.moveTo(cx, startY);
        p.lineTo(cx, endY);
        GestureDescription.Builder b = new GestureDescription.Builder();
        b.addStroke(new GestureDescription.StrokeDescription(p, 0, 260));
        return dispatchGesture(b.build(), null, null);
    }

    private AccessibilityNodeInfo findEditableSearchNode(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focused != null && focused.isEditable()) return focused;

        Deque<AccessibilityNodeInfo> stack = new ArrayDeque<>();
        stack.push(root);
        AccessibilityNodeInfo firstEditable = null;

        while (!stack.isEmpty()) {
            AccessibilityNodeInfo n = stack.pop();
            if (n == null) continue;
            if (n.isEditable()) {
                String id = safeLower(n.getViewIdResourceName());
                String desc = safeLower(n.getContentDescription());
                String hint = Build.VERSION.SDK_INT >= 26 ? safeLower(n.getHintText()) : "";
                String txt = safeLower(n.getText());
                String combined = id + " " + desc + " " + hint + " " + txt;
                if (combined.contains("search") || combined.contains("query") || combined.contains("find")
                    || combined.contains("url") || combined.contains("address") || combined.contains("खोज")
                    || combined.contains("type") || combined.contains("message")) {
                    return n;
                }
                if (firstEditable == null) firstEditable = n;
            }
            for (int i = 0; i < n.getChildCount(); i++) stack.push(n.getChild(i));
        }
        return firstEditable;
    }

    private AccessibilityNodeInfo findSearchTrigger(AccessibilityNodeInfo root) {
        Deque<AccessibilityNodeInfo> stack = new ArrayDeque<>();
        stack.push(root);
        while (!stack.isEmpty()) {
            AccessibilityNodeInfo n = stack.pop();
            if (n == null) continue;
            String id = safeLower(n.getViewIdResourceName());
            String desc = safeLower(n.getContentDescription());
            String txt = safeLower(n.getText());
            String combined = id + " " + desc + " " + txt;
            boolean looksLikeSearch = combined.contains("search") || combined.contains("find")
                || combined.contains("खोज") || combined.contains("magnif") || combined.contains("url_bar");
            if (looksLikeSearch && (n.isClickable() || n.getParent() != null)) {
                return n;
            }
            for (int i = 0; i < n.getChildCount(); i++) stack.push(n.getChild(i));
        }
        return null;
    }

    private boolean setTextOrPaste(AccessibilityNodeInfo node, String text) {
        node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS);

        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            return true;
        }
        // Fallback via Clipboard paste
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("jarvis_input", text));
                return node.performAction(AccessibilityNodeInfo.ACTION_PASTE);
            }
        } catch (Exception ignored) {}
        return false;
    }

    private void submitNode(AccessibilityNodeInfo node) {
        main.postDelayed(() -> {
            if (Build.VERSION.SDK_INT >= 30) {
                node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId());
            }
            // Fallback: click a visible Search/Go/Send button if present
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null) {
                Deque<AccessibilityNodeInfo> stack = new ArrayDeque<>();
                stack.push(root);
                while (!stack.isEmpty()) {
                    AccessibilityNodeInfo n = stack.pop();
                    if (n == null) continue;
                    String desc = safeLower(n.getContentDescription());
                    String txt = safeLower(n.getText());
                    if ((desc.equals("search") || desc.equals("send") || desc.equals("go")
                        || txt.equals("search") || txt.equals("go") || txt.equals("send")) && n.isClickable()) {
                        n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                        break;
                    }
                    for (int i = 0; i < n.getChildCount(); i++) stack.push(n.getChild(i));
                }
            }
        }, 180);
    }

    private boolean clickNodeOrParent(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo cur = node;
        int depth = 0;
        while (cur != null && depth < 5) {
            if (cur.isClickable()) {
                return cur.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            }
            cur = cur.getParent();
            depth++;
        }
        return false;
    }

    private String safeLower(CharSequence cs) {
        return cs == null ? "" : cs.toString().toLowerCase(Locale.ROOT).trim();
    }
}

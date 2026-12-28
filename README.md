# J.A.R.V.I.S — Personal Voice-Locked Android AI Assistant

A lightweight, native Android AI assistant (**Hindi, Hinglish & English**) that works in the **background over other apps**, **searches inside the currently open app**, and runs **safe hands-free actions even when the phone is locked** — built with pure Android SDK tools (zero third-party runtime dependencies).

## Direct Download (Android APK — v1.2.0)

**[Download Jarvis-AI-Assistant.apk (v1.2.0 • 77 KB • Signed v2/v3)](https://github.com/shekharsingh2370/jarvis-ai-assistant/raw/main/releases/Jarvis-AI-Assistant.apk)**

*(If upgrading from `v1.0.0` or `v1.1.0`, uninstall the old version once — starting with `v1.2.0`, builds use a persistent signing keystore so future updates install directly on top!)*

## What's New in v1.2.0
- **Always-On Background Voice Service (`JarvisForegroundService`):** Runs a real `SpeechRecognizer` loop inside a foreground microphone service with `PARTIAL_WAKE_LOCK` + notification quick buttons (**Listen / Pause / Resume / Stop**) + automatic **Boot Restart** (`BootReceiver`). Hands off the mic cleanly whenever `MainActivity` is open.
- **Floating Arc Reactor Bubble (Over Other Apps):** Optional draggable cyan overlay bubble (`SYSTEM_ALERT_WINDOW`) that stays on top of YouTube, WhatsApp, Chrome, Instagram, etc. Single-tap to speak immediately without leaving your current app!
- **Search & Control Inside ANY Open App (`JarvisAccessibilityService`):**
  - *"Isme Arijit Singh search karo"* / *"In this app search Python"* → opens the search icon if needed, fills the search box (`ACTION_SET_TEXT` + Clipboard fallback), and submits automatically!
  - *"Type hello dost"* / *"Likho ... "* → types into whichever input box is focused.
  - *"Click Subscribe"* / *"Send dabao"* → taps visible buttons/items matching your voice.
  - *"Neeche scroll karo"* / *"Upar scroll karo"* → smooth swipe gesture scrolling.
- **Lock-Screen Support:** `showWhenLocked` + `turnScreenOn` + wake-screen command (*"Jarvis wake up"*). Safe actions (**Time, Date, Battery, Weather, News, Search summary, Q&A, Math, Jokes, Torch ON/OFF, Volume, Alarms, Timers**) run immediately & speak aloud while locked. App-opening/in-app actions cleanly prompt Android's unlock screen (`KeyguardManager.requestDismissKeyguard`).
- **Battery Keep-Alive:** Added *Disable Battery Optimization (Unrestricted)* button in Settings so Android doesn't kill the background service.
- **Persistent Signing Keystore:** `build.sh` stores the keystore in `~/.android/jarvis-debug.keystore` outside `build/` so future updates install smoothly in place.

## Setup For Full Background + In-App + Lock-Screen Mode
1. Download & install `Jarvis-AI-Assistant.apk` (Android 8.0+).
2. Open **JARVIS** → allow **Mic**, **Contacts**, **Call**, **Camera**, and **Notifications** permissions.
3. Open **Settings** and enable:
   - **Background Voice Mode**
   - **Floating Bubble Over Other Apps** → tap **Allow Floating Bubble**
   - **Work While Phone Is Locked**
   - Tap **Enable Accessibility** → turn **JARVIS** ON (required for in-app search/type/click/scroll & lock/screenshot)
   - Tap **Disable Battery Optimization** → allow Unrestricted so OEM skins don't stop background listening
4. Tap **Voice Lock** to record 3 samples of your voice!

## Honest Android OS Notes
- On aggressive OEM skins (MIUI / Oppo / Vivo / OneUI), long screen-off periods may still throttle background `SpeechRecognizer` even with Wake Lock & Unrestricted battery.
- Some apps (banking apps, DRM players, custom WebViews) block Accessibility text injection; JARVIS falls back to Clipboard paste or built-in Search Engine.
- Android does not allow third-party apps to silently bypass a secure PIN/fingerprint lock screen, so app-opening commands trigger your device unlock prompt.

## Build from Source
```bash
bash build.sh
```
Requires Android SDK (`platforms/android-35`, `build-tools/35.0.0`), JDK 17+, `keytool`, and `zip`.

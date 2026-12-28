# J.A.R.V.I.S — Personal Voice-Locked Android AI Assistant

A lightweight, native Android AI assistant (**Hindi, Hinglish & English**) with **Hands-Free Voice Command Mode**, **built-in multi-source Search Engine**, **on-device Voice Lock**, real phone control, and live Q&A — built with pure Android SDK tools (zero third-party runtime dependencies).

## Direct Download (Android APK — v1.1.0)

**[Download Jarvis-AI-Assistant.apk (v1.1.0 • 69 KB • Signed v2/v3)](https://github.com/shekharsingh2370/jarvis-ai-assistant/raw/main/releases/Jarvis-AI-Assistant.apk)**

*(If upgrading from `v1.0.0`, uninstall the old version once before installing `v1.1.0`.)*

### Install on Android
1. Tap the download link above on your Android phone (Android 8.0+).
2. Open `Jarvis-AI-Assistant.apk` → allow **Install unknown apps** if prompted → **Install**.
3. Open **JARVIS**, tap **Voice Lock** to record 3 voice samples, then tap **Voice Command Mode: ON** to speak hands-free!
4. *(Optional)* Open **Settings** to enable **Wake Word ("Jarvis ...")**, **Accessibility** (Back / Home / Lock / Screenshot), and **Modify system settings** (Brightness).

## What's New in v1.1.0
- **Hands-Free Voice Command Mode:** Continuous auto-listening toggle pill right on the main screen. Waits for JARVIS's spoken reply (`UtteranceProgressListener`) before re-opening the mic, handles transient `SpeechRecognizer` errors with smooth retry backoff, and falls back to `RecognizerIntent` on phones without a default recognition service.
- **Optional Wake Word Mode:** Toggle *"Require Wake Word ('Jarvis <command>')"* in Settings. Say *"voice mode off"* or *"chup ho jao"* to turn hands-free mode off.
- **Built-in Multi-Source Search Engine (`SearchActivity`):** Dedicated Search screen with **All / Wiki / News / Web** tabs using **DuckDuckGo Instant Answer**, **Wikipedia (HI/EN)**, **Google News RSS (India)**, and one-tap **Google / YouTube / Images / Bing** links — plus voice search mic, read-aloud TTS, and recent search history.
- **Smoother Voice Lock:** Added `AudioSource.MIC` fallback if `VOICE_RECOGNITION` fails on OEM devices, plus a friendlier default threshold (`70%`) and `60s` unlock session window.

## Features
- **On-Device Voice Lock:** 16kHz PCM audio → 13 MFCCs + Zero-Crossing Rate + Spectral Centroid + Pitch (F0) cosine matching (`VoiceBiometrics.java`).
- **Phone Control:** Launch any installed app, real Flashlight ON/OFF, Volume, Brightness, Calls by contact/number, WhatsApp & SMS compose, Alarms, Timers, YouTube/Maps, Wi-Fi/Bluetooth/Airplane panels, Battery readout, and Accessibility navigation.
- **Q&A Brain:** Built-in Hinglish/Hindi/English answers (math, time, date, jokes, quotes), live **Open-Meteo Weather**, **Wikipedia (HI/EN)**, **DuckDuckGo**, **Google News**, plus an optional on-device **Gemini API Key** slot in Settings.

## Build from Source
```bash
bash build.sh
```
Requires Android SDK (`platforms/android-35`, `build-tools/35.0.0`), JDK 17+, `keytool`, and `zip`.

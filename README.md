# J.A.R.V.I.S — Personal Voice-Locked Android AI Assistant

A lightweight, native Android AI assistant (**Hindi, Hinglish & English**) with **on-device Voice Lock**, real phone control, and live Q&A — built with pure Android SDK tools (zero third-party runtime dependencies).

## Install on Android (APK)
1. Download `Jarvis-AI-Assistant.apk` from the **Releases** page.
2. Tap the APK → allow **Install unknown apps** if prompted → **Install**.
3. Open **JARVIS**, tap **Voice Lock**, record 3 voice samples, and allow Mic / Camera / Contacts / Call permissions.
4. *(Optional)* Open **Settings** to enable **Accessibility** (Back / Home / Lock / Screenshot) and **Modify system settings** (Brightness control).

## Features
- **On-Device Voice Lock:** 16kHz PCM audio → 13 MFCCs + Zero-Crossing Rate + Spectral Centroid + Pitch (F0) cosine matching (`VoiceBiometrics.java`). Configurable strictness (55%–92%) and unlock window.
- **Phone Control:** Launch any installed app, real Flashlight ON/OFF, Volume, Brightness, Calls by contact/number, WhatsApp & SMS compose, Alarms, Timers, YouTube/Google Search, Maps directions, Wi-Fi/Bluetooth/Airplane settings panels, Battery readout, and Accessibility navigation.
- **Q&A Brain:** Built-in Hinglish/Hindi/English answers (math, time, date, jokes, quotes), live **Open-Meteo Weather**, **Wikipedia (HI/EN)**, **DuckDuckGo**, plus an optional on-device **Gemini API Key** slot in Settings.

## Build from Source
```bash
bash build.sh
```
Requires Android SDK (`platforms/android-35`, `build-tools/35.0.0`), JDK 17+, `keytool`, and `zip`.

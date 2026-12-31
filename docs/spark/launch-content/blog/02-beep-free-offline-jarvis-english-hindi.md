---
title: "How We Built a Beep-Free Offline Jarvis for English, Hindi & Hinglish"
slug: "beep-free-offline-jarvis-english-hindi"
date: "2027-01-02"
author: "Shivam Gupta (@Shivam_gupta0310)"
primary_keyword: "offline voice assistant Android Hindi"
meta_description: "Stop living with Android SpeechRecognizer beeps. Learn how Spark's Jarvis runs 100% offline Whisper STT and Piper EN+HI neural TTS over raw 16 kHz AudioRecord with zero OS beeps."
tags: ["Jarvis", "Offline AI", "Whisper", "Piper TTS", "Hindi", "Hinglish", "Android"]
---

# How We Built a Beep-Free Offline Jarvis for English, Hindi & Hinglish

If you have ever built or used a hands-free voice assistant on Android, you already know the single most irritating sound in mobile software: the **start/stop beep** from the phone's built-in speech recognizer.

Every time a sentence ends and the recognizer restarts, the phone chimes. On top of that, your audio leaves your device, depends on Google/OEM voice services, and falls apart in poor network areas — like a train commute or a quiet late-night coding session.

With **Spark v1.4+ / v1.5.0**, we replaced that dependency completely. **Jarvis now has its own STT, TTS, and wake-phrase engine.**

---

## Why Android's Built-In Recognizer Beeps
Android's `SpeechRecognizer` API triggers service-level audio cues owned by the OEM or Google app. Apps cannot reliably mute those cues across Samsung, Xiaomi, Pixel, OnePlus, and Vivo devices without ugly volume hacks that break user media playback.

## Spark's Zero-Beep Architecture
Instead of calling `SpeechRecognizer` or `TextToSpeech` by default, Jarvis runs directly on low-level Android audio APIs:

1. **Continuous raw `AudioRecord` (16 kHz, mono, 16-bit PCM)** — never stops/restarts an OEM speech service, so **zero beeps ever play**.
2. **Adaptive noise-floor VAD (Voice Activity Detection)** — tracks ambient noise dynamically instead of using a fragile fixed threshold.
3. **500 ms pre-roll ring buffer** — captures the audio *just before* speech starts, so saying *"Hey Jarvis"* never clips the first syllable.
4. **Silence-bounded wake & dictation decoding** — Whisper only runs when actual speech is detected, keeping quiet rooms idle.

## Offline EN + HI (Hinglish) Voice Packs
All offline models are downloaded on demand straight into private app storage (not bloated into the APK):

- **Speech-to-Text (`sherpa-onnx` Whisper multilingual):**
  - **Whisper Tiny (EN + HI):** ~111 MB — fast command decoding and wake phrases.
  - **Whisper Base (EN + HI):** ~198 MB — higher accuracy for English, Hindi, and Hinglish code-switching.
- **Text-to-Speech (`sherpa-onnx` Piper int8 neural voices, ~20 MB each, SHA-256 pinned):**
  - **English:** *Amy*, *Lessac*
  - **Hindi:** *Priyamvada*, *Rohan*, *Pratham*
- **Auto-switching for Hinglish:** When a reply contains Devanagari script, Jarvis automatically switches to your selected Hindi voice — and back to your English voice for English text.
- **Direct `AudioTrack` playback:** No temp audio files and real-time waveform amplitude driving the Jarvis orb.

## Prefer Cloud or a Local PC Server?
Jarvis is **hybrid**:
- One-tap presets for **Groq Whisper (`whisper-large-v3-turbo`)**, **OpenAI Whisper (`whisper-1`)**, or a **local server (`http://127.0.0.1:8000/v1`)**.
- API keys are encrypted with **Android Keystore AES-256-GCM** bound to the server origin, with HTTPS enforced everywhere except loopback.
- Mobile `SpeechRecognizer` and `TextToSpeech` fallbacks are **OFF by default** — available only if you explicitly opt in.

## Try Beep-Free Jarvis Today
1. Download Spark free at [https://shivstore.vercel.app/spark](https://shivstore.vercel.app/spark).
2. Open `Settings → Jarvis → Listening → Speech recognition` and download **Whisper Tiny (EN + HI)**.
3. Open `Settings → Jarvis → Voice output → Voice engine` and download an English + Hindi Piper voice.
4. Turn on **Wake phrase** + **Hands-free mode** and say *"Hey Jarvis"* — in complete silence.

**Previous:** [Spark v1.5.0 Launch Announcement](./01-spark-v1-5-launch-announcement.md) · **Next:** [Spark Hub MCP: Letting Your AI Agents Talk Across Devices](./03-spark-hub-mcp-agent-to-agent-sync.md)

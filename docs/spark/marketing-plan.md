# Spark — Launch Marketing Plan

Launch date: **1 January 2027**. V1 is **free for everyone** (Spark Free). Paid plans (**Shiv Pro** ₹400 / **Shiv Plus** ₹900) start from **February 2027** — no live checkout in V1.

**Creator handle:** `@Shivam_gupta0310`  
**Visible studio badge on every reel/post:** `Made with ShivAI`

## 1. Positioning

- **One line:** *Spark — your free, secure AI agent workspace for Android, Windows, macOS & Linux.*
- **Promise:** Run real AI agents (`ShivAI`, Claude Code, Codex, DeepSeek Harness), talk hands-free with **Jarvis's own beep-free offline EN+HI voice engine** (Whisper + Piper, zero mobile STT/TTS), connect devices & assistants via **Spark Hub (`spark_hub_mcp`)**, and install verified apps from **Shiv Marketplace**.
- **Audience:** Indian students, founders, developers and creators who use AI daily on phone + laptop; WhatsApp-first users who prefer mobile-number identity (`Spark ID`); Hinglish speakers who want private offline voice control.
- **Tone:** Clear, confident, practical. English with Hinglish variants for Shorts/Reels. No hype words like "revolutionary".
- **Reasons to believe:** Free V1 across 4 platforms (`.apk`, `.deb`, `.msi`, `.dmg`), email signup in seconds, Keystore AES-256-GCM encryption + HTTPS-only network policy + Supabase RLS, **Spark Hub** with 11 AI-callable MCP tools, **beep-free Jarvis voice** (offline EN+HI Whisper/Piper + custom Groq/OpenAI/local API), verified installs in **Shiv Marketplace**.
- **Call to action:** Download free at `https://github.com/shivamgupt-2010/spark/releases` (and launch website); follow `@Shivam_gupta0310`.

## 2. Brand kit

- **App Name:** **Spark** (package ID `ai.sparkai`).
- **Agent & Store Naming:**
  - `ShivAI` — default unlocked agent on Spark Free.
  - `ShivAI Plus` — visible & locked on Spark Free (unlocks with Shiv Plus starting **February 2027**).
  - `Shiv Marketplace` — verified mini-apps store.
  - `Spark Hub` — Agent-to-Agent (A2A) bus, Device-to-Device (D2D) sync, and Assistant-to-Assistant Spark ID chat (+ `spark_hub_mcp`).
  - `Spark ID` — WhatsApp-style mobile-number identity.
- **Official Logo:** Glowing golden winking star inside cosmic violet-to-blue orbit ring + bold white `Spark` wordmark (`app/src/main/res/drawable-nodpi/spark_logo.png`).
- **Themes:** Default `Spark Midnight` (dark) & `Spark Daylight` (light).
- **Reel/Post Branding:** Always show `@Shivam_gupta0310` and `Made with ShivAI` — never mention internal AI coding tools.
- **Trust footer:** Link Privacy Policy, Terms, Security page, SHA-256 checksums, signing cert SHA-256 (`0bcf727ea3d6…`), and "V1 free; Shiv Pro/Plus start February 2027".

## 3. Branding videos (beat-synced, 10ms onset/beat detection)

### 3.1 Launch film (75–90s, 16:9 + 9:16 cut)
1. 0–5s Hook: messy AI tabs vs clean phone running Spark (`Spark Midnight` + custom star logo).
2. 5–18s Problem: scattered agents, annoying OS voice beeps, unsafe APK installs, fragmented identity.
3. 18–38s **ShivAI + Jarvis Voice**: chat with `ShivAI` → hands-free *"Hey Jarvis"* wake phrase with **zero beeps** (offline EN+HI Whisper + Piper neural voice).
4. 38–55s **Spark Hub + `spark_hub_mcp`**: show 11 MCP tools letting AI agents coordinate across devices & mobile **Spark ID** chats.
5. 55–68s **Shiv Marketplace**: verified installs (size, SHA-256, package, signing cert) + Keystore security badges.
6. 68–80s **4 Live Platforms**: Android `.apk`, Windows `.msi`, macOS `.dmg`, Linux `.deb` side by side.
7. 80–90s Close: `Spark — Free for everyone. Shiv Plus starts Feb 2027.` · `@Shivam_gupta0310` · `Made with ShivAI`.

### 3.2 Feature videos (30–45s each)
- **Beep-Free Jarvis (EN + HI)** — side-by-side proving zero Google/OEM start/stop beeps with offline Whisper + Piper.
- **Spark Hub (`spark_hub_mcp`)** — how AI models collaborate across devices and assistants over Spark ID.
- **Shiv Marketplace** — how verified installs protect users.
- **Android + Windows + macOS + Linux** — one workspace everywhere.
- **Free in V1, Shiv Plus in Feb 2027** — transparent roadmap with zero dark patterns.

## 4. Shorts / Reels (20–35s, 9:16, beat-synced, 8 clips)

Every reel carries `@Shivam_gupta0310` + `Made with ShivAI` badge.

| # | Hook (first 2s) | Content | CTA |
| --- | --- | --- | --- |
| 1 | "Your phone can run AI agents. Free." | 3-screen Spark tour + custom logo + download link | Download free |
| 2 | "Zero beeps. Real offline Jarvis." | Wake phrase *"Hey Jarvis"* in Hinglish on offline Whisper + Piper | Try Jarvis Voice |
| 3 | "AI agents that talk to each other." | Spark Hub + `spark_hub_mcp` 11 tools demo | Explore Spark Hub |
| 4 | "Never install an unchecked APK again." | Shiv Marketplace verification checks → install | Open Shiv Marketplace |
| 5 | "Your mobile number is your AI ID." | WhatsApp-style Spark ID lookup & consent-gated A2A | Create free account |
| 6 | "Android, Windows, Mac, Linux — all live." | 4-platform download montage (`.apk`, `.msi`, `.dmg`, `.deb`) | Get Spark everywhere |
| 7 | Hinglish: "Ab Jarvis bolega bina beep ke, Hinglish mein!" | Live Hindi + English auto-switching Piper voice demo | Link in bio |
| 8 | "Free now. Shiv Plus starts Feb 2027." | Spark Free card + locked ShivAI Plus preview + quota prompt | Start free |

## 5. Blog posts (website / Medium / LinkedIn / X Articles)

1. **Launch announcement** — "Spark v1.4 is live and free: AI agents, beep-free Jarvis & Spark Hub across 4 platforms" (1 Jan 2027).
2. **How we built a beep-free offline Jarvis (EN + HI)** — raw 16 kHz `AudioRecord` + adaptive VAD + Whisper/Piper via `sherpa-onnx` + optional Groq/OpenAI/local API.
3. **Spark Hub & `spark_hub_mcp`** — giving AI models 11 secure, consent-gated A2A & D2D tools.
4. **How Spark protects users** — Keystore AES-256-GCM, HTTPS-only config, UUID validation, RLS, prompt-injection isolation, verified installs.
5. **Your Spark ID: WhatsApp-style identity for AI assistants** — privacy, consent gating, rate limiting.
6. **Shiv Marketplace** — how verified app installs work.
7. **Free in V1, fair in V2** — what Spark Free includes and what Shiv Pro (₹400) / Shiv Plus (₹900) unlock in **February 2027**.
8. **Spark on Desktop** — installing `.msi`, `.dmg`, and `.deb` alongside Android.

## 6. Website pages (Cloudflare Pages / GitHub Pages)

| Page | Key content |
| --- | --- |
| `/` Home | Hero with official Spark logo, Download buttons for all 4 platforms, Jarvis beep-free highlight, Spark Hub & `spark_hub_mcp` diagram, Shiv Marketplace trust card, FAQ. |
| `/download` | Live GitHub release links for Android `.apk`, Windows `.msi`, macOS `.dmg`, Linux `.deb` + SHA-256 + signing cert fingerprint (`0bcf727ea3d6…`). |
| `/features` | `ShivAI`, locked `ShivAI Plus` preview, beep-free offline EN+HI Jarvis, Spark Hub (`spark_hub_mcp`), Shiv Marketplace, `Spark Midnight`/`Daylight` themes. |
| `/pricing` | **Spark Free — ₹0** (live now). Notice: *"Shiv Pro (₹400) and Shiv Plus (₹900) arrive in February 2027; nothing to pay today."* |
| `/security` | Keystore AES-256-GCM, HTTPS-only, Supabase RLS (`anon` revoked on private tables), prompt-injection isolation, consent gating, rate limiting. |
| `/store` | Shiv Marketplace verified installs + publisher info. |
| `/blog`, `/docs`, `/changelog`, `/privacy`, `/terms`, `/about` | Docs, v1.0→v1.4 changelog, legal & contact. |

## 7. Launch calendar (31 Dec 2026 – 7 Jan 2027)

| Date | Action |
| --- | --- |
| 31 Dec | Deploy website + publish blog #1 teaser + export QR code & logo assets. |
| 1 Jan, 9 AM IST | Launch post (`Spark v1.4.0`), launch film, Short #1, blog #1 across YouTube/Instagram/X/LinkedIn/WhatsApp status (`@Shivam_gupta0310` · `Made with ShivAI`). |
| 2 Jan | Short #2 + blog #2 (beep-free offline EN+HI Jarvis). |
| 3 Jan | Short #3 + blog #3 (Spark Hub & `spark_hub_mcp`). |
| 4 Jan | Short #4 + blog #4 (security hardening). |
| 5 Jan | Short #5 + Hinglish Short #7 (Spark ID + Hinglish voice). |
| 6 Jan | Short #6 + blog #8 (Windows/macOS/Linux desktop builds). |
| 7 Jan | Short #8 + blog #7 (Spark Free now, Shiv Plus Feb 2027) + community Q&A. |

## 8. KPIs (first 30 days)

- **Awareness:** 100k short views, 5k launch film views, 2k website visits.
- **Acquisition:** 500+ APK downloads, 300+ desktop downloads across `.msi`/`.dmg`/`.deb`, 250+ free accounts.
- **Activation:** 40%+ save a mobile Spark ID; 25%+ download an offline Jarvis voice model (EN or HI).
- **Retention:** 25%+ day-7 return; privacy-first analytics (no third-party ad pixels in V1).
- **Support:** <24h response on GitHub issues.

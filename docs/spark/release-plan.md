# Spark — Release Plan (V1, target 1 January 2027)

## 1. What V1 is

Spark is the public, Shiv-branded workspace app (Android + desktop) built on the AntiGem codebase.

V1 product decisions (locked):

| Area | V1 decision |
| --- | --- |
| Accounts | Email + password through **Supabase Auth** (method A). Email auto-confirm is ON for V1 (users get a session immediately, no SMTP dependency); add custom SMTP + confirmation when email volume grows. |
| Spark ID | Raw mobile number stored on the user's profile (`profiles.phone`, digits, 7–15 chars), WhatsApp style. Used for friend lookup via RPC `find_profile_by_phone`. |
| Plans | **Spark Free only** — free for everyone. `shiv_pro` (₹400/month) and `shiv_plus` (₹900/month) exist in `plans` as `available = false` and are hidden in the app. Billing opens in the **V2 upgrade in February 2027**. |
| App Store | Verified APK catalog in Supabase (`apps`), installed after size + SHA-256 + package name + signing certificate verification, then Android's own install confirmation. |
| Backend | Supabase directly (Auth, Postgres, Row Level Security, Realtime ready). The Hono/Razorpay server in `spark-marketplace/` stays dormant for V2. |
| Themes / UI | Existing themes preserved. Spark App Store screen redesigned with Material 3 theme colours, account card, plan card and catalog cards. |
| Updates | In-app self-update feed is configurable per build (`shivUpdateFeedUrl`). Empty = self-update checks off, so V1 never offers upstream AntiGem APKs. Enable once the Shiv GitHub releases feed exists. |
| Desktop | Desktop v1 ships from `desktop/` (Compose Desktop). Scope below. |

Explicitly deferred to V2 (Feb 2027): Shiv Pro / Shiv Plus billing, Razorpay checkout, paid-plan entitlements, Hono API
deployment, APK upload console, admin web console. Deferred features (design only, not in V1 build): agent-to-agent
messaging, device-to-device permanent sync, assistant-to-assistant cross-user chat on top of the mobile-number Spark ID.
The `profiles.phone` column and `find_profile_by_phone()` RPC are the foundation for those features.

## 2. Production project + secrets

Supabase project: `qvyjzulvwslibxrpvqjw` (Tokyo, Nano/free tier)
URL: `https://qvyjzulvwslibxrpvqjw.supabase.co`
Publishable key (safe in the APK): `<SPARK_SUPABASE_ANON_KEY>`

Secrets are **never committed**. They live outside the repo in `~/.shiv-secrets/` (chmod 600):

| File | Contents |
| --- | --- |
| `supabase.env` | Project URL, publishable key, DB password, project ref |
| `supabase_db_password.txt` | Postgres password |
| `admin-credentials.txt` | Owner admin login (email + generated password) for the Supabase dashboard / store admin |
| `release-keystore.txt` | Keystore path, alias, strong generated passwords |
| `shiv-release.jks` | Production Android signing keystore (RSA 2048, alias `shiv`, valid 10,000 days) |

Back up `~/.shiv-secrets/` (keystore + credentials) to a password manager or encrypted drive **now**. Losing the
keystore means future APKs cannot update installed V1 builds.

### Supabase configuration (already applied)

- Schema + RLS: `spark-marketplace/supabase/schema.sql` (applied to project). Tables: `profiles`, `apps`, `plans`,
  `subscriptions`, `payment_events`, `admin_audit`.
- Auth: email provider enabled, **Confirm email OFF / auto-confirm ON** (so sign-up returns a session immediately without email delivery), signups on, anonymous off.
- Admin role: `auth.users.raw_app_meta_data.role = 'admin'` for the owner account (`shivamgupta.20ten@gmail.com`).
  RLS admin checks read only `auth.jwt() -> 'app_metadata' ->> 'role'`, never user metadata.
- RLS summary:
  - `profiles`: owner-only select/insert/update; admin can read/delete. Phone number is NOT publicly readable; lookup is
    through the `find_profile_by_phone()` security-definer RPC for signed-in users.
  - `apps`: `published = true` readable by anon + authenticated; writes admin-only.
  - `plans`: `available = true` readable by anon + authenticated; V1 exposes `free` only.
  - `subscriptions`: user reads own rows; `payment_events` and `admin_audit`: admin only; no client writes.

### Operating the store (V1)

Apps are inserted by the admin (SQL editor or service-role script) with:
`package_name, name, description, version_name, version_code, download_url (https), sha256, signing_certificate_sha256,
size_bytes, minimum_sdk, icon_url, changelog, published = true`.
The release pipeline (script included in this repo) computes the SHA-256 and signing-certificate SHA-256 of each APK and
upserts the row.

## 3. Android build + signing

Environment: Termux `adev` (Ubuntu proot container with Java 21 + Android SDK). Sources are synced to
`~/AndroidProjects/spark` because Gradle cannot run on `/storage/emulated/0`.

```bash
# 1. Sync source (excluding build dirs and node_modules)
cd /storage/emulated/0/antigem
tar --exclude=.git --exclude=./build --exclude=./app/build --exclude=./spark-marketplace/node_modules \
    --exclude=./.references --exclude=./spark-marketplace/dist -cf - . \
  | (cd ~/AndroidProjects/spark && tar -xf -)

# 2. Read signing secrets into env (never commit, never echo)
set -a; source ~/.shiv-secrets/release-keystore.txt; set +a

# 3. Build signed release APK (arm64)
cd ~/AndroidProjects/spark
adev ./gradlew :app:assembleRelease --console=plain \
  -PshivReleaseStoreFile="$SPARK_RELEASE_STORE_FILE" \
  -PshivReleaseStorePassword="$SPARK_RELEASE_STORE_PASSWORD" \
  -PshivReleaseKeyAlias="$SPARK_RELEASE_KEY_ALIAS" \
  -PshivReleaseKeyPassword="$SPARK_RELEASE_KEY_PASSWORD"
```

Output: `app/build/outputs/apk/release/app-arm64-v8a-release.apk` (exact name depends on ABI splits).
Optional build properties:

- `-PshivSupabaseUrl=... -PshivSupabaseAnonKey=...` — point at another Supabase project.
- `-PshivUpdateFeedUrl=https://raw.githubusercontent.com/<org>/<repo>/main/published.json -PshivUpdateRepo=https://github.com/<org>/<repo>` — enable self-updates once the Shiv release repo exists.
- `-PappId=...` / `-PappName=...` — app identity overrides (must remain a 10-byte package ID because of bundled Termux).

Versioning: `version.json` holds `1.0.0` / `version_code 1` for the first launch. Every public release bumps
`version_code` by at least 1 and updates `version_name` + `changelog`.

Signing:
- Keystore: `~/.shiv-secrets/shiv-release.jks`, alias `shiv`.
- Never commit `release.jks` or passwords. CI (`.github/workflows/release.yml`) should store the keystore as a
  base64 secret and pass `SPARK_RELEASE_*` env vars (or `-P` properties) to Gradle. The legacy upstream fallback
  (`app/release.jks` + `123456`) is only for upstream CI compatibility; do not use it for Shiv builds.
- Record after every build: APK SHA-256 and signing certificate SHA-256 (script prints both).

## 4. Desktop v1

`desktop/` is a separate Kotlin JVM / Compose Desktop Gradle project (`AntiGemDesktop`, Compose 1.13, JVM 21,
Linux/macOS/Windows Skiko host-scoped). It shares `app/src/main/java` sources, theme, i18n, agents and device-link code
with Android.

V1 scope (what is included):
- Compose Desktop shell with existing themes (Eta appearance), chat workspace over the local agent bridge, device link
  / host permission pairing, built-in language packs.
- Packaged with `gradle :desktopApp:packageDeb` (Linux `.deb`), `packageDmg` / `packageMsi` on those hosts, or a
  runnable distribution via `:desktopApp:createDistributable`.
- Desktop does **not** include Android-only features (terminal proot/chroot runtime, ADB, mobile APK installer, Shiv
  App Store installer, Jarvis voice).
- Product name in desktop distribution metadata still says `AntiGem` in `desktop/desktopApp/build.gradle.kts`; rename
  to `Spark` (`packageName`, mainClass package can stay `ai.antigem.desktop`) before public release.

Build (inside `adev`):

```bash
cd ~/AndroidProjects/spark/desktop
/root/.gradle/wrapper/dists/gradle-9.6.1-bin/*/gradle-9.6.1/bin/gradle :desktopApp:compileKotlin --console=plain
/root/.gradle/wrapper/dists/gradle-9.6.1-bin/*/gradle-9.6.1/bin/gradle :desktopApp:packageDeb --console=plain
```

Linux host packages a `.deb`; Windows/macOS packages must be built on GitHub Actions runners of those OSes.
Signing/notarization for Windows and macOS is a V1.1 follow-up (Windows code signing cert, Apple Developer ID).

## 5. Launch checklist (1 January 2027)

### Before launch (29–31 Dec 2026)
- [ ] Android release APK builds, installs on a clean device, signs in with email, saves phone, shows Spark Free.
- [ ] Verify APK signature: `apksigner verify --print-certs` — record certificate SHA-256.
- [ ] Test install flow from Spark App Store with a real published test app; test bad SHA rejection.
- [ ] Smoke test: onboarding, Shiv branding, Jarvis silent by default, themes, chat with ShivAI model aliases.
- [ ] Create GitHub repo `spark` (public releases) + Cloudflare Pages/Workers website (free tier).
- [ ] Upload APK to GitHub Releases `v1.0.0`, compute SHA-256, publish `published.json` feed if self-update is enabled.
- [ ] Supabase: add CAPTCHA (Turnstile) or rate limits on sign-in/sign-up before public promotion to block abuse; wire
      custom SMTP (Resend/Brevo free) when enabling email confirmation/password reset emails.
- [ ] Back up keystore + secrets; enable Supabase daily backups / confirm free-tier backup policy.
- [ ] Desktop `.deb` (Linux) built and attached to the same GitHub release.

### Launch day (1 Jan 2027)
- [ ] Publish website (download page, privacy policy, terms, changelog).
- [ ] Publish GitHub release `v1.0.0`.
- [ ] Post launch video + shorts + blog (see marketing plan).
- [ ] Monitor Supabase Auth logs / API usage and GitHub issue reports.

### First week after launch
- [ ] Hotfix-only patch releases if needed (bump `version_code`).
- [ ] Collect feedback; freeze V2 billing scope (Razorpay, Pro ₹400, Plus ₹900) for February 2027.
- [ ] Move APK hosting from GitHub Releases to Cloudflare R2 + CDN when downloads grow.

## 6. Free / scalable production stack

| Need | Tool | Cost |
| --- | --- | --- |
| Auth + DB + RLS + Realtime | Supabase free (Nano) | ₹0 |
| Website + docs hosting | Cloudflare Pages | ₹0 |
| Optional API/edge functions | Cloudflare Workers + Hono | ₹0 |
| APK downloads | GitHub Releases (later Cloudflare R2) | ₹0 |
| Push notifications | Firebase Cloud Messaging | ₹0 |
| CI builds | GitHub Actions | ₹0 (public repo) |
| Crash/error monitoring | Sentry free tier / GlitchTip self-host later | ₹0 |
| Transactional email | Resend free tier (custom SMTP in Supabase) | ₹0 (3k/mo) |
| Analytics | Cloudflare Web Analytics / Umami self-host | ₹0 |
| Domain | ~₹800–1200/year (only paid item) | optional at launch; use GitHub Pages/Pages subdomain if needed |

## 7. V2 roadmap (February 2027)
1. Deploy Hono API (`spark-marketplace`) on Cloudflare Workers; point it at the same Supabase Postgres.
2. Razorpay monthly subscriptions for Shiv Pro (₹400) and Shiv Plus (₹900); flip `plans.available` for paid rows.
3. Entitlement checks server-side; Android UI shows plan upgrade and billing status.
4. Admin console for APK uploads with magic-byte + signature validation and R2 storage.
5. Agent-to-agent messaging, device-to-device permanent sync, assistant-to-assistant chat across users keyed by the
   mobile-number Spark ID (Supabase Realtime + edge functions + RLS).
6. Desktop signed installers (Windows code signing, macOS notarization) + auto-update.

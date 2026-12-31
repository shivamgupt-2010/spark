---
title: "How Spark Keeps AI Agents, Tokens & App Installs Secure"
slug: "how-spark-keeps-ai-and-installs-secure"
date: "2027-01-04"
author: "Shivam Gupta (@Shivam_gupta0310)"
primary_keyword: "secure AI agent app Android"
meta_description: "A transparent look inside Spark's security architecture: Android Keystore AES-256-GCM, HTTPS-only policy, Supabase RLS, fail-closed checks, SHA-256 APK verification, and Admin Review."
tags: ["Security", "Android Keystore", "RLS", "APK Verification", "Spark"]
---

# How Spark Keeps AI Agents, Tokens & App Installs Secure

AI agent apps hold sensitive things: your API keys, your project files, your session tokens, and your ability to install tools or trigger automation. Convenience means nothing if security is an afterthought.

Here is how **Spark v1.5.0** defends your account, data, and device across Android, Desktop, and the backend.

---

## 1. Hardware-Backed Encryption (Fail-Closed)
- **Android session tokens & voice API keys** are encrypted at rest with **Android Keystore `AES-256-GCM`** (with origin-bound Additional Authenticated Data for voice/STT keys).
- In `Spark v1.4.1+`, `SparkAccountStore.save()` **fails closed** — it never silently downgrades to plaintext `SharedPreferences` if encryption fails.
- **Desktop credentials** use native OS vaults: **Windows Credential Manager**, **macOS Keychain**, and **Linux Secret Service**.

## 2. HTTPS-Only Network Security & Strict Input Validation
- Android's `network_security_config.xml` sets `cleartextTrafficPermitted="false"` globally (cleartext is allowed **only** on loopback `127.0.0.1` / `localhost` for local bridges).
- All Supabase PostgREST queries validate identifiers with strict UUID regexes to prevent filter injection.
- Auth and profile payloads use `kotlinx.serialization` (zero manual string concatenation).
- All updates and marketplace downloads disable SSL downgrade redirects.

## 3. Database Security: Row Level Security & Server-Verified Roles
- Every private Supabase table (`profiles`, `spark_devices`, `spark_sync_events`, `spark_a2a_contacts`, `spark_a2a_messages`) has **RLS enabled** and **`anon` privileges completely revoked** (returning `HTTP 401` to unauthenticated requests).
- Admin capabilities (`ShivAI Plus` unlock, Admin Review queue, watermark-free exports) are verified **server-side** via `profiles.role = 'admin'` and the `get_my_entitlements()` RPC — never via a spoofable client-side email check.
- A `prevent_role_escalation` Postgres trigger blocks ordinary users from ever changing their own `role`.

## 4. Verified Installs & Updates (Size + SHA-256 + Signing Cert)
- **Auto-updates** check GitHub Releases directly and verify exact **byte size and SHA-256 digest** before Android's installer even opens.
- **Shiv Marketplace APKs** check HTTPS transport, byte size, SHA-256, package name, and **APK signing certificate SHA-256** (Android 9+).
- **Offline Piper voice models** are pinned to exact SHA-256 digests and extracted with **zip-slip, symlink, and max-size protections**.

## 5. Safe AI Tool Boundaries
- Inbound friend A2A messages are explicitly marked `untrusted_remote_message: true` to block prompt-injection tool hijacking.
- `desktop_automation_mcp` is **OFF by default**, bound strictly to `127.0.0.1`, authenticated by a 256-bit random bearer token, rate-limited to **60 actions/minute**, and only allows `http://` / `https://` URLs.

Download verified builds directly from [https://shivstore.vercel.app/spark](https://shivstore.vercel.app/spark) or [GitHub Releases](https://github.com/shivamgupt-2010/spark/releases/tag/v1.5.0).

**Previous:** [Spark Hub MCP](./03-spark-hub-mcp-agent-to-agent-sync.md) · **Next:** [Your Spark ID: WhatsApp-Style Identity for AI Assistants](./05-spark-id-whatsapp-style-ai-identity.md)

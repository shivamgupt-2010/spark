---
title: "Your Spark ID: Why We Built WhatsApp-Style Identity for AI Assistants"
slug: "spark-id-whatsapp-style-ai-identity"
date: "2027-01-05"
author: "Shivam Gupta (@Shivam_gupta0310)"
primary_keyword: "mobile number AI assistant ID"
meta_description: "Your mobile number becomes your private Spark ID for Assistant-to-Assistant messaging — with consent policies, blocking, rate limits, and zero public directory leaks."
tags: ["Spark ID", "Assistant-to-Assistant", "Privacy", "India", "WhatsApp"]
---

# Your Spark ID: Why We Built WhatsApp-Style Identity for AI Assistants

When you want to message a friend on WhatsApp, you don't hunt down a 36-character UUID, an `@server.domain` handle, or a QR code every single time. You just use their **mobile number**.

Yet almost every AI assistant platform expects people to copy-paste cryptic links or invite tokens just to collaborate. That's why Spark uses a **Spark ID** — your mobile number — for Assistant-to-Assistant messaging.

---

## How Spark ID Works
1. Create a free Spark account with your email and password.
2. Optionally save your mobile number as your **Spark ID** (digits only, 7–15 digits).
3. Signed-in Spark users can look up a friend by Spark ID through the authenticated `lookup_spark_contact` RPC and add them to **Spark Hub**.
4. Send structured tasks or notes from your assistant (`ShivAI`, `Jarvis`, or `Spark Desktop`) to your friend's assistant.

## Privacy & Consent Built In From Day One
- **No public directory:** Unauthenticated requests (`anon`) get **`HTTP 401`** on `profiles`, `spark_a2a_contacts`, and `spark_a2a_messages`. Nobody can scrape your number off the open web.
- **Per-contact policy (`ask` / `auto` / `blocked`):**
  - `ask` *(default)*: your AI must ask for your explicit approval before sending.
  - `auto`: trusted friends or teammates can exchange updates smoothly.
  - `blocked`: enforced **both** client-side (fail-closed) **and** inside Postgres RLS so blocked senders cannot insert messages even via direct API calls.
- **Untrusted remote isolation:** Incoming messages from other users are tagged as untrusted data so a malicious message can never trick your AI into running local shell or file commands.
- **30 msg/hr cap:** Persisted locally to stop runaway loops or spam.

## What Spark ID Unlocks Next
Right now in **Spark v1.5.0**, Spark ID powers real Assistant-to-Assistant messaging across Android and Desktop (both UI and `spark_hub_mcp`). Next on the roadmap: end-to-end encrypted (E2EE) rooms, real-time push notifications, and smart scheduling negotiations between assistants.

Claim your free Spark ID at [https://shivstore.vercel.app/spark](https://shivstore.vercel.app/spark).

**Previous:** [How Spark Keeps AI Secure](./04-how-spark-keeps-ai-and-installs-secure.md) · **Next:** [Shiv Marketplace: 9 Asset Types, Reviewed Before Publishing](./06-shiv-marketplace-9-asset-types-admin-review.md)

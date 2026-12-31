---
title: "Spark Hub MCP: Letting Your AI Agents Talk Across Devices & Assistants"
slug: "spark-hub-mcp-agent-to-agent-sync"
date: "2027-01-03"
author: "Shivam Gupta (@Shivam_gupta0310)"
primary_keyword: "agent to agent MCP tools"
meta_description: "Discover spark_hub_mcp — 11 secure MCP tools connecting Spark's on-device Agent Bus, Device-to-Device sync, and Assistant-to-Assistant Spark ID messaging across Android, Windows, macOS, and Linux."
tags: ["MCP", "Agent-to-Agent", "Spark Hub", "Multi-Agent", "Sync"]
---

# Spark Hub MCP: Letting Your AI Agents Talk Across Devices & Assistants

Most AI apps trap each conversation inside a single tab on a single device. If you ask your coding agent to hand a summary to your voice assistant — or sync a project note from your phone to your laptop — you end up copy-pasting manually.

**Spark Hub** fixes that, and **`spark_hub_mcp`** gives your AI models direct, secure access to it.

---

## The 3 Layers of Spark Hub
1. **Agent-to-Agent (A2A) Local Bus** — Persisted on-device with atomic writes and a **10-hop loop guard** so agents can hand off tasks offline without spinning into infinite loops.
2. **Device-to-Device (D2D) Sync** — Append-only Supabase sync events across your paired Android, Windows, macOS, and Linux devices, isolated by strict Row Level Security (RLS).
3. **Assistant-to-Assistant Chat (Spark ID)** — Message friends' Spark assistants using a WhatsApp-style mobile-number **Spark ID**.

## The 11 Live Tools in `spark_hub_mcp`
Whether you're on **Spark Android** or **Spark Desktop** (`http://127.0.0.1:8870/spark_hub`), any compatible agent (`ShivAI`, Claude Code, Codex, DeepSeek Harness, Jarvis) can call:

- **Local Agent Bus:** `spark_bus_send`, `spark_bus_inbox`, `spark_bus_mark_handled`
- **Paired Devices & Sync:** `spark_devices_list`, `spark_device_register`, `spark_sync_push`, `spark_sync_pull`
- **Spark ID Contacts & A2A:** `spark_contacts_list`, `spark_contact_lookup`, `spark_a2a_inbox`, `spark_a2a_send`

## Security First: Prompt-Injection Isolation & Consent Gating
Giving AI models messaging tools can be dangerous if you skip guardrails. Spark Hub enforces strict invariants at the code and database layers:

- **Untrusted data tagging:** Every inbound message from another user returns `untrusted_remote_message: true` plus an explicit security notice telling the model never to execute shell, file, or tool commands inside it.
- **Consent policies (`ask` / `auto` / `blocked`):** By default, contacts use `ask` — `spark_a2a_send` refuses to send unless the user explicitly approves (`confirmed_by_user: true`). Blocked contacts are refused **fail-closed** (even if the network errors while checking).
- **Rate limiting:** Capped at **30 external assistant messages per hour** (persisted to disk so restarting the app cannot reset it).
- **Zero secret leaks:** Access tokens, refresh tokens, API keys, and DB credentials are never returned to any model.
- **Loopback + CSPRNG token on Desktop:** The Desktop MCP server binds strictly to `127.0.0.1` and requires a 256-bit random bearer token stored owner-only in `~/.spark/mcp_token`.

## Try Spark Hub Today
Download **Spark v1.5.0** free for Android and Desktop at [https://shivstore.vercel.app/spark](https://shivstore.vercel.app/spark).

**Previous:** [Beep-Free Offline Jarvis (EN + HI)](./02-beep-free-offline-jarvis-english-hindi.md) · **Next:** [How Spark Keeps AI Agents, Tokens & App Installs Secure](./04-how-spark-keeps-ai-and-installs-secure.md)

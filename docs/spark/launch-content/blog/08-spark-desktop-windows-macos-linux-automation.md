---
title: "Spark Desktop: Windows, macOS, Linux & Safe Opt-In Automation MCP"
slug: "spark-desktop-windows-macos-linux-automation"
date: "2027-01-08"
author: "Shivam Gupta (@Shivam_gupta0310)"
primary_keyword: "AI desktop automation MCP"
meta_description: "Run Spark on Windows (.msi), macOS (.dmg), and Linux (.deb) with OS-native encrypted credentials, Spark Hub MCP (11 tools), and opt-in Desktop Automation MCP (10 tools)."
tags: ["Desktop", "Windows", "macOS", "Linux", "Automation", "MCP"]
---

# Spark Desktop: Windows, macOS, Linux & Safe Opt-In Automation MCP

AI work shouldn't stop when you switch from phone to laptop. Alongside Android, **Spark v1.5.0** ships native desktop installers for **Windows (`.msi`), macOS (`.dmg`), and Linux (`.deb`)** — built from shared Compose Multiplatform UI and backed by OS-native credential vaults.

---

## What's Inside Spark Desktop v1.5.0
- **Shared Spark Midnight & Daylight themes** with crisp custom **`ShivAI`** & **`ShivAI Plus`** logos.
- **Rich chat workspace:** Markdown, syntax-highlighted code, diffs, LaTeX math, inline images, prompt navigator, message queue, tool approvals, and history search.
- **Nearby device discovery (mDNS)** to pair smoothly with your phone on LAN.
- **Native secret vaults:** Windows Credential Manager, macOS Keychain, and Linux Secret Service.
- **Loopback Spark Hub MCP (`http://127.0.0.1:8870/spark_hub`):** the exact same **11 tools** as Android (`spark_bus_*`, `spark_devices_list`, `spark_device_register`, `spark_sync_*`, `spark_contacts_*`, `spark_a2a_*`).

## Safe, Opt-In Desktop Automation (`desktop_automation_mcp`)
Open **`Settings → Spark Hub & Automation (MCP)`** on Desktop to connect **`http://127.0.0.1:8870/desktop_automation`** with **10 tools**:
- `desktop_screen_info` — screen resolution & live cursor position
- `desktop_screenshot` — captures full screen PNG to `~/.spark/captures/` (bounded to last 10 captures)
- `desktop_move` / `desktop_click` / `desktop_scroll`
- `desktop_type` — Unicode-safe paste (supports English, Hindi & Hinglish!)
- `desktop_hotkey` — e.g. `ctrl+c`, `ctrl+v`, `alt+tab`, `enter`, `escape`
- `desktop_open_url` — opens strictly `http://` or `https://` URLs
- `desktop_clipboard_get` / `desktop_clipboard_set`

### Guardrails Built Into Every Action
- **OFF by default** until you explicitly toggle it on.
- **Instant emergency stop:** toggle off anytime to immediately block all automation calls.
- **Loopback-only (`127.0.0.1`)** — unreachable from the network.
- **256-bit CSPRNG bearer token** stored owner-only in `~/.spark/mcp_token`.
- **Rate limit:** 60 desktop actions per minute.

## Install Spark Desktop Free
- **Windows:** `Spark-1.5.0.msi` (139.5 MB)
- **macOS:** `Spark-1.5.0.dmg` (141.1 MB)
- **Linux (Debian/Ubuntu):** `spark_1.5.0_amd64.deb` (129.8 MB)

Download verified installers from [https://shivstore.vercel.app/spark](https://shivstore.vercel.app/spark) or [GitHub Releases](https://github.com/shivamgupt-2010/spark/releases/tag/v1.5.0).

**Previous:** [Free in V1, Fair in V2](./07-spark-free-now-shiv-pro-plus-february-2027.md) · **Start:** [Spark v1.5.0 Launch Announcement](./01-spark-v1-5-launch-announcement.md)

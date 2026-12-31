---
title: "Shiv Marketplace: 9 Asset Types, Mandatory Admin Review & Verified Installs"
slug: "shiv-marketplace-9-asset-types-admin-review"
date: "2027-01-06"
author: "Shivam Gupta (@Shivam_gupta0310)"
primary_keyword: "verified AI marketplace India"
meta_description: "Publish and discover Apps, Plugins, Skills, MCPs, Miniapps, Tools, Agent Personas, Voice Packs, and Videos in Shiv Marketplace — every submission reviewed before going live."
tags: ["Shiv Marketplace", "AI Store", "MCP", "Skills", "Plugins", "Security"]
---

# Shiv Marketplace: 9 Asset Types, Mandatory Admin Review & Verified Installs

App stores usually focus on one thing: APKs. Meanwhile, modern AI workflows need **skills, MCP servers, plugins, mini-apps, custom tools, agent personas, voice packs, and demo videos**.

**Shiv Marketplace** (built right into Spark) brings all **9 asset types** into a single store — with a strict **review-first pipeline** so nothing unverified ever lands in front of users.

---

## All 9 Publishable Categories
1. **Apps** (Android APKs — require package name, SHA-256 & signing certificate SHA-256)
2. **Plugins**
3. **Skills**
4. **MCPs** (Model Context Protocol tool servers)
5. **Miniapps**
6. **Tools**
7. **Agent Personas**
8. **Voice Packs**
9. **Videos**

## How the Mandatory Review Workflow Works
1. **Submit (`pending_review`):** Any signed-in creator submits an asset from the **Publish** tab in Shiv Marketplace with title, version, description, HTTPS download/preview URL, and (for APKs) checksums + package/cert details.
2. **Database-enforced lock:** Postgres RLS forces every new submission to `status = 'pending_review'` and `published = false`. Creators cannot self-approve or bypass review even with a direct API call.
3. **Admin Testing & Decision:** The Spark admin reviews and tests the asset directly inside the **Admin Review** tab, then either **Approves & Publishes** or **Declines** with a clear reviewer note visible under **My Submissions**.
4. **Verified Delivery:** Public browsing shows only `status = 'approved' AND published = true`. Every Android APK install is verified again on-device for HTTPS transport, exact size, SHA-256, package name, and signing certificate before Android opens the installer.

## Free-Tier Watermark Policy
Assets, images, and exported HTML/web mini-apps generated on **Spark Free** include a **`MADE WITH SPARK`** watermark. Watermark-free exports unlock for verified admin accounts and upcoming paid plans (**Shiv Pro / Shiv Plus**) in **February 2027**.

## Publish Your First Skill, Miniapp or Tool
Download **Spark v1.5.0** at [https://shivstore.vercel.app/spark](https://shivstore.vercel.app/spark) and open **Shiv Marketplace → Publish**.

**Previous:** [Your Spark ID](./05-spark-id-whatsapp-style-ai-identity.md) · **Next:** [Free in V1, Fair in V2: Spark Free vs Shiv Pro & Shiv Plus](./07-spark-free-now-shiv-pro-plus-february-2027.md)

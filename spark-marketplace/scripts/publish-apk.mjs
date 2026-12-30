#!/usr/bin/env node
// Publish (or update) a verified APK listing in the Spark App Store.
// Uses the Supabase Postgres connection directly (service-side, never shipped in the app).
//
// Usage (from spark-marketplace/):
//   DATABASE_PASSWORD=... node scripts/publish-apk.mjs \
//     --apk /path/to/app-release.apk \
//     --package ai.antigem --name "Spark" --description "..." \
//     --version-name 1.0.0 --version-code 1 \
//     --download-url https://github.com/<org>/<repo>/releases/download/v1.0.0/Spark-v1.0.0.apk \
//     --cert-sha256 <apksigner verify --print-certs sha256> \
//     [--icon-url https://...] [--changelog "..."] [--min-sdk 24] [--unpublished] [--dry-run]
//
// The SHA-256 and size are computed from the APK here, never typed by hand.
import { createHash } from "node:crypto";
import { readFileSync, statSync } from "node:fs";
import { createRequire } from "node:module";

const require = createRequire(import.meta.url);
const { Client } = require("pg");

const args = process.argv.slice(2);
function arg(name, fallback = undefined) {
  const i = args.indexOf(`--${name}`);
  if (i === -1) return fallback;
  const v = args[i + 1];
  if (v === undefined || v.startsWith("--")) return true;
  return v;
}
function required(name) {
  const v = arg(name);
  if (!v || v === true) throw new Error(`Missing --${name}`);
  return v;
}

const hex64 = /^[a-f0-9]{64}$/;
const dryRun = Boolean(arg("dry-run", false));
const apkPath = required("apk");
const pkg = required("package");
const name = required("name");
const description = required("description");
const versionName = required("version-name");
const versionCode = Number(required("version-code"));
const downloadUrl = required("download-url");
const certSha = String(required("cert-sha256")).toLowerCase();
const iconUrl = arg("icon-url", null);
const changelog = String(arg("changelog", ""));
const minSdk = Number(arg("min-sdk", 24));
const published = !arg("unpublished", false);

if (!/^https:\/\//.test(downloadUrl)) throw new Error("--download-url must be https://");
if (iconUrl && !/^https:\/\//.test(String(iconUrl))) throw new Error("--icon-url must be https://");
if (!hex64.test(certSha)) throw new Error("--cert-sha256 must be 64 lowercase hex chars");
if (!Number.isInteger(versionCode) || versionCode <= 0) throw new Error("--version-code must be a positive integer");

const apk = readFileSync(apkPath);
const sha256 = createHash("sha256").update(apk).digest("hex");
const sizeBytes = statSync(apkPath).size;
// Basic APK magic check: ZIP local header "PK\x03\x04".
if (apk.length < 4 || apk[0] !== 0x50 || apk[1] !== 0x4b || apk[2] !== 0x03 || apk[3] !== 0x04) {
  throw new Error("APK does not start with a ZIP header");
}

const row = {
  package_name: pkg, name, description, version_name: versionName, version_code: versionCode,
  download_url: downloadUrl, sha256, signing_certificate_sha256: certSha, size_bytes: sizeBytes,
  minimum_sdk: minSdk, icon_url: iconUrl, changelog, published,
};

if (dryRun) {
  console.log(JSON.stringify(row, null, 2));
  process.exit(0);
}

const password = process.env.DATABASE_PASSWORD || process.env.SUPABASE_DB_PASSWORD;
if (!password) throw new Error("Set DATABASE_PASSWORD or SUPABASE_DB_PASSWORD");
const ref = process.env.SUPABASE_PROJECT_REF || "qvyjzulvwslibxrpvqjw";
const client = new Client({
  host: process.env.SUPABASE_DB_HOST || `db.${ref}.supabase.co`,
  port: 5432, user: "postgres", password, database: "postgres",
  ssl: { rejectUnauthorized: false }, connectionTimeoutMillis: 10000,
});
await client.connect();
try {
  const res = await client.query(
    `insert into public.apps
       (package_name, name, description, version_name, version_code, download_url, sha256,
        signing_certificate_sha256, size_bytes, minimum_sdk, icon_url, changelog, published, created_by)
     values ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13,
             (select id from auth.users where (raw_app_meta_data ->> 'role') = 'admin' order by created_at limit 1))
     on conflict (package_name, version_code) do update set
       name = excluded.name, description = excluded.description, version_name = excluded.version_name,
       download_url = excluded.download_url, sha256 = excluded.sha256,
       signing_certificate_sha256 = excluded.signing_certificate_sha256, size_bytes = excluded.size_bytes,
       minimum_sdk = excluded.minimum_sdk, icon_url = excluded.icon_url, changelog = excluded.changelog,
       published = excluded.published, updated_at = now()
     returning id, package_name, version_code, published`,
    [row.package_name, row.name, row.description, row.version_name, row.version_code, row.download_url,
     row.sha256, row.signing_certificate_sha256, row.size_bytes, row.minimum_sdk, row.icon_url,
     row.changelog, row.published]
  );
  console.log("Published:", JSON.stringify(res.rows[0]));
  console.log("APK sha256:", sha256, "size:", sizeBytes);
} finally {
  await client.end();
}

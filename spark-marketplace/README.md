# Spark App Store

## V1 status (1 January 2027 launch)

V1 uses **Supabase directly** (Auth + Postgres/PostgREST + Row Level Security), not the Hono server in this folder.
The V1 schema and all RLS policies are in `supabase/schema.sql` and are already applied to the production Supabase
project (`qvyjzulvwslibxrpvqjw`). V1 sells the **Spark Free** plan only; `shiv_pro` (₹400) and `shiv_plus` (₹900) stay
`available = false` until the February 2027 V2 billing upgrade.

- Android client: `app/src/main/java/ai/antigem/data/shiv/SparkCatalog.kt` + `ui/shiv/SparkMarketplaceScreen.kt`.
  Only the Supabase URL and publishable key are embedded in the app; every security rule is enforced by RLS.
- Publish an APK (computes SHA-256 and size itself, upserts the `apps` row):
  `DATABASE_PASSWORD=... node scripts/publish-apk.mjs --apk ... --package ... --name ... --description ... --version-name ... --version-code ... --download-url ... --cert-sha256 ...`
  Get the signing cert SHA-256 with `apksigner verify --print-certs <apk>`.
- No secrets belong in the Android build, this repo, or any `NEXT_PUBLIC_`/`VITE_` variable. Production secrets live in
  the owner's `~/.shiv-secrets/` (not in this repo).

Everything below describes the V2 Hono/Razorpay server kept dormant for the February 2027 upgrade.

---


This is the server-side foundation for the online Spark App Store and Shiv Pro/Plus subscriptions. It includes an
optional Razorpay subscription checkout adapter for INR; it stays disabled until all Razorpay environment variables are
configured.

It requires PostgreSQL and real deployment secrets. Run `schema.sql` first, then provide `DATABASE_URL`,
`JWT_SECRET`, and `PAYMENT_WEBHOOK_SECRET` through the deployment environment. Never put these values in the Android
APK or a `NEXT_PUBLIC_`/`VITE_` client variable.

The API deliberately keeps admin authorization on the server. Every `/admin/*` route requires a verified JWT with
`role=admin`; normal signup code must never accept a role field. APK metadata is allowlisted and checksum constrained.
The payment endpoint verifies the raw request body, exact INR amount/currency, and event idempotency before updating a
subscription. Providers must translate their signed webhook into the strict normalized event shape in `src/server.ts`;
provider secrets remain server-only.

For Razorpay, create the two monthly plans in the Razorpay Dashboard, set their plan IDs in the environment, configure
the webhook secret, and point the dashboard at `/v1/billing/razorpay/webhook`. The adapter verifies Razorpay’s raw-body
signature and `x-razorpay-event-id` before activating entitlements.

After deployment, `/admin` provides a small CRUD console for app metadata. It asks for an admin JWT in memory and sends
every create, edit, and delete request through the same server-side `role=admin` checks as the API.

Before production: add object-storage uploads with APK magic-byte/signature validation, malware scanning, MFA for
admins, and RLS policies using the authenticated user ID. The included in-memory rate limiter must be replaced or
backed by a shared store when running multiple API instances. The Android app can query `/v1/billing/me` with a server-issued account token and still asks Android to confirm
package installation; a local checkout callback is never treated as an entitlement.

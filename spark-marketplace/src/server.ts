import { serve } from '@hono/node-server'
import { Hono, type Context, type Next } from 'hono'
import { jwtVerify } from 'jose'
import { Pool } from 'pg'
import { z } from 'zod'
import { createHash, createHmac, timingSafeEqual } from 'node:crypto'
import { readFile } from 'node:fs/promises'

const env = {
  port: Number(process.env.PORT || 8787),
  databaseUrl: process.env.DATABASE_URL || '',
  jwtSecret: process.env.JWT_SECRET || '',
  paymentSecret: process.env.PAYMENT_WEBHOOK_SECRET || '',
  razorpayKeyId: process.env.RAZORPAY_KEY_ID || '',
  razorpayKeySecret: process.env.RAZORPAY_KEY_SECRET || '',
  razorpayPlanShivPro: process.env.RAZORPAY_PLAN_SHIV_PRO || '',
  razorpayPlanShivPlus: process.env.RAZORPAY_PLAN_SHIV_PLUS || '',
  razorpayWebhookSecret: process.env.RAZORPAY_WEBHOOK_SECRET || ''
}
if (!env.databaseUrl || !env.jwtSecret || env.jwtSecret.length < 32) {
  throw new Error('DATABASE_URL and a JWT_SECRET of at least 32 characters are required')
}

const pool = new Pool({ connectionString: env.databaseUrl, max: 10 })
const app = new Hono()
const rateBuckets = new Map<string, { started: number; count: number }>()
const rateLimit = (name: string, limit: number, windowMs: number) => async (c: Context, next: Next) => {
  const forwarded = c.req.header('x-forwarded-for')?.split(',')[0]?.trim() || 'unknown'
  const identity = createHash('sha256').update(`${name}:${forwarded}:${c.req.path}`).digest('hex').slice(0, 24)
  const now = Date.now()
  const previous = rateBuckets.get(identity)
  const bucket = !previous || now - previous.started >= windowMs
    ? { started: now, count: 0 }
    : previous
  bucket.count += 1
  rateBuckets.set(identity, bucket)
  if (rateBuckets.size > 10_000) {
    for (const [key, value] of rateBuckets) if (now - value.started >= windowMs) rateBuckets.delete(key)
  }
  if (bucket.count > limit) {
    c.header('Retry-After', String(Math.ceil((bucket.started + windowMs - now) / 1000)))
    return c.json({ error: 'rate_limited' }, 429)
  }
  await next()
}
app.use('/v1/*', rateLimit('api', 120, 60_000))
app.use('/admin/*', rateLimit('admin', 60, 60_000))
app.use('*', async (c, next) => {
  await next()
  c.header('X-Content-Type-Options', 'nosniff')
  c.header('X-Frame-Options', 'DENY')
  c.header('Referrer-Policy', 'no-referrer')
  c.header('Cache-Control', 'no-store')
  if (c.req.path === '/admin' || c.req.path === '/admin.js') {
    c.header('Content-Security-Policy', "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'")
  }
})
app.onError((error, c) => {
  console.error('request failed', error)
  return c.json({ error: 'internal_error' }, 500)
})
const appInput = z.object({
  packageName: z.string().regex(/^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$/),
  name: z.string().trim().min(1).max(120),
  description: z.string().trim().min(1).max(2000),
  versionName: z.string().regex(/^\d+\.\d+\.\d+(?:[-+][A-Za-z0-9.-]+)?$/),
  versionCode: z.number().int().positive(),
  downloadUrl: z.string().url().refine(value => value.startsWith('https://')),
  sha256: z.string().regex(/^[a-f0-9]{64}$/),
  signingCertificateSha256: z.string().regex(/^[a-f0-9]{64}$/),
  sizeBytes: z.number().int().positive().max(2_000_000_000),
  minimumSdk: z.number().int().min(24).max(100),
  published: z.boolean().default(false)
}).strict()
const paymentEvent = z.object({
  eventId: z.string().trim().min(8).max(180),
  provider: z.string().trim().min(1).max(60),
  userId: z.string().uuid(),
  planId: z.enum(['shiv_pro', 'shiv_plus']),
  providerSubscriptionId: z.string().trim().min(1).max(200),
  status: z.enum(['active', 'past_due', 'cancelled', 'expired']),
  amountInr: z.number().int().positive(),
  currency: z.literal('INR'),
  currentPeriodEnd: z.string().datetime().nullable()
}).strict()
const razorpayEvent = z.object({
  event: z.string(),
  payload: z.object({
    subscription: z.object({
      entity: z.object({
        id: z.string().min(1),
        plan_id: z.string().min(1),
        notes: z.record(z.string(), z.string()).optional(),
        current_end: z.number().int().positive().optional()
      }).passthrough()
    }).passthrough()
  }).passthrough()
}).passthrough()

type User = { id: string; role: 'user' | 'admin' }
const userFromToken = async (token: string): Promise<User | null> => {
  try {
    const result = await jwtVerify(token, new TextEncoder().encode(env.jwtSecret), { algorithms: ['HS256'] })
    const payload = result.payload
    if (typeof payload.sub !== 'string' || (payload.role !== 'user' && payload.role !== 'admin')) return null
    return { id: payload.sub, role: payload.role }
  } catch { return null }
}

const requireAdmin = async (authorization: string | undefined): Promise<User | null> => {
  if (!authorization?.startsWith('Bearer ')) return null
  const user = await userFromToken(authorization.slice(7))
  return user?.role === 'admin' ? user : null
}

const requireUser = async (authorization: string | undefined): Promise<User | null> => {
  if (!authorization?.startsWith('Bearer ')) return null
  return userFromToken(authorization.slice(7))
}

const validHmac = (raw: string, signature: string, secret: string): boolean => {
  if (!secret || !/^[a-f0-9]{64}$/i.test(signature)) return false
  const expected = createHmac('sha256', secret).update(raw).digest('hex')
  return signature.length === expected.length && timingSafeEqual(Buffer.from(signature), Buffer.from(expected))
}

app.get('/health', c => c.json({ ok: true }))
app.get('/admin', async c => c.html(await readFile(new URL('./admin.html', import.meta.url), 'utf8')))
app.get('/admin.js', async c => {
  c.header('Content-Type', 'text/javascript; charset=utf-8')
  return c.body(await readFile(new URL('./admin.js', import.meta.url), 'utf8'))
})
app.get('/v1/plans', async c => c.json((await pool.query('select id, name, price_inr_monthly as "priceInrMonthly", description from plans order by price_inr_monthly')).rows))
app.get('/v1/apps', async c => {
  const rows = (await pool.query('select id, package_name as "packageName", name, description, version_name as "versionName", version_code as "versionCode", download_url as "downloadUrl", sha256, signing_certificate_sha256 as "signingCertificateSha256", size_bytes as "sizeBytes", minimum_sdk as "minimumSdk" from apps where published = true order by name, version_code desc')).rows
  return c.json(rows.map(row => ({ ...row, versionCode: Number(row.versionCode), sizeBytes: Number(row.sizeBytes), minimumSdk: Number(row.minimumSdk) })))
})

app.get('/admin/apps', async c => {
  const admin = await requireAdmin(c.req.header('authorization'))
  if (!admin) return c.json({ error: 'forbidden' }, 403)
  const rows = (await pool.query('select id, package_name as "packageName", name, description, version_name as "versionName", version_code as "versionCode", download_url as "downloadUrl", sha256, signing_certificate_sha256 as "signingCertificateSha256", size_bytes as "sizeBytes", minimum_sdk as "minimumSdk", published from apps order by name, version_code desc')).rows
  return c.json(rows.map(row => ({ ...row, versionCode: Number(row.versionCode), sizeBytes: Number(row.sizeBytes), minimumSdk: Number(row.minimumSdk) })))
})

app.post('/v1/billing/checkout', async c => {
  const user = await requireUser(c.req.header('authorization'))
  if (!user) return c.json({ error: 'unauthorized' }, 401)
  const body = z.object({ planId: z.enum(['shiv_pro', 'shiv_plus']) }).strict().safeParse(await c.req.json().catch(() => null))
  if (!body.success) return c.json({ error: 'invalid_plan', issues: body.error.issues }, 400)
  if (!env.razorpayKeyId || !env.razorpayKeySecret) return c.json({ error: 'billing_not_configured' }, 503)
  const planId = body.data.planId
  const providerPlanId = planId === 'shiv_pro' ? env.razorpayPlanShivPro : env.razorpayPlanShivPlus
  if (!providerPlanId) return c.json({ error: 'billing_plan_not_configured' }, 503)
  const response = await fetch('https://api.razorpay.com/v1/subscriptions', {
    method: 'POST',
    headers: {
      authorization: `Basic ${Buffer.from(`${env.razorpayKeyId}:${env.razorpayKeySecret}`).toString('base64')}`,
      'content-type': 'application/json'
    },
    body: JSON.stringify({ plan_id: providerPlanId, total_count: 120, quantity: 1, customer_notify: 1, notes: { shiv_user_id: user.id, shiv_plan_id: planId } })
  })
  if (!response.ok) return c.json({ error: 'payment_provider_unavailable' }, 502)
  const result = await response.json() as { id?: string; short_url?: string }
  if (!result.id || !result.short_url) return c.json({ error: 'payment_provider_invalid_response' }, 502)
  return c.json({ provider: 'razorpay', keyId: env.razorpayKeyId, subscriptionId: result.id, checkoutUrl: result.short_url })
})

app.get('/v1/billing/me', async c => {
  const user = await requireUser(c.req.header('authorization'))
  if (!user) return c.json({ error: 'unauthorized' }, 401)
  const result = await pool.query(
    'select s.plan_id as "planId", s.status, s.current_period_end as "currentPeriodEnd", p.name from subscriptions s join plans p on p.id=s.plan_id where s.user_id=$1 order by s.updated_at desc limit 1',
    [user.id]
  )
  const subscription = result.rows[0]
  return c.json(subscription ? {
    active: subscription.status === 'active',
    planId: subscription.planId,
    planName: subscription.name,
    status: subscription.status,
    currentPeriodEnd: subscription.currentPeriodEnd,
    requiresShivProSetup: subscription.status === 'active'
  } : { active: false, status: 'none', requiresShivProSetup: false })
})

app.post('/admin/apps', async c => {
  const admin = await requireAdmin(c.req.header('authorization'))
  if (!admin) return c.json({ error: 'forbidden' }, 403)
  const parsed = appInput.safeParse(await c.req.json().catch(() => null))
  if (!parsed.success) return c.json({ error: 'invalid_app', issues: parsed.error.issues }, 400)
  const v = parsed.data
  const result = await pool.query(
    'insert into apps(package_name,name,description,version_name,version_code,download_url,sha256,signing_certificate_sha256,size_bytes,minimum_sdk,published,created_by) values($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12) returning id',
    [v.packageName, v.name, v.description, v.versionName, v.versionCode, v.downloadUrl, v.sha256, v.signingCertificateSha256, v.sizeBytes, v.minimumSdk, v.published, admin.id]
  )
  return c.json({ id: result.rows[0].id }, 201)
})

app.put('/admin/apps/:id', async c => {
  const admin = await requireAdmin(c.req.header('authorization'))
  if (!admin) return c.json({ error: 'forbidden' }, 403)
  const parsed = appInput.safeParse(await c.req.json().catch(() => null))
  if (!parsed.success) return c.json({ error: 'invalid_app', issues: parsed.error.issues }, 400)
  const v = parsed.data
  const result = await pool.query(
    'update apps set package_name=$1,name=$2,description=$3,version_name=$4,version_code=$5,download_url=$6,sha256=$7,signing_certificate_sha256=$8,size_bytes=$9,minimum_sdk=$10,published=$11,updated_at=now() where id=$12 returning id',
    [v.packageName, v.name, v.description, v.versionName, v.versionCode, v.downloadUrl, v.sha256, v.signingCertificateSha256, v.sizeBytes, v.minimumSdk, v.published, c.req.param('id')]
  )
  return result.rowCount ? c.json({ id: result.rows[0].id }) : c.json({ error: 'not_found' }, 404)
})

app.delete('/admin/apps/:id', async c => {
  const admin = await requireAdmin(c.req.header('authorization'))
  if (!admin) return c.json({ error: 'forbidden' }, 403)
  const result = await pool.query('delete from apps where id = $1 returning id', [c.req.param('id')])
  return result.rowCount ? c.json({ deleted: true }) : c.json({ error: 'not_found' }, 404)
})

app.post('/v1/billing/webhook', async c => {
  const raw = await c.req.text()
  const signature = c.req.header('x-shiv-signature') || ''
  if (!validHmac(raw, signature, env.paymentSecret)) return c.json({ error: 'invalid_signature' }, 401)
  let body: unknown
  try { body = JSON.parse(raw) } catch { return c.json({ error: 'invalid_json' }, 400) }
  const parsed = paymentEvent.safeParse(body)
  if (!parsed.success) return c.json({ error: 'invalid_event', issues: parsed.error.issues }, 400)
  const event = parsed.data
  const plan = await pool.query('select price_inr_monthly from plans where id = $1', [event.planId])
  if (!plan.rowCount || Number(plan.rows[0].price_inr_monthly) !== event.amountInr) return c.json({ error: 'amount_mismatch' }, 400)
  const client = await pool.connect()
  try {
    await client.query('begin')
    const seen = await client.query('insert into payment_events(event_id,provider,amount_inr,currency) values($1,$2,$3,$4) on conflict do nothing returning event_id', [event.eventId, event.provider, event.amountInr, event.currency])
    if (!seen.rowCount) {
      await client.query('rollback')
      return c.json({ accepted: true, duplicate: true })
    }
    await client.query(
      'insert into subscriptions(user_id,plan_id,provider_subscription_id,status,current_period_end) values($1,$2,$3,$4,$5) on conflict(provider_subscription_id) do update set plan_id=excluded.plan_id,status=excluded.status,current_period_end=excluded.current_period_end,updated_at=now()',
      [event.userId, event.planId, event.providerSubscriptionId, event.status, event.currentPeriodEnd]
    )
    await client.query('commit')
    return c.json({ accepted: true })
  } catch (error) {
    await client.query('rollback')
    throw error
  } finally { client.release() }
})

/** Razorpay adapter: verifies the raw body first, then normalizes only subscription state events. */
app.post('/v1/billing/razorpay/webhook', async c => {
  const raw = await c.req.text()
  if (!validHmac(raw, c.req.header('x-razorpay-signature') || '', env.razorpayWebhookSecret)) {
    return c.json({ error: 'invalid_signature' }, 401)
  }
  const eventId = c.req.header('x-razorpay-event-id')
  if (!eventId) return c.json({ error: 'missing_event_id' }, 400)
  let parsedBody: unknown
  try { parsedBody = JSON.parse(raw) } catch { return c.json({ error: 'invalid_json' }, 400) }
  const body = razorpayEvent.safeParse(parsedBody)
  if (!body.success) return c.json({ accepted: true, ignored: true })
  const eventName = body.data.event
  const entity = body.data.payload.subscription.entity
  const status = ({
    'subscription.authenticated': 'active',
    'subscription.activated': 'active',
    'subscription.charged': 'active',
    'subscription.pending': 'past_due',
    'subscription.halted': 'past_due',
    'subscription.cancelled': 'cancelled',
    'subscription.completed': 'expired'
  } as Record<string, 'active' | 'past_due' | 'cancelled' | 'expired'>)[eventName]
  if (!status) return c.json({ accepted: true, ignored: true })
  const planId = entity.plan_id === env.razorpayPlanShivPro ? 'shiv_pro' : entity.plan_id === env.razorpayPlanShivPlus ? 'shiv_plus' : null
  const userId = entity.notes?.shiv_user_id
  if (!planId || typeof userId !== 'string' || !/^[0-9a-f-]{36}$/i.test(userId)) return c.json({ error: 'unmapped_subscription' }, 400)
  const localPlan = await pool.query('select price_inr_monthly from plans where id = $1', [planId])
  if (!localPlan.rowCount) return c.json({ error: 'unknown_plan' }, 400)
  const currentEnd = typeof entity.current_end === 'number' ? new Date(entity.current_end * 1000).toISOString() : null
  const client = await pool.connect()
  try {
    await client.query('begin')
    const seen = await client.query('insert into payment_events(event_id,provider,amount_inr,currency) values($1,$2,$3,$4) on conflict do nothing returning event_id', [eventId, 'razorpay', Number(localPlan.rows[0].price_inr_monthly), 'INR'])
    if (!seen.rowCount) { await client.query('rollback'); return c.json({ accepted: true, duplicate: true }) }
    await client.query(
      'insert into subscriptions(user_id,plan_id,provider_subscription_id,status,current_period_end) values($1,$2,$3,$4,$5) on conflict(provider_subscription_id) do update set plan_id=excluded.plan_id,status=excluded.status,current_period_end=excluded.current_period_end,updated_at=now()',
      [userId, planId, entity.id, status, currentEnd]
    )
    await client.query('commit')
    return c.json({ accepted: true })
  } catch (error) { await client.query('rollback'); throw error } finally { client.release() }
})

serve({ fetch: app.fetch, port: env.port })

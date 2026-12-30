-- Shiv App Store — V1 Supabase schema
-- Auth: Supabase Auth (email + password). Admin role lives only in auth.users.raw_app_meta_data->>'role' = 'admin'.
-- Apply with: psql "$DATABASE_URL" -f schema.sql   (or the Supabase SQL editor)
-- V1 sells no paid plans: only the "free" plan is available. Pro/Plus rows stay dormant until the V2 billing upgrade.

create extension if not exists pgcrypto;

-- ---------------------------------------------------------------------------
-- Admin helper (reads the server-controlled JWT app_metadata, never user metadata)
-- ---------------------------------------------------------------------------
create or replace function public.is_admin()
returns boolean
language sql
stable
security definer
set search_path = public, pg_temp
as $$
  select coalesce((auth.jwt() -> 'app_metadata' ->> 'role') = 'admin', false);
$$;
revoke all on function public.is_admin() from public;
grant execute on function public.is_admin() to anon, authenticated;

-- ---------------------------------------------------------------------------
-- Profiles (1:1 with auth.users). Phone is a raw mobile number, WhatsApp style.
-- ---------------------------------------------------------------------------
create table if not exists public.profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  email text,
  display_name text not null default '',
  phone text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint profiles_phone_format check (phone is null or phone ~ '^[0-9]{7,15}$'),
  constraint profiles_display_name_length check (char_length(display_name) <= 80)
);
create unique index if not exists profiles_phone_unique on public.profiles (phone) where phone is not null;

create or replace function public.handle_new_user()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
  insert into public.profiles (id, email, display_name)
  values (new.id, new.email, coalesce(left(new.raw_user_meta_data ->> 'display_name', 80), ''))
  on conflict (id) do nothing;
  return new;
end;
$$;
drop trigger if exists on_auth_user_created on auth.users;
create trigger on_auth_user_created
  after insert on auth.users
  for each row execute function public.handle_new_user();

-- Look up a friend from a raw mobile number (digits) without exposing the whole profiles table.
create or replace function public.find_profile_by_phone(lookup text)
returns table(id uuid, display_name text, phone text)
language sql
stable
security definer
set search_path = public, pg_temp
as $$
  select p.id, p.display_name, p.phone
  from public.profiles p
  where p.phone is not null
    and p.phone = regexp_replace(coalesce(lookup, ''), '[^0-9]', '', 'g')
  limit 1;
$$;
revoke all on function public.find_profile_by_phone(text) from public;
grant execute on function public.find_profile_by_phone(text) to authenticated;

-- ---------------------------------------------------------------------------
-- Plans (V1: only "free" is available; paid plans reserved for V2)
-- ---------------------------------------------------------------------------
create table if not exists public.plans (
  id text primary key,
  name text not null,
  price_inr_monthly integer not null check (price_inr_monthly >= 0),
  description text not null,
  available boolean not null default false,
  sort_order integer not null default 0
);
insert into public.plans (id, name, price_inr_monthly, description, available, sort_order) values
  ('free', 'Spark Free', 0, 'Full Spark app, ShivAI, Spark App Store and assistant basics — free for everyone.', true, 0),
  ('shiv_pro', 'Shiv Pro', 400, 'Reserved for the V2 upgrade: higher usage limits and premium agent access.', false, 1),
  ('shiv_plus', 'Shiv Plus', 900, 'Reserved for the V2 upgrade: maximum usage limits and priority access.', false, 2)
on conflict (id) do update
  set name = excluded.name,
      price_inr_monthly = excluded.price_inr_monthly,
      description = excluded.description,
      available = excluded.available,
      sort_order = excluded.sort_order;

-- ---------------------------------------------------------------------------
-- Store apps
-- ---------------------------------------------------------------------------
create table if not exists public.apps (
  id uuid primary key default gen_random_uuid(),
  package_name text not null,
  name text not null,
  description text not null,
  version_name text not null,
  version_code bigint not null check (version_code > 0),
  download_url text not null check (download_url ~ '^https://'),
  sha256 char(64) not null check (sha256 ~ '^[a-f0-9]{64}$'),
  signing_certificate_sha256 char(64) not null check (signing_certificate_sha256 ~ '^[a-f0-9]{64}$'),
  size_bytes bigint not null check (size_bytes > 0),
  minimum_sdk integer not null default 24 check (minimum_sdk between 24 and 100),
  icon_url text check (icon_url is null or icon_url ~ '^https://'),
  changelog text not null default '',
  published boolean not null default false,
  created_by uuid references auth.users(id),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (package_name, version_code)
);

create or replace function public.touch_updated_at()
returns trigger language plpgsql as $$
begin
  new.updated_at = now();
  return new;
end;
$$;
drop trigger if exists apps_touch_updated_at on public.apps;
create trigger apps_touch_updated_at before update on public.apps
  for each row execute function public.touch_updated_at();
drop trigger if exists profiles_touch_updated_at on public.profiles;
create trigger profiles_touch_updated_at before update on public.profiles
  for each row execute function public.touch_updated_at();

-- ---------------------------------------------------------------------------
-- Billing (dormant in V1; server-side only via service role once V2 enables it)
-- ---------------------------------------------------------------------------
create table if not exists public.subscriptions (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  plan_id text not null references public.plans(id),
  provider_subscription_id text not null unique,
  status text not null check (status in ('active', 'past_due', 'cancelled', 'expired')),
  current_period_end timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.payment_events (
  event_id text primary key,
  provider text not null,
  amount_inr integer not null check (amount_inr > 0),
  currency char(3) not null check (currency = 'INR'),
  received_at timestamptz not null default now()
);

-- ---------------------------------------------------------------------------
-- Admin audit log
-- ---------------------------------------------------------------------------
create table if not exists public.admin_audit (
  id bigserial primary key,
  actor uuid references auth.users(id),
  action text not null,
  entity text not null,
  entity_id text,
  details jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now()
);

create or replace function public.audit_app_change()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  insert into public.admin_audit (actor, action, entity, entity_id)
  values (auth.uid(), tg_op, 'apps', coalesce(new.id, old.id)::text);
  return coalesce(new, old);
end;
$$;
drop trigger if exists apps_audit on public.apps;
create trigger apps_audit after insert or update or delete on public.apps
  for each row execute function public.audit_app_change();

-- ---------------------------------------------------------------------------
-- Row Level Security
-- ---------------------------------------------------------------------------
alter table public.profiles enable row level security;
alter table public.apps enable row level security;
alter table public.plans enable row level security;
alter table public.subscriptions enable row level security;
alter table public.payment_events enable row level security;
alter table public.admin_audit enable row level security;

-- profiles: own row (or admin). Never public.
drop policy if exists profiles_select on public.profiles;
create policy profiles_select on public.profiles for select to authenticated
  using (id = (select auth.uid()) or public.is_admin());
drop policy if exists profiles_insert on public.profiles;
create policy profiles_insert on public.profiles for insert to authenticated
  with check (id = (select auth.uid()));
drop policy if exists profiles_update on public.profiles;
create policy profiles_update on public.profiles for update to authenticated
  using (id = (select auth.uid()) or public.is_admin())
  with check (id = (select auth.uid()) or public.is_admin());
drop policy if exists profiles_delete on public.profiles;
create policy profiles_delete on public.profiles for delete to authenticated
  using (public.is_admin());

-- apps: public sees published rows, admins see and manage everything.
drop policy if exists apps_select on public.apps;
create policy apps_select on public.apps for select to anon, authenticated
  using (published = true or public.is_admin());
drop policy if exists apps_insert on public.apps;
create policy apps_insert on public.apps for insert to authenticated
  with check (public.is_admin());
drop policy if exists apps_update on public.apps;
create policy apps_update on public.apps for update to authenticated
  using (public.is_admin()) with check (public.is_admin());
drop policy if exists apps_delete on public.apps;
create policy apps_delete on public.apps for delete to authenticated
  using (public.is_admin());

-- plans: public sees available plans only; admins manage all.
drop policy if exists plans_select on public.plans;
create policy plans_select on public.plans for select to anon, authenticated
  using (available = true or public.is_admin());
drop policy if exists plans_insert on public.plans;
create policy plans_insert on public.plans for insert to authenticated
  with check (public.is_admin());
drop policy if exists plans_update on public.plans;
create policy plans_update on public.plans for update to authenticated
  using (public.is_admin()) with check (public.is_admin());
drop policy if exists plans_delete on public.plans;
create policy plans_delete on public.plans for delete to authenticated
  using (public.is_admin());

-- subscriptions: users read their own; clients never write.
drop policy if exists subscriptions_select on public.subscriptions;
create policy subscriptions_select on public.subscriptions for select to authenticated
  using (user_id = (select auth.uid()) or public.is_admin());

-- payment events: admins only.
drop policy if exists payment_events_select on public.payment_events;
create policy payment_events_select on public.payment_events for select to authenticated
  using (public.is_admin());

-- audit: admins only.
drop policy if exists admin_audit_select on public.admin_audit;
create policy admin_audit_select on public.admin_audit for select to authenticated
  using (public.is_admin());

-- ---------------------------------------------------------------------------
-- Grants (Data API access is explicit; consistent with disabling auto-grants)
-- ---------------------------------------------------------------------------
grant usage on schema public to anon, authenticated, service_role;
grant all on all tables in schema public to service_role;
grant all on all sequences in schema public to service_role;

revoke all on public.profiles, public.apps, public.plans, public.subscriptions, public.payment_events, public.admin_audit from anon, authenticated;

grant select on public.apps to anon, authenticated;
grant insert, update, delete on public.apps to authenticated;
grant select on public.plans to anon, authenticated;
grant insert, update, delete on public.plans to authenticated;
grant select, insert, update, delete on public.profiles to authenticated;
grant select on public.subscriptions to authenticated;
grant select on public.payment_events to authenticated;
grant select on public.admin_audit to authenticated;
grant usage, select on sequence public.admin_audit_id_seq to authenticated;

notify pgrst, 'reload schema';

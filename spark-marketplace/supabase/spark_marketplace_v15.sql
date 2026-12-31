-- Spark V1.5 — Multi-asset Shiv Marketplace + Mandatory Admin Review + Server-Verified Entitlements
-- Enforces strict RLS on every table. Admin privileges come EXCLUSIVELY from profiles.role = 'admin'.

-- 1. Ensure role column exists on profiles
alter table public.profiles
  add column if not exists role text not null default 'user'
  check (role in ('user', 'admin'));

-- Prevent ordinary users from ever escalating their own role via UPDATE
create or replace function public.prevent_role_escalation()
returns trigger
language plpgsql
security definer
set search_path = public, pg_temp
as $$
begin
  if new.role is distinct from old.role then
    if not exists (
      select 1 from public.profiles p
      where p.id = auth.uid() and p.role = 'admin'
    ) and current_setting('role', true) not in ('service_role', 'postgres') then
      raise exception 'Forbidden: only admin can change role';
    end if;
  end if;
  return new;
end;
$$;

drop trigger if exists trg_prevent_role_escalation on public.profiles;
create trigger trg_prevent_role_escalation
  before update on public.profiles
  for each row execute function public.prevent_role_escalation();

-- 2. Server-verified entitlements RPC (used by Android & Desktop clients)
create or replace function public.get_my_entitlements()
returns jsonb
language sql
stable
security definer
set search_path = public, pg_temp
as $$
  select jsonb_build_object(
    'user_id', p.id,
    'role', p.role,
    'is_admin', (p.role = 'admin'),
    'plan', case when p.role = 'admin' then 'admin_unlimited' else 'spark_free' end,
    'shivai_plus_unlocked', (p.role = 'admin'),
    'unlimited_usage', (p.role = 'admin'),
    'watermark_free', (p.role = 'admin')
  )
  from public.profiles p
  where p.id = auth.uid();
$$;
revoke all on function public.get_my_entitlements() from public;
grant execute on function public.get_my_entitlements() to authenticated;

-- 3. Multi-asset Shiv Marketplace table (all 9 types + mandatory pending_review workflow)
create table if not exists public.marketplace_assets (
  id uuid primary key default gen_random_uuid(),
  publisher_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
  publisher_name text not null default '' check (char_length(publisher_name) <= 80),
  asset_type text not null check (asset_type in (
    'app', 'plugin', 'skill', 'mcp', 'miniapp', 'tool', 'agent_persona', 'voice_pack', 'video'
  )),
  title text not null check (char_length(title) between 2 and 100),
  description text not null check (char_length(description) between 1 and 2000),
  version_name text not null default '1.0.0' check (char_length(version_name) between 1 and 40),
  download_url text not null check (download_url ~ '^https://'),
  preview_url text check (preview_url is null or preview_url ~ '^https://'),
  package_name text check (package_name is null or char_length(package_name) between 3 and 160),
  sha256 text check (sha256 is null or sha256 ~ '^[a-f0-9]{64}$'),
  signing_cert_sha256 text check (signing_cert_sha256 is null or signing_cert_sha256 ~ '^[a-f0-9]{64}$'),
  size_bytes bigint not null default 0 check (size_bytes between 0 and 2000000000),
  status text not null default 'pending_review' check (status in ('pending_review', 'approved', 'rejected')),
  published boolean not null default false,
  watermark_free boolean not null default false,
  reviewer_id uuid references auth.users(id) on delete set null,
  review_note text not null default '' check (char_length(review_note) <= 1000),
  reviewed_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create index if not exists marketplace_assets_public_idx on public.marketplace_assets (status, published, asset_type, created_at desc);
create index if not exists marketplace_assets_publisher_idx on public.marketplace_assets (publisher_id, created_at desc);

alter table public.marketplace_assets enable row level security;

-- Public & authenticated users see only approved + published assets
drop policy if exists marketplace_assets_public_select on public.marketplace_assets;
create policy marketplace_assets_public_select on public.marketplace_assets
  for select to anon, authenticated
  using (status = 'approved' and published = true);

-- Publishers can see their own submissions (any status)
drop policy if exists marketplace_assets_owner_select on public.marketplace_assets;
create policy marketplace_assets_owner_select on public.marketplace_assets
  for select to authenticated
  using (auth.uid() = publisher_id);

-- Admins see every submission (for review & testing)
drop policy if exists marketplace_assets_admin_select on public.marketplace_assets;
create policy marketplace_assets_admin_select on public.marketplace_assets
  for select to authenticated
  using (exists (select 1 from public.profiles p where p.id = auth.uid() and p.role = 'admin'));

-- Authenticated users can submit ONLY as pending_review & unpublished
drop policy if exists marketplace_assets_submit on public.marketplace_assets;
create policy marketplace_assets_submit on public.marketplace_assets
  for insert to authenticated
  with check (
    auth.uid() = publisher_id
    and status = 'pending_review'
    and published = false
    and reviewer_id is null
  );

-- Publishers can delete their own pending or rejected submissions
drop policy if exists marketplace_assets_owner_delete on public.marketplace_assets;
create policy marketplace_assets_owner_delete on public.marketplace_assets
  for delete to authenticated
  using (auth.uid() = publisher_id and status in ('pending_review', 'rejected'));

grant select on public.marketplace_assets to anon, authenticated;
grant insert, delete on public.marketplace_assets to authenticated;

-- 4. Admin-only review RPC (Approve or Decline with feedback note)
create or replace function public.review_marketplace_asset(
  p_asset_id uuid,
  p_decision text,
  p_note text default ''
)
returns public.marketplace_assets
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_row public.marketplace_assets;
begin
  if not exists (
    select 1 from public.profiles where id = auth.uid() and role = 'admin'
  ) then
    raise exception 'Forbidden: admin review access required';
  end if;

  if p_decision not in ('approved', 'rejected') then
    raise exception 'Invalid decision: use approved or rejected';
  end if;

  update public.marketplace_assets
  set
    status = p_decision,
    published = (p_decision = 'approved'),
    reviewer_id = auth.uid(),
    review_note = left(coalesce(p_note, ''), 1000),
    reviewed_at = now(),
    updated_at = now()
  where id = p_asset_id
  returning * into v_row;

  if not found then
    raise exception 'Asset not found';
  end if;

  return v_row;
end;
$$;
revoke all on function public.review_marketplace_asset(uuid, text, text) from public;
grant execute on function public.review_marketplace_asset(uuid, text, text) to authenticated;

-- 5. Confirm admin role for the founder account (if profile exists)
update public.profiles
set role = 'admin'
where lower(email) = 'shivamgupta.20ten@gmail.com';

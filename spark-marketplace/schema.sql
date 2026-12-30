create extension if not exists pgcrypto;

create table if not exists users (
  id uuid primary key default gen_random_uuid(),
  email text not null unique,
  role text not null default 'user' check (role in ('user', 'admin')),
  created_at timestamptz not null default now()
);

create table if not exists apps (
  id uuid primary key default gen_random_uuid(),
  package_name text not null,
  name text not null,
  description text not null,
  version_name text not null,
  version_code bigint not null check (version_code > 0),
  download_url text not null,
  sha256 char(64) not null check (sha256 ~ '^[a-f0-9]{64}$'),
  signing_certificate_sha256 char(64) not null check (signing_certificate_sha256 ~ '^[a-f0-9]{64}$'),
  size_bytes bigint not null check (size_bytes > 0),
  minimum_sdk integer not null default 24 check (minimum_sdk >= 24),
  published boolean not null default false,
  created_by uuid not null references users(id),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique(package_name, version_code)
);

create table if not exists plans (
  id text primary key,
  name text not null,
  price_inr_monthly integer not null check (price_inr_monthly > 0),
  description text not null
);

insert into plans(id, name, price_inr_monthly, description) values
  ('shiv_pro', 'Shiv Pro', 400, 'Higher usage limits and premium agent access'),
  ('shiv_plus', 'Shiv Plus', 900, 'Maximum usage limits and priority access')
on conflict (id) do update set name = excluded.name, price_inr_monthly = excluded.price_inr_monthly, description = excluded.description;

create table if not exists subscriptions (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id),
  plan_id text not null references plans(id),
  provider_subscription_id text not null unique,
  status text not null check (status in ('active', 'past_due', 'cancelled', 'expired')),
  current_period_end timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists payment_events (
  event_id text primary key,
  provider text not null,
  amount_inr integer not null check (amount_inr > 0),
  currency char(3) not null check (currency = 'INR'),
  received_at timestamptz not null default now()
);

alter table users enable row level security;
alter table apps enable row level security;
alter table plans enable row level security;
alter table subscriptions enable row level security;
alter table payment_events enable row level security;

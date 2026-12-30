-- Spark V1.1 — Agent-to-Agent, Device-to-Device Sync, and Assistant-to-Assistant (Spark ID) schema
-- Every table enforces strict Row Level Security (RLS). Remote messages are data only; never execute remote tool calls.

create table if not exists public.spark_devices (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  device_name text not null check (char_length(device_name) between 1 and 80),
  platform text not null check (platform in ('android', 'linux', 'windows', 'macos', 'web')),
  capabilities jsonb not null default '[]'::jsonb,
  last_seen_at timestamptz not null default now(),
  created_at timestamptz not null default now()
);
create index if not exists spark_devices_user_idx on public.spark_devices (user_id, last_seen_at desc);

alter table public.spark_devices enable row level security;
drop policy if exists spark_devices_owner_all on public.spark_devices;
create policy spark_devices_owner_all on public.spark_devices
  for all to authenticated
  using (auth.uid() = user_id)
  with check (auth.uid() = user_id);
grant select, insert, update, delete on public.spark_devices to authenticated;

create table if not exists public.spark_sync_events (
  id bigserial primary key,
  user_id uuid not null references auth.users(id) on delete cascade,
  device_id uuid references public.spark_devices(id) on delete set null,
  entity_type text not null check (char_length(entity_type) between 1 and 40),
  entity_id text not null check (char_length(entity_id) between 1 and 120),
  payload jsonb not null default '{}'::jsonb,
  deleted boolean not null default false,
  created_at timestamptz not null default now()
);
create index if not exists spark_sync_events_user_id_idx on public.spark_sync_events (user_id, id asc);

alter table public.spark_sync_events enable row level security;
drop policy if exists spark_sync_events_owner_select on public.spark_sync_events;
create policy spark_sync_events_owner_select on public.spark_sync_events
  for select to authenticated using (auth.uid() = user_id);
drop policy if exists spark_sync_events_owner_insert on public.spark_sync_events;
create policy spark_sync_events_owner_insert on public.spark_sync_events
  for insert to authenticated with check (auth.uid() = user_id);
grant select, insert on public.spark_sync_events to authenticated;
grant usage, select on sequence public.spark_sync_events_id_seq to authenticated;

create table if not exists public.spark_a2a_contacts (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null references auth.users(id) on delete cascade,
  contact_user_id uuid references auth.users(id) on delete cascade,
  contact_phone text not null check (contact_phone ~ '^[0-9]{7,15}$'),
  contact_name text not null default '' check (char_length(contact_name) <= 80),
  policy text not null default 'ask' check (policy in ('ask', 'auto', 'blocked')),
  status text not null default 'accepted' check (status in ('pending', 'accepted', 'blocked')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (owner_id, contact_phone)
);
create index if not exists spark_a2a_contacts_owner_idx on public.spark_a2a_contacts (owner_id, created_at desc);

alter table public.spark_a2a_contacts enable row level security;
drop policy if exists spark_a2a_contacts_select on public.spark_a2a_contacts;
create policy spark_a2a_contacts_select on public.spark_a2a_contacts
  for select to authenticated using (auth.uid() = owner_id or auth.uid() = contact_user_id);
drop policy if exists spark_a2a_contacts_insert on public.spark_a2a_contacts;
create policy spark_a2a_contacts_insert on public.spark_a2a_contacts
  for insert to authenticated with check (auth.uid() = owner_id);
drop policy if exists spark_a2a_contacts_update on public.spark_a2a_contacts;
create policy spark_a2a_contacts_update on public.spark_a2a_contacts
  for update to authenticated using (auth.uid() = owner_id) with check (auth.uid() = owner_id);
drop policy if exists spark_a2a_contacts_delete on public.spark_a2a_contacts;
create policy spark_a2a_contacts_delete on public.spark_a2a_contacts
  for delete to authenticated using (auth.uid() = owner_id);
grant select, insert, update, delete on public.spark_a2a_contacts to authenticated;

create table if not exists public.spark_a2a_messages (
  id uuid primary key default gen_random_uuid(),
  thread_id uuid not null default gen_random_uuid(),
  sender_user_id uuid not null references auth.users(id) on delete cascade,
  recipient_user_id uuid not null references auth.users(id) on delete cascade,
  sender_device_id uuid references public.spark_devices(id) on delete set null,
  from_agent text not null default 'Spark Assistant' check (char_length(from_agent) between 1 and 60),
  to_agent text not null default 'Spark Assistant' check (char_length(to_agent) between 1 and 60),
  body text not null check (char_length(body) between 1 and 4000),
  status text not null default 'sent' check (status in ('sent', 'delivered', 'read', 'replied')),
  created_at timestamptz not null default now()
);
create index if not exists spark_a2a_messages_participants_idx on public.spark_a2a_messages (recipient_user_id, created_at desc);
create index if not exists spark_a2a_messages_sender_idx on public.spark_a2a_messages (sender_user_id, created_at desc);

alter table public.spark_a2a_messages enable row level security;
drop policy if exists spark_a2a_messages_select on public.spark_a2a_messages;
create policy spark_a2a_messages_select on public.spark_a2a_messages
  for select to authenticated
  using (auth.uid() = sender_user_id or auth.uid() = recipient_user_id);
drop policy if exists spark_a2a_messages_insert on public.spark_a2a_messages;
create policy spark_a2a_messages_insert on public.spark_a2a_messages
  for insert to authenticated
  with check (
    auth.uid() = sender_user_id
    and not exists (
      select 1 from public.spark_a2a_contacts c
      where c.owner_id = recipient_user_id
        and c.contact_user_id = auth.uid()
        and c.policy = 'blocked'
    )
  );
drop policy if exists spark_a2a_messages_update_recipient on public.spark_a2a_messages;
create policy spark_a2a_messages_update_recipient on public.spark_a2a_messages
  for update to authenticated
  using (auth.uid() = recipient_user_id)
  with check (auth.uid() = recipient_user_id);
grant select, insert, update on public.spark_a2a_messages to authenticated;
revoke all on public.spark_devices, public.spark_sync_events, public.spark_a2a_contacts, public.spark_a2a_messages from anon, public;

-- Look up a friend by raw mobile Spark ID (digits only)
create or replace function public.lookup_spark_contact(lookup_phone text)
returns table(id uuid, display_name text, phone text)
language sql
stable
security definer
set search_path = public, pg_temp
as $$
  select p.id, p.display_name, p.phone
  from public.profiles p
  where p.phone is not null
    and p.phone = regexp_replace(coalesce(lookup_phone, ''), '[^0-9]', '', 'g')
  limit 1;
$$;
revoke all on function public.lookup_spark_contact(text) from public;
grant execute on function public.lookup_spark_contact(text) to authenticated;

-- Enable Realtime publication where supported
do $$
begin
  begin
    alter publication supabase_realtime add table public.spark_sync_events;
  exception when duplicate_object then null;
  end;
  begin
    alter publication supabase_realtime add table public.spark_a2a_messages;
  exception when duplicate_object then null;
  end;
end $$;

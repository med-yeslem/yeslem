-- Beyond Dynamic Stream Resolver & Smart Channel Management Schema
-- Extends existing CMS channels/sources with multi-server health, cooldowns, shared resolved playback,
-- coalesced refresh job locking, refresh history audit logs, and bulk M3U import summaries.

alter table if exists public.beyond_managed_channel_sources
  add column if not exists source_kind text not null default 'DIRECT_STREAM',
  add column if not exists auto_fallback_enabled boolean not null default true,
  add column if not exists requires_user_session boolean not null default false,
  add column if not exists last_success_at timestamptz,
  add column if not exists last_failure_at timestamptz,
  add column if not exists consecutive_failures integer not null default 0,
  add column if not exists cooldown_until timestamptz,
  add column if not exists needs_refresh boolean not null default false,
  add column if not exists retry_limit integer not null default 3,
  add column if not exists extraction_adapter text not null default 'AUTO';

create table if not exists public.beyond_resolved_playbacks (
  server_id uuid primary key references public.beyond_managed_channel_sources(id) on delete cascade,
  channel_id uuid not null references public.beyond_managed_channels(id) on delete cascade,
  resolved_url text not null,
  resolved_audio_url text not null default '',
  stream_format text not null default 'HLS',
  player_type text not null default 'NATIVE', -- NATIVE | WEB
  headers_json jsonb not null default '{}'::jsonb,
  tracks_json jsonb not null default '[]'::jsonb,
  resolution_adapter text not null default 'DIRECT',
  http_status integer,
  latency_ms integer,
  expires_at timestamptz,
  validated_at timestamptz not null default now(),
  is_valid boolean not null default true,
  metadata_json jsonb not null default '{}'::jsonb,
  updated_at timestamptz not null default now()
);

create index if not exists idx_beyond_resolved_playbacks_channel
  on public.beyond_resolved_playbacks(channel_id, is_valid, expires_at);

create table if not exists public.beyond_refresh_jobs (
  id uuid primary key default gen_random_uuid(),
  server_id uuid not null references public.beyond_managed_channel_sources(id) on delete cascade,
  channel_id uuid not null references public.beyond_managed_channels(id) on delete cascade,
  status text not null default 'PENDING'
    check (status in ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'COOLDOWN_SKIPPED')),
  trigger_type text not null default 'USER_RETRY',
  requested_by text not null default 'anonymous',
  waiter_count integer not null default 1,
  attempt_count integer not null default 1,
  locked_until timestamptz not null default (now() + interval '30 seconds'),
  error_message text,
  created_at timestamptz not null default now(),
  started_at timestamptz,
  finished_at timestamptz
);

-- Guarantees at most ONE active PENDING or RUNNING job per server at any instant
create unique index if not exists idx_beyond_refresh_jobs_active_server
  on public.beyond_refresh_jobs(server_id)
  where status in ('PENDING', 'RUNNING');

create index if not exists idx_beyond_refresh_jobs_recent
  on public.beyond_refresh_jobs(channel_id, created_at desc);

create table if not exists public.beyond_refresh_history (
  id uuid primary key default gen_random_uuid(),
  server_id uuid not null references public.beyond_managed_channel_sources(id) on delete cascade,
  channel_id uuid not null references public.beyond_managed_channels(id) on delete cascade,
  job_id uuid references public.beyond_refresh_jobs(id) on delete set null,
  trigger_type text not null default 'USER_RETRY',
  adapter_name text not null default 'AUTO',
  outcome text not null check (outcome in ('SUCCEEDED', 'FAILED', 'COOLDOWN_SKIPPED')),
  http_status integer,
  latency_ms integer,
  resolved_format text,
  expires_at timestamptz,
  error_message text,
  created_at timestamptz not null default now()
);

create index if not exists idx_beyond_refresh_history_recent
  on public.beyond_refresh_history(server_id, created_at desc);

create index if not exists idx_beyond_refresh_history_channel_recent
  on public.beyond_refresh_history(channel_id, created_at desc);

create table if not exists public.beyond_playlist_imports (
  id uuid primary key default gen_random_uuid(),
  playlist_id uuid references public.playlists(id) on delete set null,
  file_name text not null default '',
  imported_by text not null default 'admin',
  total_entries integer not null default 0,
  imported_channels integer not null default 0,
  grouped_channels integer not null default 0,
  server_variants_count integer not null default 0,
  duplicate_count integer not null default 0,
  rejected_count integer not null default 0,
  summary_json jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now()
);

-- Atomic job lock & waiter coalescing RPC
create or replace function public.beyond_enqueue_or_join_refresh(
  p_server_id uuid,
  p_channel_id uuid,
  p_requested_by text default 'client',
  p_trigger_type text default 'USER_RETRY',
  p_cooldown_seconds integer default 12
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_now timestamptz := now();
  v_cooldown timestamptz;
  v_job public.beyond_refresh_jobs%rowtype;
  v_inserted_id uuid;
begin
  -- Release stale locks (older than locked_until) so stuck jobs cannot wedge recovery
  update public.beyond_refresh_jobs
  set status = 'FAILED',
      error_message = 'Refresh lock expired before completion',
      finished_at = v_now
  where server_id = p_server_id
    and status in ('PENDING', 'RUNNING')
    and locked_until < v_now;

  -- Check if an active job already exists for this server
  select * into v_job
  from public.beyond_refresh_jobs
  where server_id = p_server_id
    and status in ('PENDING', 'RUNNING')
  limit 1;

  if found then
    update public.beyond_refresh_jobs
    set waiter_count = waiter_count + 1
    where id = v_job.id
    returning * into v_job;

    return jsonb_build_object(
      'action', 'JOINED_ACTIVE',
      'job_id', v_job.id,
      'status', v_job.status,
      'waiter_count', v_job.waiter_count
    );
  end if;

  -- Enforce cooldown on automated / rapid repeat retries unless explicit admin test/refresh
  if p_trigger_type not in ('ADMIN_FORCE', 'ADMIN_TEST') then
    select cooldown_until into v_cooldown
    from public.beyond_managed_channel_sources
    where id = p_server_id;

    if v_cooldown is not null and v_cooldown > v_now then
      return jsonb_build_object(
        'action', 'COOLDOWN_ACTIVE',
        'cooldown_until', v_cooldown
      );
    end if;
  end if;

  -- Attempt atomic lock creation under unique partial index idx_beyond_refresh_jobs_active_server
  insert into public.beyond_refresh_jobs (
    server_id,
    channel_id,
    status,
    trigger_type,
    requested_by,
    waiter_count,
    attempt_count,
    locked_until,
    started_at
  )
  values (
    p_server_id,
    p_channel_id,
    'RUNNING',
    coalesce(nullif(trim(p_trigger_type), ''), 'USER_RETRY'),
    coalesce(nullif(trim(p_requested_by), ''), 'client'),
    1,
    1,
    v_now + interval '25 seconds',
    v_now
  )
  on conflict (server_id) where (status in ('PENDING', 'RUNNING'))
  do nothing
  returning id into v_inserted_id;

  if v_inserted_id is null then
    -- Race won by concurrent caller; join active job
    select * into v_job
    from public.beyond_refresh_jobs
    where server_id = p_server_id
      and status in ('PENDING', 'RUNNING')
    limit 1;

    if found then
      update public.beyond_refresh_jobs
      set waiter_count = waiter_count + 1
      where id = v_job.id
      returning * into v_job;
      return jsonb_build_object(
        'action', 'JOINED_ACTIVE',
        'job_id', v_job.id,
        'status', v_job.status,
        'waiter_count', v_job.waiter_count
      );
    end if;
  end if;

  return jsonb_build_object(
    'action', 'ACQUIRED_LOCK',
    'job_id', v_inserted_id,
    'status', 'RUNNING',
    'cooldown_seconds', greatest(5, coalesce(p_cooldown_seconds, 12))
  );
end;
$$;

-- RLS policies
alter table public.beyond_resolved_playbacks enable row level security;
alter table public.beyond_refresh_jobs enable row level security;
alter table public.beyond_refresh_history enable row level security;
alter table public.beyond_playlist_imports enable row level security;

drop policy if exists "Public read valid resolved playbacks" on public.beyond_resolved_playbacks;
create policy "Public read valid resolved playbacks"
  on public.beyond_resolved_playbacks
  for select
  using (
    is_valid = true
    and exists (
      select 1
      from public.beyond_managed_channels ch
      where ch.id = channel_id
        and ch.is_published = true
        and ch.is_enabled = true
    )
  );

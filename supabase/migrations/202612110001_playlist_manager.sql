-- Beyond Centralized Playlist Manager schema, indexes, buckets, and RLS policies.

create table if not exists public.playlists (
  id uuid primary key default gen_random_uuid(),
  name text not null,
  description text not null default '',
  logo_url text not null default '',
  category text not null default 'General',
  is_active boolean not null default true,
  is_published boolean not null default false,
  source_file_url text not null default '',
  relay_base_url text not null default '',
  channel_count integer not null default 0,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.playlist_channels (
  id uuid primary key default gen_random_uuid(),
  playlist_id uuid not null references public.playlists(id) on delete cascade,
  channel_name text not null,
  stream_url text not null,
  relay_url text not null default '',
  logo_url text not null default '',
  category text not null default 'General',
  stream_format text not null default 'HLS',
  tvg_id text not null default '',
  user_agent text not null default '',
  referer text not null default '',
  channel_order integer not null default 0,
  is_active boolean not null default true,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create index if not exists playlists_pub_active_idx
  on public.playlists (is_published, is_active, updated_at desc);

create index if not exists playlist_channels_list_idx
  on public.playlist_channels (playlist_id, is_active, channel_order, channel_name);

create index if not exists playlist_channels_cat_idx
  on public.playlist_channels (playlist_id, category);

-- Ensure public cms-media bucket exists for playlist cover logos
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values (
  'cms-media',
  'cms-media',
  true,
  5242880,
  array['image/jpeg', 'image/png', 'image/webp']
)
on conflict (id) do update
set public = excluded.public,
    file_size_limit = excluded.file_size_limit,
    allowed_mime_types = excluded.allowed_mime_types;

drop policy if exists "Public read access for cms-media" on storage.objects;
create policy "Public read access for cms-media"
  on storage.objects
  for select
  using (bucket_id = 'cms-media');

-- Private bucket for uploaded raw .m3u / .m3u8 source files (accessed via service_role in beyond-admin-api)
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values (
  'playlist-files',
  'playlist-files',
  false,
  5242880,
  array[
    'audio/x-mpegurl',
    'application/vnd.apple.mpegurl',
    'application/x-mpegurl',
    'text/plain',
    'application/octet-stream'
  ]
)
on conflict (id) do update
set public = excluded.public,
    file_size_limit = excluded.file_size_limit,
    allowed_mime_types = excluded.allowed_mime_types;

alter table public.playlists enable row level security;
alter table public.playlist_channels enable row level security;

drop policy if exists "Public read published active playlists" on public.playlists;
create policy "Public read published active playlists"
  on public.playlists
  for select
  using (is_published = true and is_active = true);

drop policy if exists "Public read published active playlist channels" on public.playlist_channels;
create policy "Public read published active playlist channels"
  on public.playlist_channels
  for select
  using (
    is_active = true
    and exists (
      select 1
      from public.playlists p
      where p.id = playlist_id
        and p.is_published = true
        and p.is_active = true
    )
  );

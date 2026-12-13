-- Add player_type, import_status, and status_reason to playlist_channels so Native (Media3) and Web Player channels coexist.

alter table if exists public.playlist_channels
  add column if not exists player_type text not null default 'NATIVE',
  add column if not exists import_status text not null default 'DIRECT_STREAM',
  add column if not exists status_reason text not null default '';

do $$
begin
  if not exists (
    select 1
    from pg_constraint
    where conname = 'playlist_channels_player_type_check'
  ) then
    alter table public.playlist_channels
      add constraint playlist_channels_player_type_check
      check (player_type in ('NATIVE', 'WEB'));
  end if;
end $$;

-- Add audio_stream_url to playlist_channels so separate video + audio tracks can be mixed into one channel.

alter table if exists public.playlist_channels
  add column if not exists audio_stream_url text not null default '';

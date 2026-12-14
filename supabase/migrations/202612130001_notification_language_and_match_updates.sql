-- Store user preferred notification language (en / ar / fr) and enable live match updates by default.

alter table public.beyond_notification_preferences
  add column if not exists preferred_language text not null default 'en'
  check (preferred_language in ('en', 'ar', 'fr'));

alter table public.beyond_device_tokens
  add column if not exists preferred_language text not null default 'en'
  check (preferred_language in ('en', 'ar', 'fr'));

alter table public.beyond_notification_preferences
  alter column live_goals_cards set default true;

alter table public.beyond_notification_preferences
  alter column live_halftime_fulltime set default true;

update public.beyond_notification_preferences
set
  live_goals_cards = true,
  live_halftime_fulltime = true
where live_goals_cards = false
   or live_halftime_fulltime = false;

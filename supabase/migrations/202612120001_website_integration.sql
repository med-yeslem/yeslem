-- Additive migration: Beyond Live Website Integration & independent Native Live TV toggle.

alter table public.beyond_global_config
  add column if not exists native_live_enabled boolean not null default true,
  add column if not exists website_integration_config jsonb not null default '{
    "enabled": false,
    "native_live_tv_enabled": true,
    "website_url": "",
    "display_name": "",
    "logo_url": "",
    "fg_code": "",
    "share_fg_code_with_users": true,
    "allow_user_fg_code": false,
    "ad_block_enabled": true,
    "popup_block_enabled": true,
    "updated_at": ""
  }'::jsonb;

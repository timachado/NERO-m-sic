create table public.nero_ad_campaigns_v1 (
  id bigint generated always as identity primary key,
  advertiser text not null check (char_length(btrim(advertiser)) between 1 and 80),
  headline text not null check (char_length(btrim(headline)) between 1 and 110),
  body text not null check (char_length(btrim(body)) between 1 and 240),
  cta text not null default 'Saiba mais' check (char_length(btrim(cta)) between 1 and 32),
  destination_url text not null check (char_length(destination_url) <= 500 and destination_url ~ '^https://[A-Za-z0-9][A-Za-z0-9.-]+\.[A-Za-z]{2,}([/?#:]|$)' and destination_url !~ '[[:space:]]'),
  enabled boolean not null default false,
  priority integer not null default 0 check (priority between 0 and 1000),
  starts_at timestamptz not null default now(),
  ends_at timestamptz not null,
  check (ends_at > starts_at)
);
comment on table public.nero_ad_campaigns_v1 is 'Public read-only active direct advertising campaigns for the NERO Free feed. Managed only by trusted backend administrators. No user or impression data.';
alter table public.nero_ad_campaigns_v1 enable row level security;
revoke all on table public.nero_ad_campaigns_v1 from public, anon, authenticated;
revoke all on sequence public.nero_ad_campaigns_v1_id_seq from public, anon, authenticated;
grant select on table public.nero_ad_campaigns_v1 to anon, authenticated;
grant select, insert, update, delete on table public.nero_ad_campaigns_v1 to service_role;
grant usage, select on sequence public.nero_ad_campaigns_v1_id_seq to service_role;
create policy nero_ads_read_active_only on public.nero_ad_campaigns_v1 for select to anon, authenticated
using (enabled and starts_at <= now() and ends_at > now());
create index nero_ads_active_priority_idx on public.nero_ad_campaigns_v1(priority desc, starts_at desc, id) where enabled;
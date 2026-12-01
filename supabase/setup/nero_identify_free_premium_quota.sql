-- Applied and verified in production. Free: 3; Premium: 10 cumulative attempts.
-- Global 200 and 15-second cooldown remain. No quota resets or billing changes.
CREATE OR REPLACE FUNCTION public.nero_identify_reserve_pilot(p_user uuid)
 RETURNS boolean
 LANGUAGE plpgsql
 SET search_path TO ''
AS $function$
declare
  total integer;
  account_used integer;
  last_at timestamptz;
  account_limit integer;
  is_premium boolean;
begin
  if p_user is null then return false; end if;
  select used into total from public.nero_identify_pilot_budget where singleton for update;
  if total is null or total >= 200 then return false; end if;
  select (
    exists(select 1 from public.nero_account_plan_v1 p
      where p.owner=p_user and not coalesce(p.revoked,false)
        and (p.trial_started_at is null or p.trial_started_at<=now())
        and (p.valid_until>now() or (p.renewal_failed and p.grace_until>now())))
    or exists(select 1 from nero_identity_private.manual_entitlement_v1 g
      where g.owner=p_user and g.revoked_at is null and g.granted_at<=now()
        and (g.valid_until is null or g.valid_until>now()))
  ) into is_premium;
  account_limit := case when is_premium then 10 else 3 end;
  select used,last_attempt into account_used,last_at from public.nero_identify_pilot_usage where user_id=p_user;
  if coalesce(account_used,0)>=account_limit or (last_at is not null and last_at > clock_timestamp() - interval '15 seconds') then return false; end if;
  insert into public.nero_identify_pilot_usage(user_id,used,last_attempt) values(p_user,1,clock_timestamp())
  on conflict(user_id) do update set used=public.nero_identify_pilot_usage.used+1,last_attempt=clock_timestamp();
  update public.nero_identify_pilot_budget set used=used+1 where singleton;
  return true;
end;
$function$;
revoke all on function public.nero_identify_reserve_pilot(uuid) from public, anon, authenticated;
grant execute on function public.nero_identify_reserve_pilot(uuid) to service_role;

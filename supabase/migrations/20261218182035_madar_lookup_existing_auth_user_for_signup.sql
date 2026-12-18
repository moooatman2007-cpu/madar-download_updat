create or replace function public.lookup_madar_auth_user_by_email_v1(
  p_email text
)
returns table (
  user_id uuid,
  email text,
  email_confirmed_at timestamptz,
  user_metadata jsonb,
  app_metadata jsonb
)
language sql
stable
security definer
set search_path = ''
as $function$
  select
    u.id,
    u.email,
    u.email_confirmed_at,
    u.raw_user_meta_data,
    u.raw_app_meta_data
  from auth.users u
  where lower(u.email) = lower(p_email)
  order by u.created_at desc
  limit 2;
$function$;

revoke all on function public.lookup_madar_auth_user_by_email_v1(text)
  from public, anon, authenticated;
grant execute on function public.lookup_madar_auth_user_by_email_v1(text)
  to service_role;

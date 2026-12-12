-- Durable, throttled reconciliation of WAHA message acknowledgements.
begin;

alter table public.notification_delivery_attempts
  add column if not exists ack_last_checked_at timestamptz;

create index if not exists idx_notification_attempt_ack_reconcile
on public.notification_delivery_attempts (ack_last_checked_at, created_at)
where provider_status = 'SENT'
  and reconciliation_status = 'CONFIRMED_SENT'
  and provider_message_id is not null
  and (provider_ack is null or provider_ack in (0, 1));

create or replace function public.claim_notification_ack_reconciliation_candidates_v1(
  p_teacher_id uuid default null,
  p_limit integer default 10
)
returns table (
  attempt_id uuid,
  teacher_id uuid,
  session_name text,
  provider_message_id text
)
language plpgsql
security definer
set search_path = public, pg_temp
as $function$
begin
  return query
  with candidates as (
    select a.attempt_id
    from public.notification_delivery_attempts a
    join public.teacher_whatsapp_sessions s
      on s.teacher_id = a.teacher_id
     and s.status in ('CONNECTED', 'WORKING')
    where a.provider_status = 'SENT'
      and a.reconciliation_status = 'CONFIRMED_SENT'
      and a.provider_message_id is not null
      and (a.provider_ack is null or a.provider_ack in (0, 1))
      and a.created_at >= now() - interval '30 days'
      and (a.ack_last_checked_at is null or a.ack_last_checked_at < now() - interval '5 minutes')
      and (p_teacher_id is null or a.teacher_id = p_teacher_id)
    order by coalesce(a.ack_last_checked_at, a.created_at), a.created_at
    limit greatest(1, least(coalesce(p_limit, 10), 25))
    for update of a skip locked
  ),
  updated as (
    update public.notification_delivery_attempts a
    set ack_last_checked_at = now()
    from candidates c
    where a.attempt_id = c.attempt_id
    returning a.attempt_id, a.teacher_id, a.provider_message_id
  )
  select u.attempt_id, u.teacher_id, s.session_name, u.provider_message_id
  from updated u
  join public.teacher_whatsapp_sessions s on s.teacher_id = u.teacher_id
  order by u.attempt_id;
end;
$function$;

revoke all on function public.claim_notification_ack_reconciliation_candidates_v1(uuid, integer)
  from public, anon, authenticated;
grant execute on function public.claim_notification_ack_reconciliation_candidates_v1(uuid, integer)
  to service_role;

commit;

-- RECONSTRUCTION SNAPSHOT ONLY — NOT THE ORIGINAL MIGRATION SOURCE.
-- Read-only reverse engineering from the live production database on 12 December 2026.
-- Supabase project: oknpfsvmopdsgsfbbdcs
-- The migration history stores version/name metadata, not the historical SQL payload.
-- This current-state snapshot is not byte-identical evidence of what was executed at
-- the historical migration version. It must NEVER be applied to any database.
-- This file intentionally lives outside supabase/migrations/.

-- Related registered production migration:
-- 20261208180740_waha_trigger_function_privileges
--
-- Current live ACL for the WAHA acknowledgement trigger function:
-- {postgres=X/postgres,service_role=X/postgres}
-- The statements below reproduce that observed current privilege posture; they are
-- not proven to be the exact statements from the historical migration.
revoke all on function public.attach_buffered_waha_ack_to_attempt()
  from public, anon, authenticated;
grant execute on function public.attach_buffered_waha_ack_to_attempt()
  to service_role;

-- Current function body, captured for context:
CREATE OR REPLACE FUNCTION public.attach_buffered_waha_ack_to_attempt()
 RETURNS trigger
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
declare
  v_ack smallint;
  v_ack_name text;
  v_session_name text;
begin
  if new.provider_message_id is null or btrim(new.provider_message_id) = '' then
    return new;
  end if;

  select s.session_name into v_session_name
  from public.teacher_whatsapp_sessions s
  where s.teacher_id = new.teacher_id
  limit 1;

  if v_session_name is null then
    return new;
  end if;

  select b.provider_ack, b.provider_ack_name
    into v_ack, v_ack_name
  from public.waha_notification_message_ack_buffer b
  where b.teacher_id = new.teacher_id
    and b.session_name = v_session_name
    and b.provider_message_id = new.provider_message_id
    and b.expires_at > now()
  limit 1;

  if v_ack is not null then
    update public.notification_delivery_attempts a
    set provider_ack = case
          when v_ack = -1 and coalesce(a.provider_ack, -2) < 2 then v_ack
          when a.provider_ack is null or v_ack > a.provider_ack then v_ack
          else a.provider_ack
        end,
        provider_ack_name = case
          when v_ack = -1 and coalesce(a.provider_ack, -2) < 2 then v_ack_name
          when a.provider_ack is null or v_ack > a.provider_ack then v_ack_name
          else a.provider_ack_name
        end,
        device_delivered_at = case
          when v_ack >= 2 then coalesce(a.device_delivered_at, now())
          else a.device_delivered_at
        end,
        recipient_read_at = case
          when v_ack >= 3 then coalesce(a.recipient_read_at, now())
          else a.recipient_read_at
        end,
        updated_at = now()
    where a.attempt_id = new.attempt_id;

    delete from public.waha_notification_message_ack_buffer b
    where b.teacher_id = new.teacher_id
      and b.session_name = v_session_name
      and b.provider_message_id = new.provider_message_id;
  end if;

  return new;
end;
$function$


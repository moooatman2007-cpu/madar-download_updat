-- Keep the textual WAHA acknowledgement name in sync with numeric ACK priority.
begin;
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
;
CREATE OR REPLACE FUNCTION public.record_waha_message_ack_v1(p_session_name text, p_provider_message_id text, p_ack integer, p_ack_name text DEFAULT NULL::text)
 RETURNS jsonb
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
declare
  v_teacher_id uuid;
  v_updated integer := 0;
  v_ack_name text := nullif(btrim(coalesce(p_ack_name, '')), '');
begin
  if p_session_name is null or btrim(p_session_name) = ''
     or p_provider_message_id is null or btrim(p_provider_message_id) = ''
     or p_ack is null or p_ack < -1 or p_ack > 4 then
    raise exception 'Invalid WAHA acknowledgement payload' using errcode = '22023';
  end if;

  select s.teacher_id into v_teacher_id
  from public.teacher_whatsapp_sessions s
  where s.session_name = p_session_name
  limit 1;

  if v_teacher_id is null then
    raise exception 'Unknown WAHA session' using errcode = 'P0002';
  end if;

  delete from public.waha_notification_message_ack_buffer
  where expires_at <= now();

  update public.notification_delivery_attempts a
  set provider_ack = case
        when p_ack = -1 and coalesce(a.provider_ack, -2) < 2 then p_ack::smallint
        when a.provider_ack is null or p_ack > a.provider_ack then p_ack::smallint
        else a.provider_ack
      end,
      provider_ack_name = case
        when p_ack = -1 and coalesce(a.provider_ack, -2) < 2 then v_ack_name
        when a.provider_ack is null or p_ack > a.provider_ack then v_ack_name
        else a.provider_ack_name
      end,
      device_delivered_at = case
        when p_ack >= 2 then coalesce(a.device_delivered_at, now())
        else a.device_delivered_at
      end,
      recipient_read_at = case
        when p_ack >= 3 then coalesce(a.recipient_read_at, now())
        else a.recipient_read_at
      end,
      updated_at = now()
  where a.teacher_id = v_teacher_id
    and a.provider_message_id = p_provider_message_id;

  get diagnostics v_updated = row_count;

  if v_updated = 0 then
    insert into public.waha_notification_message_ack_buffer (
      teacher_id, session_name, provider_message_id, provider_ack,
      provider_ack_name, first_seen_at, updated_at, expires_at
    )
    values (
      v_teacher_id, p_session_name, p_provider_message_id, p_ack::smallint,
      v_ack_name, now(), now(), now() + interval '10 minutes'
    )
    on conflict (teacher_id, session_name, provider_message_id)
    do update set
      provider_ack = case
        when excluded.provider_ack = -1 and waha_notification_message_ack_buffer.provider_ack < 2
          then excluded.provider_ack
        when excluded.provider_ack > waha_notification_message_ack_buffer.provider_ack
          then excluded.provider_ack
        else waha_notification_message_ack_buffer.provider_ack
      end,
      provider_ack_name = case
        when excluded.provider_ack = -1 and waha_notification_message_ack_buffer.provider_ack < 2
          then excluded.provider_ack_name
        when excluded.provider_ack > waha_notification_message_ack_buffer.provider_ack
          then excluded.provider_ack_name
        else waha_notification_message_ack_buffer.provider_ack_name
      end,
      updated_at = now(),
      expires_at = now() + interval '10 minutes';
  end if;

  return jsonb_build_object(
    'ok', true,
    'matched_attempts', v_updated,
    'buffered', v_updated = 0,
    'ack', p_ack,
    'ack_name', v_ack_name
  );
end;
$function$
;
revoke all on function public.record_waha_message_ack_v1(text, text, integer, text) from public, anon, authenticated;
grant execute on function public.record_waha_message_ack_v1(text, text, integer, text) to service_role;
commit;

create table if not exists public.auth_whatsapp_otp_ack_buffer (
  provider_message_id text primary key,
  session_name text not null default 'madar' check (session_name = 'madar'),
  provider_ack smallint not null check (provider_ack between -1 and 4),
  provider_ack_name text,
  first_seen_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  expires_at timestamptz not null default (now() + interval '10 minutes')
);

alter table public.auth_whatsapp_otp_ack_buffer enable row level security;
revoke all on table public.auth_whatsapp_otp_ack_buffer from public, anon, authenticated;
grant select, insert, update, delete on table public.auth_whatsapp_otp_ack_buffer to service_role;

create index if not exists idx_auth_whatsapp_otp_attempts_waha_message_id
  on public.auth_whatsapp_otp_attempts (waha_message_id)
  where waha_message_id is not null;

create or replace function public.madar_whatsapp_signup_otp_reserve_v1(
  p_webhook_id text,
  p_user_id uuid,
  p_phone_hash text,
  p_phone_last4 text,
  p_email_action_type text
)
returns table(eligible boolean, reason text)
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_now timestamptz := pg_catalog.now();
  v_recent_10 integer := 0;
  v_recent_60 integer := 0;
begin
  if p_webhook_id is null or length(pg_catalog.btrim(p_webhook_id)) < 16
     or p_phone_hash is null or p_phone_hash !~ '^[0-9a-f]{64}$'
     or p_phone_last4 is null or p_phone_last4 !~ '^[0-9]{4}$'
     or p_email_action_type not in ('signup', 'magiclink') then
    return query select false, 'INVALID_ARGUMENT';
    return;
  end if;

  perform pg_catalog.pg_advisory_xact_lock(
    pg_catalog.hashtextextended('madar-wa-phone:' || p_phone_hash, 0)
  );
  if p_user_id is not null then
    perform pg_catalog.pg_advisory_xact_lock(
      pg_catalog.hashtextextended('madar-wa-user:' || p_user_id::text, 0)
    );
  end if;

  select
    pg_catalog.count(*) filter (where created_at >= v_now - interval '10 minutes'),
    pg_catalog.count(*) filter (where created_at >= v_now - interval '60 minutes')
  into v_recent_10, v_recent_60
  from public.auth_whatsapp_otp_attempts
  where (
      phone_hash = p_phone_hash
      or (p_user_id is not null and user_id = p_user_id)
    )
    and whatsapp_status in ('pending', 'sent', 'failed');

  if v_recent_10 >= 3 or v_recent_60 >= 8 then
    insert into public.auth_whatsapp_otp_attempts (
      webhook_id, user_id, email_action_type, email_status,
      whatsapp_status, whatsapp_reason, phone_last4, phone_hash,
      requested_at, send_mode, created_at, updated_at
    ) values (
      p_webhook_id, p_user_id, p_email_action_type, 'skipped',
      'rate_limited', 'RATE_LIMITED', p_phone_last4, p_phone_hash,
      v_now, 'WAHA_MADAR_' || upper(p_email_action_type), v_now, v_now
    );
    return query select false, 'RATE_LIMITED';
    return;
  end if;

  insert into public.auth_whatsapp_otp_attempts (
    webhook_id, user_id, email_action_type, email_status,
    whatsapp_status, whatsapp_reason, phone_last4, phone_hash,
    requested_at, send_mode, created_at, updated_at
  ) values (
    p_webhook_id, p_user_id, p_email_action_type, 'skipped',
    'pending', 'AWAITING_WAHA_SEND', p_phone_last4, p_phone_hash,
    v_now, 'WAHA_MADAR_' || upper(p_email_action_type), v_now, v_now
  );

  return query select true, 'OK';
end;
$function$;

create or replace function public.record_madar_otp_ack_v1(
  p_provider_message_id text,
  p_ack integer,
  p_ack_name text default null
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_attempt_id uuid;
  v_requested_at timestamptz;
  v_created_at timestamptz;
  v_elapsed_ms integer;
  v_ack_name text := nullif(pg_catalog.btrim(coalesce(p_ack_name, '')), '');
begin
  if p_provider_message_id is null or pg_catalog.btrim(p_provider_message_id) = ''
     or p_ack is null or p_ack < -1 or p_ack > 4 then
    raise exception 'Invalid Madar OTP acknowledgement payload' using errcode = '22023';
  end if;

  perform pg_catalog.pg_advisory_xact_lock(
    pg_catalog.hashtextextended('madar-wa-message:' || p_provider_message_id, 0)
  );

  delete from public.auth_whatsapp_otp_ack_buffer
  where expires_at <= pg_catalog.now();

  select id, requested_at, created_at
    into v_attempt_id, v_requested_at, v_created_at
  from public.auth_whatsapp_otp_attempts
  where waha_message_id = p_provider_message_id
  order by created_at desc
  limit 1
  for update;

  if v_attempt_id is null then
    insert into public.auth_whatsapp_otp_ack_buffer (
      provider_message_id, session_name, provider_ack, provider_ack_name,
      first_seen_at, updated_at, expires_at
    ) values (
      p_provider_message_id, 'madar', p_ack::smallint, v_ack_name,
      pg_catalog.now(), pg_catalog.now(), pg_catalog.now() + interval '10 minutes'
    )
    on conflict (provider_message_id) do update
      set provider_ack = case
            when excluded.provider_ack = -1 and public.auth_whatsapp_otp_ack_buffer.provider_ack < 2
              then excluded.provider_ack
            when excluded.provider_ack > public.auth_whatsapp_otp_ack_buffer.provider_ack
              then excluded.provider_ack
            else public.auth_whatsapp_otp_ack_buffer.provider_ack
          end,
          provider_ack_name = case
            when excluded.provider_ack = -1 and public.auth_whatsapp_otp_ack_buffer.provider_ack < 2
              then excluded.provider_ack_name
            when excluded.provider_ack > public.auth_whatsapp_otp_ack_buffer.provider_ack
              then excluded.provider_ack_name
            else public.auth_whatsapp_otp_ack_buffer.provider_ack_name
          end,
          updated_at = pg_catalog.now(),
          expires_at = pg_catalog.now() + interval '10 minutes';

    return pg_catalog.jsonb_build_object(
      'ok', true, 'processed', false, 'unmatched', true, 'buffered', true,
      'event', 'message.ack', 'session', 'madar',
      'ack', p_ack, 'ack_name', v_ack_name
    );
  end if;

  v_elapsed_ms := greatest(
    0,
    floor(extract(epoch from (
      pg_catalog.now() - coalesce(v_requested_at, v_created_at)
    )) * 1000)::integer
  );

  update public.auth_whatsapp_otp_attempts
  set ack_server_ms = case
        when p_ack >= 1 then coalesce(ack_server_ms, v_elapsed_ms)
        else ack_server_ms
      end,
      ack_device_ms = case
        when p_ack >= 2 then coalesce(ack_device_ms, v_elapsed_ms)
        else ack_device_ms
      end,
      ack_read_ms = case
        when p_ack >= 3 then coalesce(ack_read_ms, v_elapsed_ms)
        else ack_read_ms
      end,
      whatsapp_status = case when p_ack = -1 then 'failed' else whatsapp_status end,
      whatsapp_reason = case when p_ack = -1 then 'WAHA_ACK_ERROR' else whatsapp_reason end,
      updated_at = pg_catalog.now()
  where id = v_attempt_id;

  delete from public.auth_whatsapp_otp_ack_buffer
  where provider_message_id = p_provider_message_id;

  return pg_catalog.jsonb_build_object(
    'ok', true, 'processed', true, 'unmatched', false, 'buffered', false,
    'event', 'message.ack', 'session', 'madar',
    'matched_attempts', 1, 'ack', p_ack, 'ack_name', v_ack_name
  );
end;
$function$;

create or replace function public.complete_madar_otp_send_v1(
  p_webhook_id text,
  p_provider_message_id text,
  p_chat_id text,
  p_waha_ms integer default null
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_attempt_id uuid;
  v_requested_at timestamptz;
  v_created_at timestamptz;
  v_elapsed_ms integer;
  v_buffer_ack smallint;
  v_buffer_ack_name text;
begin
  if p_webhook_id is null or pg_catalog.btrim(p_webhook_id) = ''
     or p_provider_message_id is null or pg_catalog.btrim(p_provider_message_id) = ''
     or p_chat_id is null or pg_catalog.btrim(p_chat_id) = '' then
    raise exception 'Invalid Madar OTP delivery payload' using errcode = '22023';
  end if;

  perform pg_catalog.pg_advisory_xact_lock(
    pg_catalog.hashtextextended('madar-wa-message:' || p_provider_message_id, 0)
  );

  update public.auth_whatsapp_otp_attempts
  set waha_message_id = p_provider_message_id,
      chat_id = p_chat_id,
      whatsapp_status = 'sent',
      whatsapp_reason = null,
      waha_ms = greatest(coalesce(p_waha_ms, 0), 0),
      updated_at = pg_catalog.now()
  where webhook_id = p_webhook_id
    and (waha_message_id is null or waha_message_id = p_provider_message_id)
  returning id, requested_at, created_at
    into v_attempt_id, v_requested_at, v_created_at;

  if v_attempt_id is null then
    raise exception 'OTP attempt not found or message ID conflict' using errcode = 'P0002';
  end if;

  select provider_ack, provider_ack_name
    into v_buffer_ack, v_buffer_ack_name
  from public.auth_whatsapp_otp_ack_buffer
  where provider_message_id = p_provider_message_id
    and expires_at > pg_catalog.now()
  for update;

  if v_buffer_ack is not null then
    v_elapsed_ms := greatest(
      0,
      floor(extract(epoch from (
        pg_catalog.now() - coalesce(v_requested_at, v_created_at)
      )) * 1000)::integer
    );

    update public.auth_whatsapp_otp_attempts
    set ack_server_ms = case
          when v_buffer_ack >= 1 then coalesce(ack_server_ms, v_elapsed_ms)
          else ack_server_ms
        end,
        ack_device_ms = case
          when v_buffer_ack >= 2 then coalesce(ack_device_ms, v_elapsed_ms)
          else ack_device_ms
        end,
        ack_read_ms = case
          when v_buffer_ack >= 3 then coalesce(ack_read_ms, v_elapsed_ms)
          else ack_read_ms
        end,
        whatsapp_status = case when v_buffer_ack = -1 then 'failed' else whatsapp_status end,
        whatsapp_reason = case when v_buffer_ack = -1 then 'WAHA_ACK_ERROR' else whatsapp_reason end,
        updated_at = pg_catalog.now()
    where id = v_attempt_id;

    delete from public.auth_whatsapp_otp_ack_buffer
    where provider_message_id = p_provider_message_id;
  end if;

  return pg_catalog.jsonb_build_object(
    'ok', true,
    'stored', true,
    'buffered_ack_applied', v_buffer_ack is not null,
    'ack', v_buffer_ack,
    'ack_name', v_buffer_ack_name
  );
end;
$function$;

revoke all on function public.madar_whatsapp_signup_otp_reserve_v1(text, uuid, text, text, text) from public, anon, authenticated;
revoke all on function public.record_madar_otp_ack_v1(text, integer, text) from public, anon, authenticated;
revoke all on function public.complete_madar_otp_send_v1(text, text, text, integer) from public, anon, authenticated;

grant execute on function public.madar_whatsapp_signup_otp_reserve_v1(text, uuid, text, text, text) to service_role;
grant execute on function public.record_madar_otp_ack_v1(text, integer, text) to service_role;
grant execute on function public.complete_madar_otp_send_v1(text, text, text, integer) to service_role;

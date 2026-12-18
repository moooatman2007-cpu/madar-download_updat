-- RECONSTRUCTED SNAPSHOT — NOT THE ORIGINAL MIGRATION SOURCE.
-- Captured from the live TeacherHub PostgreSQL catalog on 2026-12-18.
-- Do not apply this file to production as a new migration. It documents current objects only.
-- Original ledger version: 20261218072134_madar_whatsapp_otp_hook_support

CREATE TABLE IF NOT EXISTS public.auth_whatsapp_otp_attempts (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    webhook_id text NOT NULL UNIQUE,
    user_id uuid,
    email_action_type text,
    email_status text NOT NULL DEFAULT 'pending'
        CHECK (email_status IN ('pending','sent','failed','skipped')),
    whatsapp_status text NOT NULL DEFAULT 'pending'
        CHECK (whatsapp_status IN ('pending','disabled','not_eligible','rate_limited','sent','failed')),
    whatsapp_reason text,
    phone_last4 text,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_auth_whatsapp_otp_attempts_user_created
    ON public.auth_whatsapp_otp_attempts (user_id, created_at DESC);

ALTER TABLE public.auth_whatsapp_otp_attempts ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.auth_whatsapp_otp_attempts FROM PUBLIC, anon, authenticated;
GRANT ALL ON TABLE public.auth_whatsapp_otp_attempts TO service_role;

CREATE OR REPLACE FUNCTION public.madar_resolve_whatsapp_otp_target(p_user_id uuid)
RETURNS TABLE(eligible boolean, reason text, phone_e164 text)
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path TO ''
AS $function$
declare
  u record;
  t record;
  s record;
  v_session_phone text;
  v_claimed_phone text;
begin
  select id, email_confirmed_at, raw_app_meta_data, banned_until, deleted_at
    into u from auth.users where id = p_user_id;
  if not found then
    return query select false, 'USER_NOT_FOUND', null::text; return;
  end if;
  if u.deleted_at is not null or (u.banned_until is not null and u.banned_until > now()) then
    return query select false, 'USER_DISABLED', null::text; return;
  end if;
  if coalesce(u.raw_app_meta_data->>'account_origin', 'teacher') = 'madar_family' then
    return query select false, 'FAMILY_ACCOUNT', null::text; return;
  end if;
  if u.email_confirmed_at is null then
    return query select false, 'EMAIL_UNCONFIRMED', null::text; return;
  end if;

  select phone_number into t from public.teachers where id = p_user_id;
  if not found then
    return query select false, 'NOT_TEACHER', null::text; return;
  end if;

  select status, connected_phone into s
    from public.teacher_whatsapp_sessions where teacher_id = p_user_id;
  if not found then
    return query select false, 'NO_SESSION', null::text; return;
  end if;
  if s.status is distinct from 'CONNECTED' then
    return query select false, 'SESSION_NOT_CONNECTED', null::text; return;
  end if;

  v_session_phone := public.madar_normalize_eg_mobile(s.connected_phone);
  if v_session_phone is null then
    return query select false, 'INVALID_PHONE', null::text; return;
  end if;

  v_claimed_phone := public.madar_normalize_eg_mobile(t.phone_number);
  if v_claimed_phone is distinct from v_session_phone then
    return query select false, 'PHONE_MISMATCH', null::text; return;
  end if;

  if exists (
       select 1 from public.teachers x
       where x.id <> p_user_id
         and public.madar_normalize_eg_mobile(x.phone_number) = v_session_phone)
     or exists (
       select 1 from public.teacher_whatsapp_sessions y
       where y.teacher_id <> p_user_id
         and public.madar_normalize_eg_mobile(y.connected_phone) = v_session_phone) then
    return query select false, 'PHONE_CONFLICT', null::text; return;
  end if;

  return query select true, 'OK', v_session_phone;
end;
$function$;

REVOKE ALL ON FUNCTION public.madar_resolve_whatsapp_otp_target(uuid)
    FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.madar_resolve_whatsapp_otp_target(uuid) TO service_role;

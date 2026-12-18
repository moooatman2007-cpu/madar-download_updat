alter table public.auth_whatsapp_otp_attempts
  add column if not exists email_reason text;

comment on column public.auth_whatsapp_otp_attempts.email_reason is
  'Non-sensitive SMTP outcome for the signup/resend OTP attempt. Never stores the OTP, recipient or SMTP response body.';

# Madar teacher signup OTP — dual-channel delivery

The teacher signup and resend endpoint generates one Supabase Auth signup OTP (8 digits), then starts two deliveries in parallel:

- SMTP email to the exact email address being registered.
- WAHA WhatsApp message to the validated teacher phone on the Madar session.

Both channels receive the same generated OTP. The endpoint returns success only when SMTP accepts the email and WAHA returns a reconcilable message ID that is linked to the OTP attempt. Partial failures are separately recorded so Android does not display a full-success state.

## Required Supabase Edge Function secrets

Set these in TeacherHub → Edge Functions → Secrets:

- `SMTP_HOST`
- `SMTP_PORT` (defaults to 465)
- `SMTP_USER`
- `SMTP_PASS`
- `SMTP_FROM_EMAIL`

Optional:

- `SMTP_FROM_NAME`
- `SMTP_SECURE` (defaults to true)
- `SMTP_TIMEOUT_MS` (defaults to 7000; capped at 15000)

This endpoint does not rely on the Auth Send Email Hook: `admin.generateLink` returns the canonical Auth OTP but does not send an email. The function sends that exact token through SMTP and WAHA. Never add SMTP credentials to Android or commit them to Git.

## Status semantics

- `email_status=sent`: SMTP server accepted the message; inbox placement is not guaranteed by SMTP acceptance alone.
- `whatsapp_status=sent`: WAHA returned a message ID and the database linked its delivery/ACK record.
- The API returns `ok=true` only when both channels succeed.

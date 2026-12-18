# Live Supabase Auth Send Email Hook mirror

These files mirror the currently deployed `auth-send-email-hook` Edge Function from TeacherHub as observed on 2026-12-18. This is source archiving only; it does not deploy or alter the live function.

## Important release warning

The deployed `email.ts` deliberately fails closed unless SMTP settings are present and `EMAIL_TEMPLATES_CONFIRMED=true`. Its subject/body templates are generic placeholders and explicitly require confirmation against the real Dashboard Auth email templates before enabling that flag. Do not set it merely to make signup pass. If the Supabase Auth Send Email Hook is configured to call this function while these prerequisites are not met, Auth email delivery can fail.

Before enabling or changing the Auth hook:
1. Verify SMTP host/port/user/from and credentials in Supabase secrets.
2. Replace/confirm all templates against the actual Auth email templates.
3. Test signup, resend signup OTP, magic link/login, password recovery, reauthentication, and email change in a staging environment.
4. Verify the Standard Webhooks signature secret and retry/idempotency behavior.
5. Only then enable the hook in Auth Hooks settings and run an end-to-end test.

No secret values are included in this mirror.

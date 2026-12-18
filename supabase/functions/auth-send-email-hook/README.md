# MADAR Supabase Auth Email Hook

This folder mirrors the deployed auth-send-email-hook Edge Function and contains the reviewed Arabic RTL email templates used by the custom SMTP transport.

## Email layouts

The templates use the Madar visual identity (navy, gold and ivory), responsive table-based markup for common email clients, clear Arabic RTL copy, and a left-to-right OTP block. Separate copy is provided for:
- New account confirmation (signup)
- Password recovery (recovery)
- Invitations (invite)
- Sign-in, email change and reauthentication

The invite and recovery templates show the token when Supabase supplies one and include the signed Supabase verification link when a token hash is present. User-controlled values are HTML-escaped.

## Production safeguards

The deployed hook replaces Supabase's built-in email sender. It deliberately fails closed until all SMTP settings are present and EMAIL_TEMPLATES_CONFIRMED=true. Do not enable that flag simply because these templates have been added to source control.

Before deploying or enabling the hook:
1. Verify SMTP host/port/user/from and credentials in Supabase secrets.
2. Confirm the desired expiry and redirect behavior in Supabase Auth settings.
3. Test signup, resend signup OTP, magic link/login, password recovery, invitation and email change in a staging environment.
4. Verify the Standard Webhooks signature secret and retry/idempotency behavior.
5. Run a real end-to-end delivery check and confirm inbox placement for each message type.

No secret values are included in this folder.

-- Direct invocation of this SECURITY DEFINER trigger guard is not a public API.
-- Existing triggers continue to invoke the function; EXECUTE is required when creating a trigger,
-- not for each row-level invocation after the trigger has been installed.
REVOKE EXECUTE ON FUNCTION public.guard_whatsapp_subscription_review()
FROM PUBLIC, anon, authenticated;

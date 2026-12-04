-- This function is provisioned by the direct WhatsApp receipt reconciliation migration.
-- On databases where that migration has not run yet, safely defer the revoke.
DO $$
BEGIN
  IF to_regprocedure('public.guard_whatsapp_subscription_review()') IS NOT NULL THEN
    REVOKE EXECUTE ON FUNCTION public.guard_whatsapp_subscription_review()
      FROM PUBLIC, anon, authenticated;
  END IF;
END;
$$;

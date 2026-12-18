-- The payment fanout routine is invoked only by its table trigger.
-- Keep it out of the PostgREST RPC surface; trigger execution remains attached
-- to lesson_payment_transactions and does not require client EXECUTE privileges.

REVOKE ALL ON FUNCTION public.trg_family_on_lesson_payment_transaction()
    FROM PUBLIC, anon, authenticated;

-- Regression assertions for the production privilege boundary.
DO $verification$
BEGIN
    IF has_function_privilege('anon', 'public.trg_family_on_lesson_payment_transaction()', 'EXECUTE') THEN
        RAISE EXCEPTION 'anon must not execute the family payment trigger function';
    END IF;
    IF has_function_privilege('authenticated', 'public.trg_family_on_lesson_payment_transaction()', 'EXECUTE') THEN
        RAISE EXCEPTION 'authenticated must not execute the family payment trigger function';
    END IF;
END;
$verification$;

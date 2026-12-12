-- Madar production migration applied 2026-12-12.
-- Protect monthly dues and immutable payment transaction history.

UPDATE public.lesson_payments
SET is_paid = false,
    paid_at = NULL,
    updated_at = now()
WHERE amount = 0
  AND paid_amount = 0
  AND is_paid IS TRUE;

ALTER TABLE public.lesson_payments
  ADD CONSTRAINT lesson_payments_paid_amount_not_over_due
  CHECK (paid_amount <= amount);

ALTER TABLE public.lesson_payments
  ADD CONSTRAINT lesson_payments_paid_flag_consistent
  CHECK (is_paid = (amount > 0 AND paid_amount >= amount));

CREATE OR REPLACE FUNCTION private.guard_lesson_payment_ledger_integrity()
RETURNS trigger
LANGUAGE plpgsql
SET search_path TO ''
AS $function$
DECLARE
  v_ledger_total numeric(12,2);
BEGIN
  IF current_user NOT IN ('postgres', 'service_role') THEN
    IF TG_OP = 'INSERT' THEN
      IF NEW.paid_amount <> 0
         OR NEW.is_paid IS TRUE
         OR NEW.paid_at IS NOT NULL THEN
        RAISE EXCEPTION 'Payment collections must be recorded through record_lesson_payment.'
          USING ERRCODE = '42501';
      END IF;
    ELSE
      IF NEW.paid_amount IS DISTINCT FROM OLD.paid_amount THEN
        RAISE EXCEPTION 'Paid amounts can only be changed through the payment ledger.'
          USING ERRCODE = '42501';
      END IF;

      IF NEW.paid_at IS DISTINCT FROM OLD.paid_at
         AND NEW.paid_at IS NOT NULL THEN
        RAISE EXCEPTION 'Payment timestamps can only be set by a recorded transaction.'
          USING ERRCODE = '42501';
      END IF;
    END IF;
  END IF;

  IF NEW.paid_amount < 0 OR NEW.paid_amount > NEW.amount THEN
    RAISE EXCEPTION 'Paid amount cannot be negative or exceed the monthly due.'
      USING ERRCODE = '23514';
  END IF;

  IF NEW.is_paid IS DISTINCT FROM (NEW.amount > 0 AND NEW.paid_amount >= NEW.amount) THEN
    RAISE EXCEPTION 'Payment status must match the due and paid amounts.'
      USING ERRCODE = '23514';
  END IF;

  IF current_user IN ('postgres', 'service_role') THEN
    SELECT COALESCE(sum(tx.amount), 0)::numeric(12,2)
      INTO v_ledger_total
      FROM public.lesson_payment_transactions AS tx
     WHERE tx.monthly_payment_id = NEW.id
       AND tx.teacher_id = NEW.teacher_id
       AND tx.student_id = NEW.student_id;

    IF v_ledger_total IS DISTINCT FROM NEW.paid_amount THEN
      RAISE EXCEPTION 'Monthly paid amount must equal the total of its payment transactions.'
        USING ERRCODE = '23514';
    END IF;
  END IF;

  RETURN NEW;
END;
$function$;

REVOKE ALL ON FUNCTION private.guard_lesson_payment_ledger_integrity()
  FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION private.guard_lesson_payment_ledger_integrity()
  TO postgres, service_role;

DROP TRIGGER IF EXISTS trg_guard_lesson_payment_ledger_integrity
  ON public.lesson_payments;

CREATE TRIGGER trg_guard_lesson_payment_ledger_integrity
BEFORE INSERT OR UPDATE ON public.lesson_payments
FOR EACH ROW
EXECUTE FUNCTION private.guard_lesson_payment_ledger_integrity();

-- Preserve student history: the app archives/restores with deleted_at, not DELETE.
REVOKE DELETE ON TABLE public.students FROM authenticated;

-- Reporting views are read-only for application roles.
REVOKE ALL PRIVILEGES ON TABLE
  public.lesson_payment_collection_details,
  public.lesson_payment_collection_summary,
  public.lesson_payment_overdue,
  public.lesson_payment_receipts,
  public.teacher_schedule_issues,
  public.v_notification_queue_summary,
  public.v_student_monthly_performance
FROM authenticated;

GRANT SELECT ON TABLE
  public.lesson_payment_collection_details,
  public.lesson_payment_collection_summary,
  public.lesson_payment_overdue,
  public.lesson_payment_receipts,
  public.teacher_schedule_issues,
  public.v_notification_queue_summary,
  public.v_student_monthly_performance
TO authenticated;

-- Trigger helpers must not be callable through PostgREST RPC.
ALTER FUNCTION public.guard_notification_preferences_payments() SET search_path TO '';
ALTER FUNCTION public.guard_student_teacher_org_consistency() SET search_path TO '';

REVOKE EXECUTE ON FUNCTION public.guard_notification_preferences_payments()
  FROM PUBLIC, anon, authenticated;
REVOKE EXECUTE ON FUNCTION public.guard_student_teacher_org_consistency()
  FROM PUBLIC, anon, authenticated;

GRANT EXECUTE ON FUNCTION public.guard_notification_preferences_payments()
  TO postgres, service_role;
GRANT EXECUTE ON FUNCTION public.guard_student_teacher_org_consistency()
  TO postgres, service_role;

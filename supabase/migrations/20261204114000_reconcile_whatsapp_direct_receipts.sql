-- Reconcile the manually provisioned WhatsApp receipt workflow into migration history.
-- This migration is intentionally repeatable and does not delete subscription request data.

ALTER TABLE public.teacher_subscription_requests
  ADD COLUMN IF NOT EXISTS idempotency_key uuid,
  ADD COLUMN IF NOT EXISTS receipt_delivery_method text NOT NULL DEFAULT 'storage',
  ADD COLUMN IF NOT EXISTS receipt_delivery_status text,
  ADD COLUMN IF NOT EXISTS receipt_delivery_reference text;

DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_constraint
    WHERE conrelid = 'public.teacher_subscription_requests'::regclass
      AND conname = 'chk_receipt_delivery_method'
  ) THEN
    ALTER TABLE public.teacher_subscription_requests
      ADD CONSTRAINT chk_receipt_delivery_method
      CHECK (receipt_delivery_method IN ('storage', 'whatsapp'));
  END IF;

  IF NOT EXISTS (
    SELECT 1 FROM pg_constraint
    WHERE conrelid = 'public.teacher_subscription_requests'::regclass
      AND conname = 'chk_receipt_delivery_status'
  ) THEN
    ALTER TABLE public.teacher_subscription_requests
      ADD CONSTRAINT chk_receipt_delivery_status
      CHECK (
        receipt_delivery_status IS NULL
        OR receipt_delivery_status IN ('pending', 'sending', 'sent', 'failed')
      );
  END IF;

  IF NOT EXISTS (
    SELECT 1 FROM pg_constraint
    WHERE conrelid = 'public.teacher_subscription_requests'::regclass
      AND conname = 'chk_receipt_delivery_reference_consistency'
  ) THEN
    ALTER TABLE public.teacher_subscription_requests
      ADD CONSTRAINT chk_receipt_delivery_reference_consistency
      CHECK (
        receipt_delivery_method = 'storage'
        OR (
          receipt_delivery_method = 'whatsapp'
          AND (
            (receipt_delivery_status = 'sent'
              AND NULLIF(BTRIM(receipt_delivery_reference), '') IS NOT NULL)
            OR
            (receipt_delivery_status IN ('pending', 'sending', 'failed')
              AND receipt_delivery_reference IS NULL)
          )
        )
      );
  END IF;
END;
$$;

CREATE UNIQUE INDEX IF NOT EXISTS uq_teacher_subscription_requests_idempotency
  ON public.teacher_subscription_requests (teacher_id, idempotency_key)
  WHERE idempotency_key IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_teacher_subscription_requests_one_pending
  ON public.teacher_subscription_requests (teacher_id)
  WHERE status = 'pending';

CREATE INDEX IF NOT EXISTS idx_teacher_subscription_requests_status
  ON public.teacher_subscription_requests (status);

CREATE INDEX IF NOT EXISTS idx_teacher_subscription_requests_teacher
  ON public.teacher_subscription_requests (teacher_id);

CREATE OR REPLACE FUNCTION public.submit_teacher_subscription_request_whatsapp(
  p_plan_id uuid,
  p_billing_period text,
  p_payment_method text,
  p_payer_phone text,
  p_transfer_reference text,
  p_idempotency_key uuid
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
  v_user_id uuid := auth.uid();
  v_teacher record;
  v_plan record;
  v_price numeric;
  v_duration integer;
  v_req_id uuid;
  v_norm_period text;
  v_norm_phone text;
  v_norm_ref text;
  v_existing_req record;
BEGIN
  IF v_user_id IS NULL THEN
    RAISE EXCEPTION 'Authentication required';
  END IF;
  IF p_billing_period IS NULL OR p_billing_period NOT IN ('monthly', 'annual') THEN
    RAISE EXCEPTION 'Invalid billing period';
  END IF;
  IF p_payment_method IS NULL OR p_payment_method <> 'vodafone_cash' THEN
    RAISE EXCEPTION 'Invalid payment method';
  END IF;
  IF p_idempotency_key IS NULL THEN
    RAISE EXCEPTION 'Idempotency key is required';
  END IF;

  SELECT id, account_status
    INTO v_teacher
    FROM public.teachers
   WHERE id = v_user_id
   FOR UPDATE;

  IF NOT FOUND OR v_teacher.account_status <> 'active' THEN
    RAISE EXCEPTION 'Teacher account is not active';
  END IF;

  IF EXISTS (SELECT 1 FROM public.organizations org WHERE org.owner_teacher_id = v_user_id)
     OR EXISTS (SELECT 1 FROM public.organization_members om WHERE om.teacher_id = v_user_id) THEN
    RAISE EXCEPTION 'This account is associated with an organization; please use the organization billing portal.';
  END IF;

  SELECT id, code, monthly_price, is_active
    INTO v_plan
    FROM public.subscription_plans
   WHERE id = p_plan_id
   FOR SHARE;

  IF NOT FOUND OR NOT v_plan.is_active THEN
    RAISE EXCEPTION 'Subscription plan not found or inactive';
  END IF;
  IF v_plan.code = 'center' THEN
    RAISE EXCEPTION 'Center plan is not available for independent teachers';
  END IF;
  IF v_plan.code = 'free' THEN
    RAISE EXCEPTION 'Free plan must use the standard activation flow';
  END IF;

  v_norm_period := p_billing_period;
  IF v_norm_period = 'annual' THEN
    v_duration := 365;
    v_price := ROUND(v_plan.monthly_price * 10, 2);
  ELSE
    v_duration := 30;
    v_price := ROUND(v_plan.monthly_price, 2);
  END IF;

  v_norm_phone := NULLIF(trim(p_payer_phone), '');
  v_norm_ref := NULLIF(trim(p_transfer_reference), '');

  SELECT id, plan_id, billing_period, payment_method, payer_phone, transfer_reference,
         status, receipt_delivery_method, receipt_delivery_status, receipt_delivery_reference,
         requested_duration_days, price_at_request
    INTO v_existing_req
    FROM public.teacher_subscription_requests
   WHERE teacher_id = v_user_id
     AND idempotency_key = p_idempotency_key;

  IF FOUND THEN
    IF v_existing_req.receipt_delivery_method = 'whatsapp'
       AND v_existing_req.plan_id = v_plan.id
       AND v_existing_req.billing_period = v_norm_period
       AND v_existing_req.payment_method = p_payment_method
       AND COALESCE(v_existing_req.payer_phone, '') = COALESCE(v_norm_phone, '')
       AND COALESCE(v_existing_req.transfer_reference, '') = COALESCE(v_norm_ref, '')
       AND v_existing_req.requested_duration_days = v_duration
       AND v_existing_req.price_at_request = v_price THEN
      RETURN jsonb_build_object(
        'success', true,
        'request_id', v_existing_req.id,
        'status', v_existing_req.status,
        'receipt_delivery_status', v_existing_req.receipt_delivery_status,
        'receipt_delivery_reference', v_existing_req.receipt_delivery_reference,
        'idempotent_replay', true
      );
    ELSE
      RAISE EXCEPTION 'Idempotency key collision with differing payload parameters';
    END IF;
  END IF;

  IF EXISTS (
    SELECT 1 FROM public.teacher_subscription_requests
     WHERE teacher_id = v_user_id AND status = 'pending'
  ) THEN
    RAISE EXCEPTION 'You already have a pending subscription request under review';
  END IF;

  INSERT INTO public.teacher_subscription_requests (
    teacher_id, plan_id, requested_duration_days, price_at_request,
    billing_period, payment_method, payer_phone, transfer_reference,
    receipt_path, receipt_delivery_method, receipt_delivery_status,
    receipt_delivery_reference, idempotency_key, status
  ) VALUES (
    v_user_id, v_plan.id, v_duration, v_price,
    v_norm_period, p_payment_method, v_norm_phone, v_norm_ref,
    NULL, 'whatsapp', 'pending',
    NULL, p_idempotency_key, 'pending'
  )
  RETURNING id INTO v_req_id;

  RETURN jsonb_build_object(
    'success', true,
    'request_id', v_req_id,
    'status', 'pending',
    'receipt_delivery_status', 'pending',
    'duration_days', v_duration,
    'price', v_price
  );
END;
$function$;

CREATE OR REPLACE FUNCTION public.update_whatsapp_receipt_delivery(
  p_request_id uuid,
  p_delivery_status text,
  p_delivery_reference text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
  v_req record;
BEGIN
  IF p_delivery_status IS NULL OR p_delivery_status NOT IN ('sending', 'sent', 'failed') THEN
    RAISE EXCEPTION 'Invalid delivery status';
  END IF;
  IF p_delivery_status = 'sent' AND NULLIF(trim(p_delivery_reference), '') IS NULL THEN
    RAISE EXCEPTION 'Message reference is required for sent status';
  END IF;

  SELECT id, status, receipt_delivery_method
    INTO v_req
    FROM public.teacher_subscription_requests
   WHERE id = p_request_id
   FOR UPDATE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Subscription request not found';
  END IF;
  IF v_req.receipt_delivery_method <> 'whatsapp' THEN
    RAISE EXCEPTION 'Request is not a WhatsApp delivery request';
  END IF;
  IF v_req.status <> 'pending' THEN
    RAISE EXCEPTION 'Cannot update delivery status after final review decision';
  END IF;

  IF p_delivery_status = 'sending' THEN
    UPDATE public.teacher_subscription_requests
       SET receipt_delivery_status = 'sending',
           receipt_delivery_reference = NULL,
           updated_at = now()
     WHERE id = p_request_id
       AND receipt_delivery_status IN ('pending', 'failed');
    IF NOT FOUND THEN
      RAISE EXCEPTION 'Delivery already in progress or completed';
    END IF;
  ELSE
    UPDATE public.teacher_subscription_requests
       SET receipt_delivery_status = p_delivery_status,
           receipt_delivery_reference = CASE
             WHEN p_delivery_status = 'sent' THEN NULLIF(trim(p_delivery_reference), '')
             ELSE NULL
           END,
           updated_at = now()
     WHERE id = p_request_id
       AND receipt_delivery_status = 'sending';
    IF NOT FOUND THEN
      RAISE EXCEPTION 'Delivery must be in sending state before finalizing';
    END IF;
  END IF;

  RETURN jsonb_build_object(
    'success', true,
    'request_id', p_request_id,
    'delivery_status', p_delivery_status
  );
END;
$function$;

CREATE OR REPLACE FUNCTION public.admin_resolve_stuck_whatsapp_delivery(
  p_request_id uuid,
  p_new_status text,
  p_delivery_reference text DEFAULT NULL,
  p_note text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
  v_admin_id uuid := auth.uid();
  v_req record;
BEGIN
  IF NOT public.is_admin() THEN
    RAISE EXCEPTION 'Admin privileges required';
  END IF;
  IF p_new_status IS NULL OR p_new_status NOT IN ('sent', 'failed') THEN
    RAISE EXCEPTION 'Resolution status must be sent or failed';
  END IF;
  IF p_new_status = 'sent' AND NULLIF(trim(p_delivery_reference), '') IS NULL THEN
    RAISE EXCEPTION 'Message reference is required for sent status';
  END IF;

  SELECT id, status, receipt_delivery_method, receipt_delivery_status
    INTO v_req
    FROM public.teacher_subscription_requests
   WHERE id = p_request_id
   FOR UPDATE;

  IF NOT FOUND OR v_req.receipt_delivery_method <> 'whatsapp' OR v_req.status <> 'pending' THEN
    RAISE EXCEPTION 'Pending WhatsApp request not found';
  END IF;
  IF v_req.receipt_delivery_status <> 'sending' THEN
    RAISE EXCEPTION 'Only stuck deliveries in sending state can be resolved';
  END IF;

  UPDATE public.teacher_subscription_requests
     SET receipt_delivery_status = p_new_status,
         receipt_delivery_reference = CASE
           WHEN p_new_status = 'sent' THEN NULLIF(trim(p_delivery_reference), '')
           ELSE NULL
         END,
         updated_at = now()
   WHERE id = p_request_id;

  INSERT INTO public.admin_audit_logs (admin_id, action, target_id, details)
  VALUES (
    v_admin_id,
    'resolve_stuck_whatsapp_delivery',
    p_request_id,
    jsonb_build_object('new_status', p_new_status, 'note', p_note)
  );

  RETURN jsonb_build_object(
    'success', true,
    'request_id', p_request_id,
    'delivery_status', p_new_status
  );
END;
$function$;

CREATE OR REPLACE FUNCTION public.guard_whatsapp_subscription_review()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_temp'
AS $function$
BEGIN
  IF NEW.receipt_delivery_method = 'whatsapp'
     AND OLD.status = 'pending'
     AND NEW.status IN ('approved', 'rejected') THEN
    IF OLD.receipt_delivery_status = 'sending' THEN
      RAISE EXCEPTION 'Cannot approve or reject a WhatsApp subscription request while receipt delivery is sending';
    END IF;
    IF NEW.status = 'approved' AND OLD.receipt_delivery_status IS DISTINCT FROM 'sent' THEN
      RAISE EXCEPTION 'Cannot approve a WhatsApp subscription request before receipt delivery is sent';
    END IF;
  END IF;
  RETURN NEW;
END;
$function$;

DROP TRIGGER IF EXISTS trg_guard_whatsapp_subscription_review
  ON public.teacher_subscription_requests;
CREATE TRIGGER trg_guard_whatsapp_subscription_review
BEFORE UPDATE OF status ON public.teacher_subscription_requests
FOR EACH ROW EXECUTE FUNCTION public.guard_whatsapp_subscription_review();

REVOKE ALL ON FUNCTION public.submit_teacher_subscription_request_whatsapp(uuid, text, text, text, text, uuid)
  FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.submit_teacher_subscription_request_whatsapp(uuid, text, text, text, text, uuid)
  TO authenticated, service_role;

REVOKE ALL ON FUNCTION public.update_whatsapp_receipt_delivery(uuid, text, text)
  FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.update_whatsapp_receipt_delivery(uuid, text, text)
  TO service_role;

REVOKE ALL ON FUNCTION public.admin_resolve_stuck_whatsapp_delivery(uuid, text, text, text)
  FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.admin_resolve_stuck_whatsapp_delivery(uuid, text, text, text)
  TO authenticated, service_role;

REVOKE ALL ON FUNCTION public.guard_whatsapp_subscription_review()
  FROM PUBLIC, anon, authenticated;

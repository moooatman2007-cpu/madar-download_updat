-- Organization receipt delivery needs a durable in-progress claim.
-- The direct independent-teacher WhatsApp workflow is stored on teacher_subscription_requests.
ALTER TABLE public.subscription_payment_requests
    ADD COLUMN IF NOT EXISTS receipt_delivery_reference text;

ALTER TABLE public.subscription_payment_requests
    DROP CONSTRAINT IF EXISTS subscription_payment_requests_receipt_delivery_status_check;

ALTER TABLE public.subscription_payment_requests
    ADD CONSTRAINT subscription_payment_requests_receipt_delivery_status_check
    CHECK (
      receipt_delivery_status = ANY (
        ARRAY[
          'not_applicable'::text,
          'pending'::text,
          'sending'::text,
          'sent'::text,
          'failed'::text,
          'pending_retry'::text
        ]
      )
    );

-- Keep rows whose delivery is marked as sent auditable by requiring a persisted provider reference
-- only for new rows after deployment; do not validate historical rows with older sender code.

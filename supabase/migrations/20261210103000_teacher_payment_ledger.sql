-- Madar: multi-payment monthly ledger with immutable transaction history.
ALTER TABLE public.lesson_payments
    ADD COLUMN IF NOT EXISTS paid_amount numeric(12,2) NOT NULL DEFAULT 0;

-- Preserve existing fully paid monthly records.
UPDATE public.lesson_payments
SET paid_amount = amount
WHERE is_paid = true
  AND paid_amount = 0
  AND amount > 0;

ALTER TABLE public.lesson_payments
    DROP CONSTRAINT IF EXISTS lesson_payments_paid_amount_nonnegative;
ALTER TABLE public.lesson_payments
    ADD CONSTRAINT lesson_payments_paid_amount_nonnegative CHECK (paid_amount >= 0);

CREATE TABLE IF NOT EXISTS public.lesson_payment_transactions (
    id uuid PRIMARY KEY,
    teacher_id uuid NOT NULL,
    student_id uuid NOT NULL,
    monthly_payment_id uuid NOT NULL REFERENCES public.lesson_payments(id) ON DELETE RESTRICT,
    organization_id uuid NULL,
    year integer NOT NULL CHECK (year >= 2020),
    month integer NOT NULL CHECK (month BETWEEN 1 AND 12),
    amount numeric(12,2) NOT NULL CHECK (amount > 0),
    payment_method text NOT NULL CHECK (payment_method IN ('cash', 'bank_transfer', 'mobile_wallet', 'other')),
    note text NULL CHECK (note IS NULL OR length(note) <= 500),
    idempotency_key uuid NOT NULL,
    paid_at timestamptz NOT NULL DEFAULT now(),
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT lesson_payment_transactions_student_teacher_fk
        FOREIGN KEY (student_id, teacher_id)
        REFERENCES public.students(id, teacher_id) ON DELETE CASCADE,
    CONSTRAINT lesson_payment_transactions_teacher_idempotency_key
        UNIQUE (teacher_id, idempotency_key)
);

CREATE INDEX IF NOT EXISTS lesson_payment_transactions_teacher_period_idx
    ON public.lesson_payment_transactions (teacher_id, year, month, paid_at DESC);
CREATE INDEX IF NOT EXISTS lesson_payment_transactions_student_period_idx
    ON public.lesson_payment_transactions (teacher_id, student_id, year, month, paid_at DESC);

-- Historical receipts can only be reconstructed for records already marked fully paid.
INSERT INTO public.lesson_payment_transactions (
    id, teacher_id, student_id, monthly_payment_id, organization_id,
    year, month, amount, payment_method, note, idempotency_key, paid_at, created_at
)
SELECT
    lp.id, lp.teacher_id, lp.student_id, lp.id, lp.organization_id,
    lp.year, lp.month, lp.amount, 'other', 'تم ترحيل السجل القديم المدفوع',
    lp.id, COALESCE(lp.paid_at, lp.updated_at, lp.created_at, now()),
    COALESCE(lp.created_at, now())
FROM public.lesson_payments AS lp
WHERE lp.is_paid = true
  AND lp.amount > 0
ON CONFLICT (teacher_id, idempotency_key) DO NOTHING;

ALTER TABLE public.lesson_payment_transactions ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.lesson_payment_transactions FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.lesson_payment_transactions TO authenticated;

DROP POLICY IF EXISTS lesson_payment_transactions_select_scoped ON public.lesson_payment_transactions;
CREATE POLICY lesson_payment_transactions_select_scoped
ON public.lesson_payment_transactions
FOR SELECT
TO authenticated
USING (
    (teacher_id = (SELECT auth.uid()) AND public.is_active_teacher())
    OR public.has_org_permission(organization_id, 'view_payments')
    OR public.has_org_permission(organization_id, 'record_payments')
    OR public.has_active_teacher_secretary_access(teacher_id, 'view_payments')
    OR public.has_active_teacher_secretary_access(teacher_id, 'record_payments')
);

-- Keep the historical transaction ledger append-only through the client API.
-- Application code has no payment-row deletion workflow; dropping this policy also prevents
-- ON DELETE CASCADE from erasing receipt history when a monthly row is removed.
DROP POLICY IF EXISTS lesson_payments_delete_own ON public.lesson_payments;
REVOKE DELETE ON TABLE public.lesson_payments FROM authenticated;

-- A collector may read the monthly balance before recording the next transaction.
DROP POLICY IF EXISTS lesson_payments_select_for_collection ON public.lesson_payments;
CREATE POLICY lesson_payments_select_for_collection
ON public.lesson_payments
FOR SELECT
TO authenticated
USING (
    (teacher_id = (SELECT auth.uid()) AND public.is_active_teacher())
    OR public.has_org_permission(organization_id, 'record_payments')
    OR public.has_active_teacher_secretary_access(teacher_id, 'record_payments')
);

-- No direct client INSERT/UPDATE/DELETE is granted on the ledger.
-- This SECURITY DEFINER RPC performs explicit role + tenant checks and locks the monthly balance.
CREATE OR REPLACE FUNCTION public.record_lesson_payment(
    p_transaction_id uuid,
    p_idempotency_key uuid,
    p_teacher_id uuid,
    p_student_id uuid,
    p_year integer,
    p_month integer,
    p_due_amount numeric,
    p_amount numeric,
    p_payment_method text,
    p_note text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $function$
DECLARE
    v_organization_id uuid;
    v_payment public.lesson_payments%ROWTYPE;
    v_transaction public.lesson_payment_transactions%ROWTYPE;
    v_remaining numeric(12,2);
BEGIN
    IF p_transaction_id IS NULL OR p_idempotency_key IS NULL
       OR p_teacher_id IS NULL OR p_student_id IS NULL THEN
        RAISE EXCEPTION 'بيانات عملية التحصيل غير مكتملة.' USING ERRCODE = '22023';
    END IF;
    IF p_year IS NULL OR p_month IS NULL OR p_year < 2020 OR p_month NOT BETWEEN 1 AND 12 THEN
        RAISE EXCEPTION 'الفترة المالية غير صحيحة.' USING ERRCODE = '22023';
    END IF;
    IF p_due_amount IS NULL OR p_amount IS NULL OR p_due_amount <= 0 OR p_amount <= 0 THEN
        RAISE EXCEPTION 'قيمة الاشتراك والدفعة يجب أن تكون أكبر من صفر.' USING ERRCODE = '22023';
    END IF;
    IF p_payment_method IS NULL OR p_payment_method NOT IN ('cash', 'bank_transfer', 'mobile_wallet', 'other') THEN
        RAISE EXCEPTION 'طريقة الدفع غير مدعومة.' USING ERRCODE = '22023';
    END IF;
    IF p_note IS NOT NULL AND length(p_note) > 500 THEN
        RAISE EXCEPTION 'الملاحظات أطول من الحد المسموح.' USING ERRCODE = '22023';
    END IF;

    SELECT s.organization_id
      INTO v_organization_id
      FROM public.students AS s
     WHERE s.id = p_student_id
       AND s.teacher_id = p_teacher_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'الطالب غير موجود أو ليس ضمن حساب المدرس.' USING ERRCODE = '42501';
    END IF;

    IF NOT (
        (p_teacher_id = (SELECT auth.uid()) AND public.is_active_teacher())
        OR (
            v_organization_id IS NOT NULL
            AND public.has_org_permission(v_organization_id, 'record_payments')
            AND p_teacher_id = public.organization_owner_id(v_organization_id)
        )
        OR public.has_active_teacher_secretary_access(p_teacher_id, 'record_payments')
    ) THEN
        RAISE EXCEPTION 'ليست لديك صلاحية تسجيل تحصيل لهذا الطالب.' USING ERRCODE = '42501';
    END IF;

    -- Serialize retries that share the same teacher-scoped idempotency key.
    -- This lets a concurrent retry return the original receipt instead of surfacing a unique violation.
    PERFORM pg_advisory_xact_lock(hashtext(p_teacher_id::text), hashtext(p_idempotency_key::text));

    -- An HTTP retry after a timeout returns the first receipt instead of recording twice.
    SELECT tx.*
      INTO v_transaction
      FROM public.lesson_payment_transactions AS tx
     WHERE tx.teacher_id = p_teacher_id
       AND (tx.id = p_transaction_id OR tx.idempotency_key = p_idempotency_key)
     LIMIT 1;

    IF FOUND THEN
        IF v_transaction.student_id <> p_student_id
           OR v_transaction.year <> p_year
           OR v_transaction.month <> p_month
           OR v_transaction.amount <> p_amount
           OR v_transaction.payment_method <> p_payment_method THEN
            RAISE EXCEPTION 'مفتاح منع التكرار مستخدم لعملية مختلفة.' USING ERRCODE = '22023';
        END IF;
        SELECT lp.* INTO v_payment
          FROM public.lesson_payments AS lp
         WHERE lp.id = v_transaction.monthly_payment_id;
        RETURN jsonb_build_object('transaction', to_jsonb(v_transaction), 'payment', to_jsonb(v_payment));
    END IF;

    INSERT INTO public.lesson_payments (
        teacher_id, student_id, year, month, amount, paid_amount, is_paid, organization_id
    )
    VALUES (
        p_teacher_id, p_student_id, p_year, p_month, p_due_amount, 0, false, v_organization_id
    )
    ON CONFLICT (student_id, year, month) DO NOTHING;

    SELECT lp.*
      INTO v_payment
      FROM public.lesson_payments AS lp
     WHERE lp.teacher_id = p_teacher_id
       AND lp.student_id = p_student_id
       AND lp.year = p_year
       AND lp.month = p_month
     FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'تعذر إنشاء سجل المستحق الشهري.' USING ERRCODE = 'P0001';
    END IF;

    IF v_payment.amount <= 0 OR v_payment.amount <> p_due_amount THEN
        IF v_payment.paid_amount > p_due_amount THEN
            RAISE EXCEPTION 'قيمة الاشتراك أقل من المبلغ المحصل بالفعل.' USING ERRCODE = '22023';
        END IF;
        UPDATE public.lesson_payments
           SET amount = p_due_amount,
               is_paid = (paid_amount >= p_due_amount),
               paid_at = CASE
                   WHEN paid_amount >= p_due_amount THEN COALESCE(paid_at, now())
                   ELSE NULL
               END,
               organization_id = COALESCE(organization_id, v_organization_id),
               updated_at = now()
         WHERE id = v_payment.id
         RETURNING * INTO v_payment;
    END IF;

    v_remaining := GREATEST(v_payment.amount - v_payment.paid_amount, 0);
    IF p_amount > v_remaining THEN
        RAISE EXCEPTION 'مبلغ الدفعة أكبر من المتبقي المستحق.' USING ERRCODE = '22023';
    END IF;

    INSERT INTO public.lesson_payment_transactions (
        id, teacher_id, student_id, monthly_payment_id, organization_id,
        year, month, amount, payment_method, note, idempotency_key, paid_at
    )
    VALUES (
        p_transaction_id, p_teacher_id, p_student_id, v_payment.id, v_payment.organization_id,
        p_year, p_month, p_amount, p_payment_method, NULLIF(btrim(p_note), ''),
        p_idempotency_key, now()
    )
    RETURNING * INTO v_transaction;

    UPDATE public.lesson_payments
       SET paid_amount = paid_amount + p_amount,
           is_paid = (paid_amount + p_amount >= amount),
           paid_at = CASE WHEN paid_amount + p_amount >= amount THEN now() ELSE NULL END,
           updated_at = now()
     WHERE id = v_payment.id
     RETURNING * INTO v_payment;

    RETURN jsonb_build_object('transaction', to_jsonb(v_transaction), 'payment', to_jsonb(v_payment));
END;
$function$;

REVOKE ALL ON FUNCTION public.record_lesson_payment(uuid, uuid, uuid, uuid, integer, integer, numeric, numeric, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.record_lesson_payment(uuid, uuid, uuid, uuid, integer, integer, numeric, numeric, text, text) TO authenticated;

COMMENT ON TABLE public.lesson_payment_transactions IS
    'Append-only ledger of individual student fee payments. Each row is one immutable receipt.';
COMMENT ON COLUMN public.lesson_payments.paid_amount IS
    'Aggregate collected amount for this student and fee month; transaction rows are the detailed ledger.';

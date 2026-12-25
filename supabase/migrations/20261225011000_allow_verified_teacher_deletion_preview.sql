-- Allow admin deletion preview for suspended accounts only when there is a verified,
-- open self-service teacher deletion request. All subscription and FK checks remain unchanged.
create or replace function public.admin_preview_teacher_deletion(p_teacher_id uuid)
returns jsonb
language plpgsql
security definer
set search_path to ''
as $function$
declare
    v_teacher jsonb;
    v_audit jsonb;
    v_dependencies jsonb := '[]'::jsonb;
    v_reasons jsonb := '[]'::jsonb;
    v_total bigint := 0;
    v_dependency_count integer := 0;
    v_account_status text;
    v_subscription_status text;
    v_subscription_start_date text;
    v_has_verified_deletion_request boolean := false;
    v_can_delete boolean := false;
begin
    if not public.has_admin_permission('teachers_delete') then
        raise exception 'Unauthorized: teachers_delete required' using errcode = '42501';
    end if;
    if p_teacher_id is null then
        raise exception 'Teacher id is required' using errcode = '22023';
    end if;

    select jsonb_build_object(
        'id', t.id,
        'full_name', t.full_name,
        'email', t.email,
        'account_status', t.account_status,
        'subscription_status', t.subscription_status,
        'subscription_start_date', t.subscription_start_date,
        'created_at', t.created_at
    )
    into v_teacher
    from public.teachers t
    where t.id = p_teacher_id;

    if v_teacher is null then
        raise exception 'Teacher account not found' using errcode = 'P0002';
    end if;

    v_account_status := lower(btrim(coalesce(v_teacher->>'account_status', '')));
    v_subscription_status := lower(btrim(coalesce(v_teacher->>'subscription_status', '')));
    v_subscription_start_date := btrim(coalesce(v_teacher->>'subscription_start_date', ''));

    if v_account_status = 'suspended' then
        select exists (
            select 1
            from public.teacher_account_deletion_requests r
            where r.teacher_id = p_teacher_id
              and r.status in ('requested', 'reviewing')
              and r.request_source = 'privacy_web'
        )
        into v_has_verified_deletion_request;
    end if;

    if v_account_status not in (
        'pending', 'new', 'معلق', 'قيد_المراجعة', 'تحت_المراجعة', 'submitted', 'rejected', 'مرفوض'
    ) and not (v_account_status = 'suspended' and v_has_verified_deletion_request) then
        v_reasons := v_reasons || jsonb_build_array(
            'حالة الحساب الحالية غير مؤهلة للحذف النهائي؛ الحساب المعلّق لا يُقبل إلا بوجود طلب حذف موثّق ومفتوح من صاحبه.'
        );
    end if;

    if v_subscription_status in ('active', 'paid', 'trial', 'نشط', 'مدفوع')
       or v_subscription_start_date <> '' then
        v_reasons := v_reasons || jsonb_build_array(
            'يوجد اشتراك نشط أو فترة اشتراك مسجلة؛ يجب الاحتفاظ بالسجل المالي واستخدام إيقاف الحساب بدلاً من الحذف.'
        );
    end if;

    -- Keep the live PostgreSQL FK audit as the final guard. The deletion-request
    -- audit uses a non-FK immutable teacher UUID snapshot and therefore does not
    -- count as a business-data dependency.
    v_audit := public.check_teacher_foreign_dependencies(p_teacher_id::text);
    v_dependencies := coalesce(v_audit->'found_dependencies', '[]'::jsonb);
    v_dependency_count := jsonb_array_length(v_dependencies);

    select coalesce(sum((item->>'count')::bigint), 0)
      into v_total
      from jsonb_array_elements(v_dependencies) as d(item);

    if v_dependency_count > 0 then
        v_reasons := v_reasons || jsonb_build_array(
            'توجد سجلات مرتبطة في جداول أخرى؛ لا يمكن حذفها تلقائياً حفاظاً على البيانات التعليمية والعائلية والمالية.'
        );
    end if;

    v_can_delete := v_dependency_count = 0 and jsonb_array_length(v_reasons) = 0;

    return jsonb_build_object(
        'teacher', v_teacher,
        'can_delete', v_can_delete,
        'dependency_table_count', v_dependency_count,
        'total_linked_rows', v_total,
        'dependencies', v_dependencies,
        'eligibility_reasons', v_reasons,
        'verified_deletion_request', v_has_verified_deletion_request,
        'policy', 'تقبل المعاينة حسابًا معلّقًا فقط إذا وجد طلب حذف موثّق ومفتوح؛ وتظل شروط عدم وجود اشتراك أو تبعيات قائمة. يعيد خادم الحذف فحص الشروط عند التنفيذ.'
    );
end;
$function$;

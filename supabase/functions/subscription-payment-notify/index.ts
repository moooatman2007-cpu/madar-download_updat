import { createClient } from 'https://esm.sh/@supabase/supabase-js@2';
import { extractProviderMessageId, receiptFileMetaFromPath, resolveIndependentReceiptAction } from './handler.ts';

type SubscriptionReceiptRequestRow = {
  id: string;
  teacher_id: string;
  organization_id?: string | null;
  plan_id: string;
  amount?: number | string | null;
  price_at_request?: number | string | null;
  billing_period: string;
  payer_phone: string | null;
  transfer_reference: string | null;
  receipt_path: string | null;
  status: string;
  receipt_delivery_status: string | null;
  receipt_delivery_reference: string | null;
  receipt_delivery_attempts?: number | null;
  subscription_plans?: { name?: string | null } | null;
};

const cors = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': 'authorization, x-client-info, apikey, content-type', 'Access-Control-Allow-Methods': 'POST, OPTIONS' };
const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { ...cors, 'Content-Type': 'application/json' } });
const toChatId = (value: string) => { const digits = value.replace(/\D/g, ''); const intl = digits.startsWith('0') ? `20${digits.slice(1)}` : digits; return intl.endsWith('@c.us') ? intl : `${intl}@c.us`; };
const receiptFileMeta = receiptFileMetaFromPath;

Deno.serve(async (req) => {
  if (req.method === 'OPTIONS') return new Response('ok', { headers: cors });
  if (req.method !== 'POST') return json({ error: 'method not allowed' }, 405);
  let claimedOrganizationRequestId: string | null = null;
  let resetClaimedOrganizationDelivery: ((message: string) => Promise<void>) | null = null;
  let wahaSendStarted = false;
  try {
    const auth = req.headers.get('Authorization');
    if (!auth) return json({ error: 'unauthorized' }, 401);
    const userClient = createClient(Deno.env.get('SUPABASE_URL')!, Deno.env.get('SUPABASE_ANON_KEY')!, { global: { headers: { Authorization: auth } } });
    const { data: userData } = await userClient.auth.getUser();
    if (!userData.user) return json({ error: 'unauthorized' }, 401);
    const body = await req.json();
    const requestId = String(body?.request_id || '');
    let requestSource = body?.request_source === 'independent_teacher' ? 'independent_teacher' : 'organization';
    if (!requestId) return json({ error: 'request_id is required' }, 400);

    const serviceKey = Deno.env.get('SUPABASE_SERVICE_ROLE_KEY') || Deno.env.get('SUPABASE_SECRET_KEY');
    const wahaUrl = (Deno.env.get('WAHA_BASE_URL') || '').replace(/\/+$/, '');
    const wahaKey = (Deno.env.get('WAHA_API_KEY') || '').trim();
    const destination = Deno.env.get('SUBSCRIPTION_RECEIPT_WHATSAPP');
    if (!serviceKey || !wahaUrl || !destination) return json({ error: 'receipt delivery is not configured' }, 503);

    const admin = createClient<any>(Deno.env.get('SUPABASE_URL')!, serviceKey);
    let request: SubscriptionReceiptRequestRow | null = null;
    let readError: { message: string } | null = null;

    if (requestSource === 'independent_teacher') {
      const result = await admin.from('teacher_subscription_requests')
        .select('id,teacher_id,plan_id,price_at_request,billing_period,payer_phone,transfer_reference,receipt_path,status,receipt_delivery_status,receipt_delivery_reference,subscription_plans(name)')
        .eq('id', requestId)
        .maybeSingle();
      request = result.data as unknown as SubscriptionReceiptRequestRow | null;
      readError = result.error;
    } else {
      const result = await admin.from('subscription_payment_requests')
        .select('id,teacher_id,organization_id,plan_id,amount,billing_period,payer_phone,transfer_reference,receipt_path,status,receipt_delivery_status,receipt_delivery_reference,receipt_delivery_attempts,subscription_plans(name)')
        .eq('id', requestId)
        .maybeSingle();
      request = result.data as SubscriptionReceiptRequestRow | null;
      readError = result.error;

      // Older clients and the admin retry button may send only request_id.
      // Resolve the table from the id so independent-teacher receipts are not
      // incorrectly looked up as organization requests.
      if ((!request || readError) && requestSource === 'organization') {
        requestSource = 'independent_teacher';
        const fallback = await admin.from('teacher_subscription_requests')
          .select('id,teacher_id,plan_id,price_at_request,billing_period,payer_phone,transfer_reference,receipt_path,status,receipt_delivery_status,receipt_delivery_reference,subscription_plans(name)')
          .eq('id', requestId)
          .maybeSingle();
        request = fallback.data as unknown as SubscriptionReceiptRequestRow | null;
        readError = fallback.error;
      }
    }
    if (readError || !request) return json({ error: 'payment request not found' }, 404);
    const isAdmin = Boolean(
      (await admin.from('admin_users').select('user_id')
        .eq('user_id', userData.user.id).eq('is_active', true).maybeSingle()).data?.user_id
    );
    if (request.teacher_id !== userData.user.id && !isAdmin) return json({ error: 'forbidden' }, 403);
    if (request.status !== 'pending') return json({ error: 'request is not pending' }, 409);

    // Independent-teacher receipts are sent by send-subscription-receipt in the
    // same operation that creates the request. This legacy Storage sender must
    // never try to read receipt_path=NULL or send a second copy.
    if (requestSource === 'independent_teacher') {
      const outcome = resolveIndependentReceiptAction(
        request.receipt_delivery_status,
        request.receipt_delivery_reference,
      );
      if (outcome.kind === 'already_sent') {
        return json({
          ok: true,
          already_sent: true,
          request_id: requestId,
          request_source: requestSource,
          receipt_delivery_status: 'sent',
          receipt_reference: outcome.reference,
        }, 200);
      }
      if (outcome.kind === 'in_progress') {
        return json({
          ok: false,
          request_id: requestId,
          receipt_delivery_status: 'sending',
          error: 'receipt delivery is already in progress or awaiting reconciliation',
        }, 409);
      }
      return json({
        ok: false,
        request_id: requestId,
        receipt_delivery_status: request.receipt_delivery_status || 'pending',
        error: 'independent-teacher receipts must be submitted through send-subscription-receipt with the original receipt file',
      }, 409);
    }

    if (!request.receipt_path) return json({ error: 'receipt storage path is missing' }, 409);
    const deliveryStatus = String(request.receipt_delivery_status || 'pending').toLowerCase();
    if (deliveryStatus === 'sent') {
      return json({
        ok: true,
        already_sent: true,
        request_id: requestId,
        request_source: requestSource,
        receipt_delivery_status: 'sent',
        receipt_reference: request.receipt_delivery_reference || null,
      }, 200);
    }
    if (deliveryStatus === 'sending') {
      return json({
        ok: false,
        request_id: requestId,
        receipt_delivery_status: 'sending',
        error: 'receipt delivery is already in progress; reconcile before retrying',
      }, 409);
    }
    if (!['pending', 'pending_retry', 'failed'].includes(deliveryStatus)) {
      return json({ error: `receipt status ${deliveryStatus} is not deliverable` }, 409);
    }

    const attempts = Number(request.receipt_delivery_attempts || 0) + 1;
    const { data: claim, error: claimError } = await admin.from('subscription_payment_requests')
      .update({
        receipt_delivery_attempts: attempts,
        receipt_delivery_status: 'sending',
        receipt_delivery_last_error: null,
      })
      .eq('id', requestId)
      .eq('status', 'pending')
      .eq('receipt_delivery_status', deliveryStatus)
      .select('id')
      .maybeSingle();
    if (claimError || !claim?.id) {
      return json({
        ok: false,
        request_id: requestId,
        error: 'receipt delivery was claimed by another request; do not send a duplicate',
      }, 409);
    }
    claimedOrganizationRequestId = requestId;
    resetClaimedOrganizationDelivery = async (message: string) => {
      const { error } = await admin.from('subscription_payment_requests').update({
        receipt_delivery_status: 'pending_retry',
        receipt_delivery_reference: null,
        receipt_delivered_at: null,
        receipt_delivery_last_error: message,
      })
        .eq('id', requestId)
        .eq('status', 'pending')
        .eq('receipt_delivery_status', 'sending');
      if (error) throw error;
    };

    const updateOrganizationDelivery = async (status: 'sent' | 'failed' | 'pending_retry', reference: string | null, message: string | null) => {
      const { data, error } = await admin.from('subscription_payment_requests').update({
        receipt_delivery_status: status,
        receipt_delivery_reference: reference,
        receipt_delivered_at: status === 'sent' ? new Date().toISOString() : null,
        receipt_delivery_last_error: message,
      })
        .eq('id', requestId)
        .eq('status', 'pending')
        .eq('receipt_delivery_status', 'sending')
        .select('id')
        .maybeSingle();
      if (error || !data?.id) throw error || new Error('Could not persist receipt delivery state');
      claimedOrganizationRequestId = null;
    };

    const { data: teacherSession } = await admin
      .from('teacher_whatsapp_sessions')
      .select('session_name,status')
      .eq('teacher_id', request.teacher_id)
      .maybeSingle();
    if (!teacherSession?.session_name || !['CONNECTED', 'WORKING'].includes(String(teacherSession.status || '').toUpperCase())) {
      await updateOrganizationDelivery('pending_retry', null, 'No connected WhatsApp session available for the requesting teacher');
      return json({ error: 'No connected WhatsApp session available for the requesting teacher', receipt_delivery_status: 'pending_retry' }, 502);
    }
    const sendSession = teacherSession.session_name;
    const teacherSessionCheck = await fetch(`${wahaUrl}/api/sessions/${encodeURIComponent(sendSession)}`, {
      method: 'GET',
      headers: { 'Accept': 'application/json', ...(wahaKey ? { 'X-Api-Key': wahaKey } : {}) },
    });
    const teacherSessionData = await teacherSessionCheck.json().catch(() => ({}));
    const teacherSessionWorking = teacherSessionCheck.ok &&
      ['CONNECTED', 'WORKING'].includes(String(teacherSessionData?.status || '').toUpperCase());
    if (!teacherSessionWorking) {
      await updateOrganizationDelivery('pending_retry', null, `Requesting teacher WhatsApp session is not working (status ${teacherSessionCheck.status})`);
      return json({ error: 'Requesting teacher WhatsApp session is not working', receipt_delivery_status: 'pending_retry' }, 502);
    }

    const { data: signed, error: signedError } = await admin.storage.from('subscription-receipts').createSignedUrl(request.receipt_path, 600);
    if (signedError || !signed?.signedUrl) {
      await updateOrganizationDelivery('pending_retry', null, signedError?.message || 'unable to create receipt URL');
      return json({ error: 'unable to create receipt URL', receipt_delivery_status: 'pending_retry' }, 502);
    }
    const caption = `طلب اشتراك جديد\nالباقة: ${request.subscription_plans?.name || request.plan_id}\nالمدة: ${request.billing_period === 'annual' ? 'سنوي' : 'شهري'}\nالمبلغ: ${request.amount}\nرقم الدافع: ${request.payer_phone || '-'}\nرقم العملية: ${request.transfer_reference || '-'}\nرقم الطلب: ${request.id}`;
    const file = { url: signed.signedUrl, ...receiptFileMeta(request.receipt_path) };

    wahaSendStarted = true;
    const wahaEndpoint = file.mimetype === 'application/pdf' ? '/api/sendFile' : '/api/sendImage';
    const response = await fetch(`${wahaUrl}${wahaEndpoint}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'Accept': 'application/json', ...(wahaKey ? { 'X-Api-Key': wahaKey } : {}) },
      body: JSON.stringify({ session: sendSession, chatId: toChatId(destination), file, caption }),
    });
    const providerText = await response.text();
    let providerBody: Record<string, unknown> | null = null;
    try { providerBody = providerText ? JSON.parse(providerText) as Record<string, unknown> : null; } catch { providerBody = null; }
    if (!response.ok || (providerBody && providerBody.error)) {
      const detail = providerText.replace(/https?:\/\/[^\s"']+/g, '[url]').slice(0, 240);
      console.error('subscription receipt WAHA send failed', { status: response.status, body: detail });
      if (response.status >= 400 && response.status < 500) {
        await updateOrganizationDelivery('pending_retry', null, `WAHA ${response.status}`);
      }
      return json({
        ok: false,
        request_id: requestId,
        receipt_delivery_status: response.status >= 400 && response.status < 500 ? 'pending_retry' : 'sending',
        error: 'WAHA receipt delivery was not confirmed',
      }, 502);
    }

    const messageId = extractProviderMessageId(providerBody);
    if (!messageId) {
      return json({
        ok: false,
        request_id: requestId,
        receipt_delivery_status: 'sending',
        error: 'WAHA accepted the receipt but returned no message identifier; reconcile before retrying',
      }, 502);
    }

    const receiptReference = `whatsapp://waha/${messageId}`;
    await updateOrganizationDelivery('sent', receiptReference, null);
    return json({
      ok: true,
      request_id: requestId,
      request_source: requestSource,
      receipt_delivery_status: 'sent',
      receipt_reference: receiptReference,
    });
  } catch (error) {
    const message = String(error instanceof Error ? error.message : error).slice(0, 500);
    if (claimedOrganizationRequestId && resetClaimedOrganizationDelivery && !wahaSendStarted) {
      try {
        await resetClaimedOrganizationDelivery(message);
        claimedOrganizationRequestId = null;
      } catch (_) { /* preserve the original failure; a stuck sending row must be reconciled manually */ }
    }
    // Once the WAHA request has started, delivery may have succeeded despite a timeout.
    // Keep status "sending" to prevent an automatic duplicate send.
    return json({
      error: 'receipt delivery failed',
      request_id: claimedOrganizationRequestId,
      receipt_delivery_status: claimedOrganizationRequestId && wahaSendStarted ? 'sending' : 'pending_retry',
    }, 502);
  }
});


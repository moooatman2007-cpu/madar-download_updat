import { createClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";
import { isSmtpConfigured, sendSignupOtpEmail } from "./email.ts";
import { buildWhatsAppOtpText } from "./logic.ts";

const SESSION = "madar";
const OTP_LENGTH = 8;
const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "content-type, apikey, x-client-info",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Cache-Control": "no-store",
};
const reply = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), { status, headers: { ...cors, "Content-Type": "application/json" } });

function equalConstantTime(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let n = 0;
  for (let i = 0; i < a.length; i++) n |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return n === 0;
}

function allowedClient(req: Request): boolean {
  const supplied = req.headers.get("apikey") || "";
  const allowed: string[] = [];
  const legacy = Deno.env.get("SUPABASE_ANON_KEY") || "";
  const singular = Deno.env.get("SUPABASE_PUBLISHABLE_KEY") || "";
  if (legacy) allowed.push(legacy);
  if (singular) allowed.push(singular);
  try {
    const keys = JSON.parse(Deno.env.get("SUPABASE_PUBLISHABLE_KEYS") || "{}");
    if (keys && typeof keys === "object") {
      for (const key of Object.values(keys)) if (typeof key === "string") allowed.push(key);
    }
  } catch { /* fail closed */ }
  return Boolean(supplied) && allowed.some((key) => equalConstantTime(supplied, key));
}

function phoneParts(input: string) {
  const d = input.replace(/\D/g, "");
  if (/^01[0125][0-9]{8}$/.test(d)) return { local: d, intl: `20${d.slice(1)}` };
  if (/^201[0125][0-9]{8}$/.test(d)) return { local: `0${d.slice(2)}`, intl: d };
  if (/^00201[0125][0-9]{8}$/.test(d)) {
    const intl = d.slice(2);
    return { local: `0${intl.slice(2)}`, intl };
  }
  return null;
}

function safeEmail(input: unknown): string | null {
  if (typeof input !== "string") return null;
  const value = input.trim().toLowerCase();
  return value.length <= 254 && /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value) ? value : null;
}

function chatIdFrom(data: any): string | null {
  if (data?.numberExists !== true) return null;
  for (const item of [data.chatId, data.id, data.lid]) {
    const value = typeof item === "string"
      ? item.trim()
      : typeof item?._serialized === "string"
      ? item._serialized.trim()
      : typeof item?.id === "string"
      ? item.id.trim()
      : "";
    if (value.endsWith("@lid") || value.endsWith("@c.us")) return value;
  }
  return null;
}

function messageIdFrom(data: any): string | null {
  if (typeof data?.id === "string" && data.id.trim()) return data.id.trim();
  if (typeof data?.id?._serialized === "string" && data.id._serialized.trim()) return data.id._serialized.trim();
  if (typeof data?.id?.id === "string" && data.id.id.trim()) return data.id.id.trim();
  if (typeof data?.messageId === "string" && data.messageId.trim()) return data.messageId.trim();
  if (typeof data?.key?.id === "string" && data.key.id.trim()) return data.key.id.trim();
  if (typeof data?._serialized === "string" && data._serialized.trim()) return data._serialized.trim();
  return null;
}

async function timedFetch(url: string, init: RequestInit, timeoutMs: number): Promise<Response> {
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), timeoutMs);
  try { return await fetch(url, { ...init, signal: controller.signal }); }
  finally { clearTimeout(timeout); }
}

async function sha256(value: string): Promise<string> {
  const bytes = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value));
  return Array.from(new Uint8Array(bytes)).map((b) => b.toString(16).padStart(2, "0")).join("");
}

async function updateAttempt(admin: any, webhookId: string, patch: Record<string, unknown>) {
  const { error } = await admin.from("auth_whatsapp_otp_attempts")
    .update({ ...patch, updated_at: new Date().toISOString() })
    .eq("webhook_id", webhookId);
  return !error;
}

async function findSentMessage(base: string, key: string, jid: string, text: string, startedAt: number) {
  try {
    const url = `${base}/api/${SESSION}/chats/${encodeURIComponent(jid)}/messages?limit=20`;
    const res = await timedFetch(url, { headers: { "X-Api-Key": key, Accept: "application/json" } }, 7000);
    if (!res.ok) return null;
    const messages = await res.json();
    if (!Array.isArray(messages)) return null;
    for (const item of messages) {
      if (item?.fromMe !== true || typeof item.timestamp !== "number") continue;
      if (item.timestamp < Math.floor((startedAt - 120000) / 1000) ||
          item.timestamp > Math.floor((Date.now() + 30000) / 1000)) continue;
      if (typeof item.body === "string" && item.body.trim() === text) {
        const id = messageIdFrom(item);
        if (id) return id;
      }
    }
  } catch { /* best effort reconciliation; never log OTP content */ }
  return null;
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response(null, { status: 204, headers: cors });
  if (req.method !== "POST") return reply(405, { ok: false, code: "METHOD_NOT_ALLOWED" });
  if (!allowedClient(req)) return reply(401, { ok: false, code: "UNAUTHORIZED" });

  const length = Number(req.headers.get("content-length") || "0");
  if (Number.isFinite(length) && length > 16384) return reply(413, { ok: false, code: "REQUEST_TOO_LARGE" });

  const url = Deno.env.get("SUPABASE_URL") || "";
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") || "";
  const wahaBase = (Deno.env.get("WAHA_BASE_URL") || "").replace(/\/+$/, "");
  const wahaKey = Deno.env.get("WAHA_API_KEY") || "";
  const session = (Deno.env.get("WAHA_OTP_SESSION") || SESSION).trim();
  if (!url || !serviceKey || !wahaBase || !wahaKey || session !== SESSION) {
    console.error("Madar OTP endpoint configuration unavailable");
    return reply(503, { ok: false, code: "SERVICE_UNAVAILABLE" });
  }

  let body: any;
  try {
    const raw = await req.text();
    if (!raw || raw.length > 16384) return reply(400, { ok: false, code: "INVALID_REQUEST" });
    body = JSON.parse(raw);
  } catch { return reply(400, { ok: false, code: "INVALID_JSON" }); }

  const action = body?.action === "signup" ? "signup" : body?.action === "resend" ? "magiclink" : "";
  const email = safeEmail(body?.email);
  const phone = typeof body?.phone === "string" ? phoneParts(body.phone) : null;
  if (!action || !email || !phone) return reply(400, { ok: false, code: "INVALID_INPUT" });

  // Do not create or rotate a Supabase OTP unless both delivery channels can be attempted.
  if (!isSmtpConfigured()) {
    return reply(503, {
      ok: false,
      code: "EMAIL_NOT_CONFIGURED",
      delivery_status: "failed",
      channels: { email: "not_configured", whatsapp: "not_started" },
      message: "خدمة البريد الإلكتروني غير مهيأة حاليًا. لم يتم إنشاء رمز جديد. يرجى مراجعة إعدادات البريد.",
    });
  }

  const isSignup = action === "signup";
  const userId = typeof body?.user_id === "string" ? body.user_id.trim() : "";
  const uuidPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
  if (!isSignup && !uuidPattern.test(userId)) {
    return reply(400, { ok: false, code: "INVALID_VERIFICATION_SESSION" });
  }

  const fullName = typeof body?.full_name === "string" ? body.full_name.trim().replace(/\s+/g, " ").slice(0, 120) : "";
  const stage = typeof body?.educational_stage === "string" ? body.educational_stage.trim().slice(0, 80) : "";
  const subject = typeof body?.subject === "string" ? body.subject.trim().slice(0, 120) : "";
  const subjects = Array.isArray(body?.subjects)
    ? body.subjects.filter((x: unknown): x is string => typeof x === "string").map((x: string) => x.trim().slice(0, 80)).filter(Boolean).slice(0, 12)
    : [];
  const password = typeof body?.password === "string" ? body.password : "";
  const redirectTo = typeof body?.redirect_url === "string" &&
      body.redirect_url.startsWith("studentmanager://login-callback")
    ? body.redirect_url
    : "studentmanager://login-callback";
  if (isSignup && (fullName.length < 2 || !stage || !subject || password.length < 8)) {
    return reply(400, { ok: false, code: "INVALID_SIGNUP_DETAILS" });
  }

  const admin = createClient(url, serviceKey, { auth: { persistSession: false, autoRefreshToken: false } });

  // Check Auth by email before asking GoTrue to issue a signup OTP.
  // This prevents a request for an unrelated phone from changing metadata or
  // invalidating a pending confirmation token on an existing account.
  let existingSignupUserId: string | null = null;
  let existingUserMetadata: Record<string, unknown> | null = null;
  if (isSignup) {
    const { data: authMatches, error: authLookupError } = await admin.rpc(
      "lookup_madar_auth_user_by_email_v1",
      { p_email: email },
    );

    if (authLookupError) {
      console.error("Madar OTP existing Auth user lookup failed");
      return reply(503, { ok: false, code: "ACCOUNT_LOOKUP_UNAVAILABLE" });
    }

    const matches = Array.isArray(authMatches) ? authMatches : [];
    if (matches.length > 1) {
      return reply(409, {
        ok: false,
        code: "ACCOUNT_MATCH_AMBIGUOUS",
        message: "تعذر تحديد الحساب المرتبط بهذا البريد. تواصل مع الدعم.",
      });
    }

    const existingAuthUser = matches[0];
    if (existingAuthUser) {
      const existingId = typeof existingAuthUser.user_id === "string"
        ? existingAuthUser.user_id
        : "";
      const existingEmail = typeof existingAuthUser.email === "string"
        ? existingAuthUser.email.toLowerCase()
        : "";
      const appMetadata = existingAuthUser.app_metadata &&
          typeof existingAuthUser.app_metadata === "object"
        ? existingAuthUser.app_metadata as Record<string, unknown>
        : {};
      const userMetadata = existingAuthUser.user_metadata &&
          typeof existingAuthUser.user_metadata === "object"
        ? existingAuthUser.user_metadata as Record<string, unknown>
        : {};

      if (
        !existingId ||
        existingEmail !== email ||
        existingAuthUser.email_confirmed_at ||
        appMetadata.account_origin === "madar_family"
      ) {
        return reply(409, {
          ok: false,
          code: "SIGNUP_NOT_AVAILABLE",
          message: "تعذر إنشاء الحساب بهذا البريد. سجّل الدخول إذا كان لديك حساب بالفعل.",
        });
      }

      const { data: teacher, error: teacherError } = await admin
        .from("teachers")
        .select("id, email, phone_number")
        .eq("id", existingId)
        .maybeSingle();

      if (teacherError) {
        console.error("Madar OTP existing teacher lookup failed");
        return reply(503, { ok: false, code: "ACCOUNT_LOOKUP_UNAVAILABLE" });
      }

      const teacherPhone = typeof teacher?.phone_number === "string"
        ? phoneParts(teacher.phone_number)
        : null;
      const savedPhone = typeof userMetadata.phone === "string"
        ? phoneParts(userMetadata.phone)
        : null;
      const teacherEmail = typeof teacher?.email === "string"
        ? teacher.email.toLowerCase()
        : "";

      if (
        !teacher ||
        teacherEmail !== email ||
        teacherPhone?.local !== phone.local ||
        (savedPhone && savedPhone.local !== phone.local)
      ) {
        return reply(409, {
          ok: false,
          code: "SIGNUP_NOT_AVAILABLE",
          message: "تعذر استكمال التسجيل بهذه البيانات. راجع البريد ورقم الهاتف أو سجّل الدخول.",
        });
      }

      existingSignupUserId = existingId;
      existingUserMetadata = {
        ...userMetadata,
        phone: typeof userMetadata.phone === "string"
          ? userMetadata.phone
          : phone.local,
      };
    }
  }

  if (!isSignup) {
    const { data, error } = await admin.auth.admin.getUserById(userId);
    const existing = data?.user;
    const savedPhone = typeof existing?.user_metadata?.phone === "string"
      ? phoneParts(existing.user_metadata.phone)
      : null;
    if (
      error || !existing || existing.email?.toLowerCase() !== email ||
      existing.email_confirmed_at || savedPhone?.local !== phone.local
    ) return reply(403, { ok: false, code: "VERIFICATION_SESSION_INVALID" });

    const { data: teacher, error: teacherError } = await admin.from("teachers")
      .select("id, phone_number").eq("id", userId).maybeSingle();
    const teacherPhone = typeof teacher?.phone_number === "string" ? phoneParts(teacher.phone_number) : null;
    if (teacherError || !teacher || teacherPhone?.local !== phone.local) {
      return reply(403, { ok: false, code: "VERIFICATION_SESSION_INVALID" });
    }
    existingUserMetadata = existing.user_metadata ?? {};
  }

  const reservedUserId = isSignup ? existingSignupUserId : userId;
  // Both initial signup and resend must issue an email-confirmation token.
  // A magic-link token belongs to the recovery flow and cannot activate a pending teacher.
  const reservationAction = "signup";
  const webhookId = crypto.randomUUID();
  const phoneHash = await sha256(phone.intl);
  const { data: reserveData, error: reserveError } = await admin.rpc("madar_whatsapp_signup_otp_reserve_v1", {
    p_webhook_id: webhookId,
    p_user_id: reservedUserId,
    p_phone_hash: phoneHash,
    p_phone_last4: phone.local.slice(-4),
    p_email_action_type: reservationAction,
  });
  const reserve = Array.isArray(reserveData) ? reserveData[0] : reserveData;
  if (reserveError || !reserve?.eligible) {
    const limited = reserve?.reason === "RATE_LIMITED";
    return reply(limited ? 429 : 503, {
      ok: false,
      code: limited ? "RATE_LIMITED" : "OTP_RESERVATION_FAILED",
      message: limited ? "وصلت لحد طلبات التحقق. حاول بعد قليل." : "تعذر بدء التحقق. حاول مرة أخرى.",
    });
  }

  let chatId: string | null = null;
  try {
    const checkUrl = `${wahaBase}/api/contacts/check-exists?phone=${encodeURIComponent(phone.intl)}&session=${SESSION}`;
    const checkRes = await timedFetch(checkUrl, {
      headers: { "X-Api-Key": wahaKey, Accept: "application/json" },
    }, 8000);
    if (!checkRes.ok) throw new Error(`WAHA_CONTACT_HTTP_${checkRes.status}`);
    chatId = chatIdFrom(await checkRes.json());
    if (!chatId) {
      await updateAttempt(admin, webhookId, {
        user_id: reservedUserId,
        whatsapp_status: "not_eligible",
        whatsapp_reason: "NUMBER_NOT_ON_WHATSAPP",
      });
      return reply(422, {
        ok: false,
        user_id: reservedUserId,
        code: "WHATSAPP_RECIPIENT_UNAVAILABLE",
        message: "رقم الهاتف غير متاح على واتساب. راجع الرقم وحاول مرة أخرى.",
      });
    }
  } catch (error) {
    await updateAttempt(admin, webhookId, {
      user_id: reservedUserId,
      whatsapp_status: "failed",
      whatsapp_reason: error instanceof Error ? error.message.slice(0, 80) : "WAHA_CONTACT_FAILED",
    });
    return reply(503, { ok: false, user_id: reservedUserId, code: "WHATSAPP_UNAVAILABLE" });
  }

  let actualUserId = reservedUserId || "";
  let responseOtpKind: string | null = null;
  const resumingExistingSignup = isSignup && Boolean(existingSignupUserId);
  try {
    let generated: any;
    if (isSignup && !resumingExistingSignup) {
      generated = await admin.auth.admin.generateLink({
        type: "signup",
        email,
        password,
        options: {
          data: {
            full_name: fullName,
            phone: phone.local,
            educational_stage: stage,
            subject,
            subjects,
          },
          redirectTo,
        },
      });
    } else {
      // Existing unconfirmed users must receive a fresh signup-confirmation token.
      // The empty password is safe here: Supabase Auth only requires a password
      // when creating a new user; this branch was authenticated against an existing
      // unconfirmed user above and the password is never changed.
      generated = await admin.auth.admin.generateLink({
        type: "signup",
        email,
        password: "",
        options: {
          data: existingUserMetadata ?? {},
          redirectTo,
        },
      });
    }

    if (generated.error || !generated.data?.user?.id || !generated.data?.properties?.email_otp) {
      await updateAttempt(admin, webhookId, {
        user_id: actualUserId || null,
        whatsapp_status: isSignup ? "not_eligible" : "failed",
        whatsapp_reason: "SUPABASE_LINK_GENERATION_FAILED",
      });
      return reply(isSignup ? 409 : 503, {
        ok: false,
        user_id: actualUserId || null,
        code: isSignup ? "SIGNUP_NOT_AVAILABLE" : "RESEND_NOT_AVAILABLE",
        message: isSignup
          ? "تعذر إنشاء الحساب بهذا البريد. لو لديك حساب بالفعل، سجّل الدخول أو استعد كلمة المرور."
          : "تعذر إنشاء رمز جديد. حاول بعد قليل.",
      });
    }

    actualUserId = generated.data.user.id;
    responseOtpKind = "signup";
    if (resumingExistingSignup && actualUserId !== existingSignupUserId) {
      await updateAttempt(admin, webhookId, {
        user_id: existingSignupUserId,
        whatsapp_status: "failed",
        whatsapp_reason: "EXISTING_SIGNUP_ID_MISMATCH",
      });
      return reply(409, {
        ok: false,
        user_id: existingSignupUserId,
        code: "ACCOUNT_RESUME_MISMATCH",
        message: "تعذر استكمال الحساب السابق. تواصل مع الدعم.",
      });
    }
    const code = generated.data.properties.email_otp;
    if (typeof code !== "string" || code.length !== OTP_LENGTH || !/^\d+$/.test(code)) {
      await updateAttempt(admin, webhookId, {
        user_id: actualUserId,
        whatsapp_status: "failed",
        whatsapp_reason: "SUPABASE_OTP_LENGTH_MISMATCH",
      });
      return reply(503, { ok: false, user_id: actualUserId, code: "OTP_CONFIGURATION_MISMATCH", otp_kind: responseOtpKind });
    }

    const { data: actualData, error: actualError } = await admin.auth.admin.getUserById(actualUserId);
    const actual = actualData?.user;
    const actualPhone = typeof actual?.user_metadata?.phone === "string" ? phoneParts(actual.user_metadata.phone) : null;
    if (
      actualError || !actual || actual.email?.toLowerCase() !== email ||
      actual.email_confirmed_at || actualPhone?.local !== phone.local
    ) {
      await updateAttempt(admin, webhookId, {
        user_id: actualUserId,
        whatsapp_status: "not_eligible",
        whatsapp_reason: "SIGNUP_USER_NOT_CREATED_OR_MISMATCHED",
      });
      return reply(409, {
        ok: false,
        code: "SIGNUP_NOT_AVAILABLE",
        otp_kind: responseOtpKind,
        message: "تعذر إنشاء الحساب بهذا البريد. لو لديك حساب بالفعل، سجّل الدخول أو استعد كلمة المرور.",
      });
    }

    const { data: teacher, error: teacherError } = await admin.from("teachers")
      .select("id, phone_number").eq("id", actualUserId).maybeSingle();
    const profilePhone = typeof teacher?.phone_number === "string" ? phoneParts(teacher.phone_number) : null;
    if (teacherError || !teacher || profilePhone?.local !== phone.local) {
      await updateAttempt(admin, webhookId, {
        user_id: actualUserId,
        whatsapp_status: "failed",
        whatsapp_reason: "TEACHER_PROFILE_NOT_READY",
      });
      return reply(503, {
        ok: false,
        user_id: actualUserId,
        code: "TEACHER_PROFILE_NOT_READY",
        otp_kind: responseOtpKind,
        message: "تم إنشاء الحساب لكن ملف المدرس لم يجهز بعد. أعد المحاولة.",
      });
    }

    await updateAttempt(admin, webhookId, { user_id: actualUserId });

    const recipientName = typeof actual.user_metadata?.full_name === "string"
      ? actual.user_metadata.full_name
      : fullName;
    const deliveryStartedAt = Date.now();

    // Start both providers together with the exact same Supabase-generated OTP.
    const [emailDelivery, whatsappDelivery] = await Promise.all([
      sendSignupOtpEmail(email, code, recipientName),
      (async () => {
        const startedAt = Date.now();
        const message = buildWhatsAppOtpText(code);
        let providerMessageId: string | null = null;
        let reason = "WAHA_SEND_FAILED";
        try {
          const sendRes = await timedFetch(`${wahaBase}/api/sendText`, {
            method: "POST",
            headers: { "X-Api-Key": wahaKey, "Content-Type": "application/json", Accept: "application/json" },
            body: JSON.stringify({ session: SESSION, chatId, text: message }),
          }, 12000);
          if (sendRes.ok) {
            try {
              providerMessageId = messageIdFrom(await sendRes.json());
              reason = providerMessageId ? "SENT" : "WAHA_MESSAGE_ID_MISSING";
            } catch {
              reason = "WAHA_RESPONSE_INVALID";
            }
          } else {
            reason = `WAHA_SEND_HTTP_${sendRes.status}`;
          }
        } catch (error) {
          reason = error instanceof DOMException && error.name === "AbortError"
            ? "WAHA_SEND_TIMEOUT"
            : "WAHA_SEND_NETWORK";
        }

        const elapsedMs = Date.now() - startedAt;
        if (!providerMessageId && chatId) {
          providerMessageId = await findSentMessage(wahaBase, wahaKey, chatId, message, startedAt);
          if (providerMessageId) reason = "SENT_RECONCILED";
        }
        return { providerMessageId, reason, elapsedMs };
      })(),
    ]);

    let whatsappConfirmed = false;
    let whatsappReason = whatsappDelivery.reason;
    if (whatsappDelivery.providerMessageId) {
      try {
        const { data: completed, error: completeError } = await admin.rpc("complete_madar_otp_send_v1", {
          p_webhook_id: webhookId,
          p_provider_message_id: whatsappDelivery.providerMessageId,
          p_chat_id: chatId,
          p_waha_ms: whatsappDelivery.elapsedMs,
        });
        whatsappConfirmed = !completeError && completed?.ok === true && completed?.ack !== -1;
        if (!whatsappConfirmed) whatsappReason = "ACK_LINK_PERSISTENCE_FAILED";
      } catch {
        whatsappReason = "ACK_LINK_PERSISTENCE_FAILED";
      }
    }

    const trackingSaved = await updateAttempt(admin, webhookId, {
      user_id: actualUserId,
      email_status: emailDelivery.ok ? "sent" : "failed",
      email_reason: emailDelivery.reason,
      email_ms: emailDelivery.elapsedMs,
      ...(whatsappConfirmed
        ? {}
        : {
            whatsapp_status: "failed",
            whatsapp_reason: whatsappReason,
            chat_id: chatId,
            waha_message_id: whatsappDelivery.providerMessageId,
            waha_ms: whatsappDelivery.elapsedMs,
          }),
    });

    if (!trackingSaved) {
      console.error("Madar dual-channel OTP status could not be persisted");
      return reply(503, {
        ok: false,
        user_id: actualUserId,
        code: "DELIVERY_TRACKING_FAILED",
        delivery_status: "unknown",
        channels: {
          email: emailDelivery.ok ? "sent" : "failed",
          whatsapp: whatsappConfirmed ? "sent" : "failed",
        },
        message: "تم تنفيذ محاولات الإرسال لكن تعذر حفظ حالة التسليم. أعد إرسال رمز جديد.",
      });
    }

    if (!emailDelivery.ok || !whatsappConfirmed) {
      const emailState = emailDelivery.ok ? "sent" : "failed";
      const whatsappState = whatsappConfirmed ? "sent" : "failed";
      const message = !emailDelivery.ok && !whatsappConfirmed
        ? "تعذر إرسال رمز التحقق إلى البريد الإلكتروني وواتساب. أعد المحاولة بعد قليل."
        : !emailDelivery.ok
        ? "تم إرسال الرمز إلى واتساب، لكن تعذر إرساله إلى البريد الإلكتروني. أعد إرسال رمز جديد للمحاولة على القناتين."
        : "تم إرسال الرمز إلى البريد الإلكتروني، لكن تعذر تأكيد إرساله إلى واتساب. أعد إرسال رمز جديد للمحاولة على القناتين.";
      return reply(503, {
        ok: false,
        user_id: actualUserId,
        code: "DUAL_CHANNEL_DELIVERY_FAILED",
        delivery_status: "partial",
        channels: { email: emailState, whatsapp: whatsappState },
        email_reason: emailDelivery.reason,
        whatsapp_reason: whatsappReason,
        otp_kind: responseOtpKind,
        message,
      });
    }

    return reply(200, {
      ok: true,
      user_id: actualUserId,
      delivery_status: "sent",
      channels: { email: "sent", whatsapp: "sent" },
      otp_kind: responseOtpKind,
      elapsed_ms: Date.now() - deliveryStartedAt,
      message: isSignup
        ? "تم إرسال نفس رمز التحقق المكوّن من 8 أرقام إلى البريد الإلكتروني وواتساب."
        : "تم إرسال رمز تحقق جديد إلى البريد الإلكتروني وواتساب.",
    });
  } catch (error) {
    await updateAttempt(admin, webhookId, {
      user_id: actualUserId || null,
      whatsapp_status: "failed",
      whatsapp_reason: "UNEXPECTED_DELIVERY_ERROR",
    });
    console.error("Madar WhatsApp OTP failed", error instanceof Error ? error.name : "unknown_error");
    return reply(503, {
      ok: false,
      user_id: actualUserId || null,
      code: "WHATSAPP_OTP_FAILED",
      otp_kind: responseOtpKind,
      message: "تعذر إرسال رمز واتساب الآن. حاول مرة أخرى.",
    });
  }
});

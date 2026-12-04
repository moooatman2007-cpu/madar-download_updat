export const corsHeaders: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers":
    "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
};

export const MAX_RECEIPT_BYTES = 5 * 1024 * 1024;
const IN_FLIGHT_LOCK_TTL_MS = 60_000;
const COMPLETED_CACHE_TTL_MS = 30 * 60_000;
const MAX_COMPLETED_CACHE_SIZE = 500;

export interface TeacherProfileRow {
  id: string;
  full_name?: string | null;
  phone_number?: string | null;
  account_status?: string | null;
}

export interface SubscriptionPlanRow {
  id: string;
  code?: string | null;
  name?: string | null;
  monthly_price?: number | string | null;
  is_active?: boolean | null;
}

export interface CompletedSendEntry {
  messageId: string;
  receiptReference: string;
  sessionName: string;
  completedAt: number;
}

export interface InFlightSendEntry {
  startedAt: number;
}

export interface SendReceiptDeps {
  supabaseUrl: string;
  supabaseAnonKey: string;
  supabaseServiceRoleKey: string;
  wahaBaseUrl: string;
  wahaApiKey: string;
  wahaManagerSession: string;
  subscriptionReceiptWhatsapp: string;
  getUser: (
    authHeader: string,
  ) => Promise<{ user: { id: string } | null; error: unknown }>;
  getTeacherById: (
    teacherId: string,
  ) => Promise<{ data: TeacherProfileRow | null; error: unknown }>;
  getPlanById: (
    planId: string,
  ) => Promise<{ data: SubscriptionPlanRow | null; error: unknown }>;
  findExistingRequestByIdempotencyKey: (
    teacherId: string,
    idempotencyKey: string,
  ) => Promise<{
    data: {
      id: string;
      status?: string | null;
      receipt_delivery_status?: string | null;
      receipt_delivery_reference?: string | null;
    } | null;
    error: unknown;
  }>;
  submitWhatsAppRequest: (
    authHeader: string,
    params: {
      p_plan_id: string;
      p_billing_period: string;
      p_payment_method: string;
      p_payer_phone: string;
      p_transfer_reference: string | null;
      p_idempotency_key: string;
    },
  ) => Promise<{ data: Record<string, unknown> | null; error: unknown }>;
  updateReceiptDelivery: (
    requestId: string,
    deliveryStatus: "sending" | "sent" | "failed",
    deliveryReference?: string | null,
  ) => Promise<{ error: unknown }>;
  isActiveAdmin?: (userId: string) => Promise<boolean>;
  getActiveAdminSession?: (
    targetPhone: string,
  ) => Promise<{ sessionName: string | null; connectedPhone: string | null; status: string | null; error?: string }>;
  inFlightSends?: Map<string, InFlightSendEntry>;
  completedSends?: Map<string, CompletedSendEntry>;
  fetchImpl?: (url: string, init?: RequestInit) => Promise<Response>;
  logInfo?: (...args: unknown[]) => void;
  logWarn?: (...args: unknown[]) => void;
  logError?: (...args: unknown[]) => void;
}

const defaultInFlightSends = new Map<string, InFlightSendEntry>();
const defaultCompletedSends = new Map<string, CompletedSendEntry>();

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      ...corsHeaders,
      "Content-Type": "application/json",
    },
  });
}

export function normalizeWhatsAppPhone(phone: string): string {
  let clean = (phone || "").replace(/[^\d]/g, "");
  if (clean.startsWith("01") && clean.length === 11) {
    clean = "2" + clean;
  } else if (clean.startsWith("0020")) {
    clean = clean.substring(2);
  }
  return clean;
}

export function isWorkingStatus(status: unknown): boolean {
  if (typeof status !== "string") return false;
  const upper = status.trim().toUpperCase();
  return upper === "WORKING" || upper === "CONNECTED";
}

export function extractWahaMessageId(resData: unknown): string | null {
  if (!resData || typeof resData !== "object") return null;
  const obj = resData as Record<string, unknown>;
  if (typeof obj.id === "string" && obj.id.trim().length > 0) {
    return obj.id.trim();
  }
  if (obj.id && typeof obj.id === "object") {
    const idObj = obj.id as Record<string, unknown>;
    if (typeof idObj._serialized === "string" && idObj._serialized.trim().length > 0) {
      return idObj._serialized.trim();
    }
    if (typeof idObj.id === "string" && idObj.id.trim().length > 0) {
      return idObj.id.trim();
    }
  }
  if (typeof obj.messageId === "string" && obj.messageId.trim().length > 0) {
    return obj.messageId.trim();
  }
  if (obj.key && typeof obj.key === "object") {
    const keyObj = obj.key as Record<string, unknown>;
    if (typeof keyObj.id === "string" && keyObj.id.trim().length > 0) {
      return keyObj.id.trim();
    }
  }
  if (typeof obj._serialized === "string" && obj._serialized.trim().length > 0) {
    return obj._serialized.trim();
  }
  return null;
}

export function normalizeDeclaredMime(mimeType: unknown): string | null {
  if (typeof mimeType !== "string") return null;
  const norm = mimeType.trim().toLowerCase();
  if (norm === "image/jpg" || norm === "image/jpeg") return "image/jpeg";
  if (norm === "image/png") return "image/png";
  if (norm === "image/webp") return "image/webp";
  if (norm === "application/pdf") return "application/pdf";
  return null;
}

export function detectMimeTypeFromBytes(bytes: Uint8Array): string | null {
  if (bytes.length >= 5) {
    if (bytes[0] === 0x25 && bytes[1] === 0x50 && bytes[2] === 0x44 && bytes[3] === 0x46 && bytes[4] === 0x2d) {
      return "application/pdf";
    }
  }
  if (bytes.length >= 3) {
    if (bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff) {
      return "image/jpeg";
    }
  }
  if (bytes.length >= 8) {
    if (
      bytes[0] === 0x89 && bytes[1] === 0x50 && bytes[2] === 0x4e && bytes[3] === 0x47 &&
      bytes[4] === 0x0d && bytes[5] === 0x0a && bytes[6] === 0x1a && bytes[7] === 0x0a
    ) {
      return "image/png";
    }
  }
  if (bytes.length >= 12) {
    if (
      bytes[0] === 0x52 && bytes[1] === 0x49 && bytes[2] === 0x46 && bytes[3] === 0x46 &&
      bytes[8] === 0x57 && bytes[9] === 0x45 && bytes[10] === 0x42 && bytes[11] === 0x50
    ) {
      return "image/webp";
    }
  }
  return null;
}

export function stripDataUrlPrefix(rawBase64: string): string {
  const trimmed = rawBase64.trim();
  const commaIdx = trimmed.indexOf(",");
  if (trimmed.toLowerCase().startsWith("data:") && commaIdx !== -1) {
    return trimmed.slice(commaIdx + 1).replace(/\s+/g, "");
  }
  return trimmed.replace(/\s+/g, "");
}

export function decodeBase64Bytes(cleanBase64: string): Uint8Array | null {
  if (!cleanBase64 || !/^[A-Za-z0-9+/]+={0,2}$/.test(cleanBase64)) {
    return null;
  }
  try {
    const binary = atob(cleanBase64);
    const bytes = new Uint8Array(binary.length);
    for (let i = 0; i < binary.length; i++) {
      bytes[i] = binary.charCodeAt(i);
    }
    return bytes;
  } catch {
    return null;
  }
}

export function sanitizeFileName(rawName: unknown, mimeType: string): string {
  const ext = mimeType === "application/pdf"
    ? "pdf"
    : mimeType === "image/png"
    ? "png"
    : mimeType === "image/webp"
    ? "webp"
    : "jpg";
  if (typeof rawName !== "string" || !rawName.trim()) {
    return `receipt.${ext}`;
  }
  const base = rawName
    .split("/").pop()!
    .split("\\").pop()!
    .replace(/[^A-Za-z0-9._-]/g, "_")
    .replace(/^_+|_+$/g, "");
  if (!base) return `receipt.${ext}`;
  return base.includes(".") ? base : `${base}.${ext}`;
}

export function buildReceiptCaption(params: {
  teacherName: string;
  teacherId: string;
  planName: string;
  billingPeriod: string;
  price: number;
  requestId: string;
  payerPhone?: string | null;
  transferReference?: string | null;
}): string {
  const safeTeacherName = params.teacherName.trim() || "غير محدد";
  const safePlanName = params.planName.trim() || "غير محددة";
  const periodLabel = params.billingPeriod === "annual" ? "سنوي" : "شهري";
  const formattedPrice = Number.isInteger(params.price)
    ? `${params.price} ج.م`
    : `${params.price.toFixed(2)} ج.م`;

  const lines = [
    "إيصال اشتراك جديد - مدار",
    "",
    `اسم المدرس: ${safeTeacherName}`,
    `معرّف المدرس: ${params.teacherId}`,
    `الباقة: ${safePlanName} (${periodLabel})`,
    `قيمة الاشتراك: ${formattedPrice}`,
    `رقم طلب الاشتراك: ${params.requestId}`,
  ];

  if (params.payerPhone && params.payerPhone.trim()) {
    lines.push(`رقم هاتف المحوّل: ${params.payerPhone.trim()}`);
  }
  if (params.transferReference && params.transferReference.trim()) {
    lines.push(`رقم العملية: ${params.transferReference.trim()}`);
  }

  lines.push("");
  lines.push("يرجى مراجعة الإيصال واعتماد الطلب.");
  return lines.join("\n");
}

export function redactSensitiveString(input: string, knownSecrets: string[] = []): string {
  let out = input;
  for (const secret of knownSecrets) {
    if (secret && secret.trim().length >= 4) {
      out = out.split(secret).join("[REDACTED]");
    }
  }
  out = out.replace(/Bearer\s+[A-Za-z0-9._-]+/gi, "Bearer [REDACTED]");
  out = out.replace(/data:[a-zA-Z0-9.+/-]+;base64,[A-Za-z0-9+/=]+/gi, "[REDACTED_BASE64]");
  if (out.length > 600) {
    out = `${out.slice(0, 600)}...[truncated]`;
  }
  return out;
}

export function redactSensitiveData(
  value: unknown,
  knownSecrets: string[] = [],
  depth = 0,
): unknown {
  if (value === null || value === undefined) return value;
  if (depth > 6) return "[MAX_DEPTH]";

  if (typeof value === "string") {
    if (value.length > 120 && /^[A-Za-z0-9+/=\s]+$/.test(value)) {
      return "[REDACTED_BASE64]";
    }
    return redactSensitiveString(value, knownSecrets);
  }

  if (typeof value === "number" || typeof value === "boolean") {
    return value;
  }

  if (Array.isArray(value)) {
    return value.slice(0, 20).map((item) => redactSensitiveData(item, knownSecrets, depth + 1));
  }

  if (typeof value === "object") {
    const obj = value as Record<string, unknown>;
    const sanitized: Record<string, unknown> = {};
    const sensitiveKeyRegex =
      /^(key|hmac_key|secret|token|access_token|refresh_token|password|authorization|x-api-key|apikey|fileBase64|data|base64|qr|qr_base64)$/i;
    for (const [k, v] of Object.entries(obj)) {
      if (sensitiveKeyRegex.test(k)) {
        sanitized[k] = "[REDACTED]";
      } else {
        sanitized[k] = redactSensitiveData(v, knownSecrets, depth + 1);
      }
    }
    return sanitized;
  }

  return String(value);
}

async function fetchWithTimeout(
  fetchImpl: (url: string, init?: RequestInit) => Promise<Response>,
  url: string,
  options: RequestInit = {},
  timeoutMs = 15_000,
): Promise<Response> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const res = await fetchImpl(url, { ...options, signal: controller.signal });
    clearTimeout(timer);
    return res;
  } catch (err) {
    clearTimeout(timer);
    throw err;
  }
}

async function readResponseJsonOrText(res: Response): Promise<unknown> {
  try {
    const text = await res.text();
    if (!text) return null;
    try {
      return JSON.parse(text);
    } catch {
      return text;
    }
  } catch {
    return null;
  }
}

async function resolveManagerSession(
  fetchImpl: (url: string, init?: RequestInit) => Promise<Response>,
  wahaBaseUrl: string,
  wahaHeaders: Record<string, string>,
  configuredManagerSession: string,
): Promise<{ sessionName: string | null; statusCode: number; error?: string }> {
  const explicit = configuredManagerSession.trim();

  if (explicit) {
    if (explicit.toLowerCase().startsWith("teacher_")) {
      return {
        sessionName: null,
        statusCode: 500,
        error: "إعداد جلسة الإدارة غير صالح: لا يمكن استخدام جلسة مدرس لإرسال إيصالات الاشتراك.",
      };
    }

    try {
      const res = await fetchWithTimeout(
        fetchImpl,
        `${wahaBaseUrl}/api/sessions/${encodeURIComponent(explicit)}`,
        { method: "GET", headers: wahaHeaders },
        6000,
      );
      if (!res.ok) {
        return {
          sessionName: null,
          statusCode: 502,
          error: "تعذر الوصول إلى جلسة واتساب الإدارة الحالية. يرجى التأكد من اتصال واتساب الإدارة.",
        };
      }
      const data = (await readResponseJsonOrText(res)) as Record<string, unknown> | null;
      if (!data || !isWorkingStatus(data.status)) {
        return {
          sessionName: null,
          statusCode: 503,
          error: "جلسة واتساب الإدارة غير متصلة حالياً. يرجى المحاولة بعد قليل.",
        };
      }
      return { sessionName: explicit, statusCode: 200 };
    } catch {
      return {
        sessionName: null,
        statusCode: 502,
        error: "تعذر الاتصال بخادم واتساب الإدارة حالياً. يرجى إعادة المحاولة.",
      };
    }
  }

  try {
    const res = await fetchWithTimeout(
      fetchImpl,
      `${wahaBaseUrl}/api/sessions`,
      { method: "GET", headers: wahaHeaders },
      6000,
    );
    if (!res.ok) {
      return {
        sessionName: null,
        statusCode: 502,
        error: "تعذر التحقق من جلسة واتساب الإدارة المتصلة حالياً.",
      };
    }
    const sessions = await readResponseJsonOrText(res);
    if (!Array.isArray(sessions)) {
      return {
        sessionName: null,
        statusCode: 503,
        error: "لم يتم العثور على جلسة واتساب الإدارة متصلة حالياً.",
      };
    }

    const nonTeacherWorking = sessions.filter((s: any) =>
      s &&
      typeof s.name === "string" &&
      s.name.trim().length > 0 &&
      !s.name.trim().toLowerCase().startsWith("teacher_") &&
      isWorkingStatus(s.status)
    );

    if (nonTeacherWorking.length === 0) {
      return {
        sessionName: null,
        statusCode: 503,
        error: "جلسة واتساب الإدارة غير متصلة حالياً. يرجى التحقق من ربط جلسة المدير.",
      };
    }

    const preferredOrder = ["default", "manager", "admin", "madar"];
    for (const candidate of preferredOrder) {
      const match = nonTeacherWorking.find(
        (s: any) => s.name.trim().toLowerCase() === candidate,
      );
      if (match) {
        return { sessionName: match.name.trim(), statusCode: 200 };
      }
    }

    if (nonTeacherWorking.length === 1) {
      return { sessionName: nonTeacherWorking[0].name.trim(), statusCode: 200 };
    }

    return {
      sessionName: null,
      statusCode: 500,
      error: "توجد عدة جلسات واتساب غير مخصصة للمدرسين؛ يرجى تحديد WAHA_MANAGER_SESSION على الخادم.",
    };
  } catch {
    return {
      sessionName: null,
      statusCode: 502,
      error: "تعذر الاتصال بخادم واتساب الإدارة حالياً. يرجى إعادة المحاولة.",
    };
  }
}

async function resolveManagerChatId(
  fetchImpl: (url: string, init?: RequestInit) => Promise<Response>,
  wahaBaseUrl: string,
  wahaHeaders: Record<string, string>,
  sessionName: string,
  formattedPhone: string,
): Promise<{ chatId: string | null; statusCode: number; error?: string }> {
  const sessionEnc = encodeURIComponent(sessionName);
  const phoneEnc = encodeURIComponent(formattedPhone);

  try {
    const lidRes = await fetchWithTimeout(
      fetchImpl,
      `${wahaBaseUrl}/api/${sessionEnc}/lids/pn/${phoneEnc}`,
      { method: "GET", headers: wahaHeaders },
      6000,
    );
    if (lidRes.ok) {
      const lidData = (await readResponseJsonOrText(lidRes)) as Record<string, unknown> | null;
      if (lidData && typeof lidData.lid === "string" && lidData.lid.trim().length > 0) {
        return { chatId: lidData.lid.trim(), statusCode: 200 };
      }
    }
  } catch {
    // Continue
  }

  try {
    const checkRes = await fetchWithTimeout(
      fetchImpl,
      `${wahaBaseUrl}/api/contacts/check-exists?phone=${phoneEnc}&session=${sessionEnc}`,
      { method: "GET", headers: wahaHeaders },
      6000,
    );
    if (checkRes.ok) {
      const checkData = (await readResponseJsonOrText(checkRes)) as Record<string, unknown> | null;
      if (checkData && checkData.numberExists === false) {
        return {
          chatId: null,
          statusCode: 422,
          error: "رقم واتساب الإدارة المحدد في الإعدادات غير مسجل على واتساب.",
        };
      }
      if (checkData && checkData.numberExists) {
        if (typeof checkData.id === "string" && checkData.id.trim().length > 0) {
          return { chatId: checkData.id.trim(), statusCode: 200 };
        }
        if (checkData.id && typeof checkData.id === "object") {
          const idObj = checkData.id as Record<string, unknown>;
          if (typeof idObj._serialized === "string" && idObj._serialized.trim().length > 0) {
            return { chatId: idObj._serialized.trim(), statusCode: 200 };
          }
        }
        if (typeof checkData.chatId === "string" && checkData.chatId.trim().length > 0) {
          return { chatId: checkData.chatId.trim(), statusCode: 200 };
        }
      }
    }
  } catch {
    // Fall back
  }

  return { chatId: `${formattedPhone}@c.us`, statusCode: 200 };
}

export async function handleSendSubscriptionReceiptRequest(
  req: Request,
  deps: SendReceiptDeps,
): Promise<Response> {
  if (req.method === "OPTIONS") {
    return new Response("ok", { status: 200, headers: corsHeaders });
  }

  if (req.method === "GET") {
    const url = new URL(req.url);
    if (url.searchParams.get("action") !== "health") {
      return jsonResponse({ success: false, error: "NOT_FOUND" }, 404);
    }

    const rawAuthHeader = req.headers.get("Authorization") || "";
    if (!rawAuthHeader || !rawAuthHeader.toLowerCase().startsWith("bearer ")) {
      return jsonResponse({ success: false, error: "UNAUTHORIZED" }, 401);
    }

    const { user, error: authError } = await deps.getUser(rawAuthHeader);
    if (authError || !user || !user.id) {
      return jsonResponse({ success: false, error: "UNAUTHORIZED" }, 401);
    }

    const isAdmin = typeof deps.isActiveAdmin === "function"
      ? await deps.isActiveAdmin(user.id)
      : false;
    if (!isAdmin) {
      return jsonResponse({ success: false, error: "FORBIDDEN_ADMIN_ONLY" }, 403);
    }

    const secretsPresent = Boolean(
      deps.supabaseUrl &&
      deps.supabaseAnonKey &&
      deps.supabaseServiceRoleKey &&
      deps.wahaBaseUrl &&
      deps.wahaApiKey &&
      deps.wahaManagerSession &&
      deps.subscriptionReceiptWhatsapp,
    );

    const checks = {
      secrets_present: secretsPresent,
      waha_reachable: false,
      waha_api_authenticated: false,
      manager_session_active: false,
      database_session_match: false,
      manager_phone_match: false,
    };

    if (!secretsPresent) {
      return jsonResponse({ success: false, error: "SECRET_MISSING", checks }, 500);
    }

    if (typeof deps.getActiveAdminSession === "function") {
      const dbSession = await deps.getActiveAdminSession(deps.subscriptionReceiptWhatsapp);
      if (dbSession.sessionName && !dbSession.error) {
        checks.manager_phone_match = true;
        checks.database_session_match =
          dbSession.sessionName.trim() === deps.wahaManagerSession.trim();
      }
    }

    const fetchImpl = deps.fetchImpl || fetch;
    const wahaBaseUrl = deps.wahaBaseUrl.replace(/\/+$/, "");
    let sessionStatus: string | null = null;
    let errorCode: string | null = null;

    try {
      const res = await fetchWithTimeout(
        fetchImpl,
        `${wahaBaseUrl}/api/sessions/${encodeURIComponent(deps.wahaManagerSession.trim())}`,
        {
          method: "GET",
          headers: {
            Accept: "application/json",
            "X-Api-Key": deps.wahaApiKey,
          },
        },
        6000,
      );
      checks.waha_reachable = true;
      if (res.status === 401 || res.status === 403) {
        errorCode = "API_AUTHENTICATION_FAILED";
      } else if (res.status === 404) {
        checks.waha_api_authenticated = true;
        errorCode = "SESSION_MISSING";
      } else if (res.ok) {
        checks.waha_api_authenticated = true;
        const data = (await readResponseJsonOrText(res)) as Record<string, unknown> | null;
        sessionStatus = typeof data?.status === "string" ? data.status.trim().toUpperCase() : null;
        checks.manager_session_active = isWorkingStatus(sessionStatus);
        if (!checks.manager_session_active) {
          errorCode = "SESSION_NOT_CONNECTED";
        }
      } else {
        errorCode = "WAHA_UNEXPECTED_STATUS";
      }
    } catch {
      errorCode = "WAHA_UNREACHABLE";
    }

    if (!errorCode && (!checks.database_session_match || !checks.manager_phone_match)) {
      errorCode = "DATABASE_SESSION_MISMATCH";
    }

    const allOk = Object.values(checks).every(Boolean);
    return jsonResponse(
      {
        success: allOk,
        ...(errorCode ? { error: errorCode } : {}),
        checks,
        session_status: sessionStatus,
      },
      allOk ? 200 : 502,
    );
  }

  if (req.method !== "POST") {
    return jsonResponse({ success: false, message: "Method not allowed" }, 405);
  }

  const fetchImpl = deps.fetchImpl || fetch;
  const logInfo = deps.logInfo || console.log;
  const logWarn = deps.logWarn || console.warn;
  const logError = deps.logError || console.error;

  const wahaBaseUrl = (deps.wahaBaseUrl || "").replace(/\/+$/, "");
  const wahaApiKey = deps.wahaApiKey || "";
  const rawAuthHeader = req.headers.get("Authorization") || "";
  const knownSecrets = [
    wahaApiKey,
    deps.supabaseServiceRoleKey,
    deps.supabaseAnonKey,
    rawAuthHeader.replace(/^Bearer\s+/i, "").trim(),
  ].filter((s) => Boolean(s && s.trim()));
  let requestIdForError: string | null = null;

  function safeLog(level: "info" | "warn" | "error", payload: Record<string, unknown>) {
    const scrubbed = redactSensitiveData(payload, knownSecrets);
    const line = JSON.stringify({
      tag: "SUBSCRIPTION_RECEIPT_WAHA",
      ...(scrubbed as Record<string, unknown>),
    });
    if (level === "error") logError(line);
    else if (level === "warn") logWarn(line);
    else logInfo(line);
  }

  try {
    if (!rawAuthHeader || !rawAuthHeader.toLowerCase().startsWith("bearer ")) {
      return jsonResponse({ success: false, message: "غير مصرح: رمز الجلسة مفقود أو غير صالح." }, 401);
    }

    if (!deps.supabaseServiceRoleKey) {
      return jsonResponse({ success: false, message: "خطأ في تهيئة الخادم: مفتاح الخدمة مفقود." }, 500);
    }

    const { user, error: authError } = await deps.getUser(rawAuthHeader);
    if (authError || !user || !user.id) {
      return jsonResponse({ success: false, message: "انتهت جلسة تسجيل الدخول. يرجى إعادة تسجيل الدخول." }, 401);
    }

    const teacherId = user.id;

    const { data: teacher, error: teacherErr } = await deps.getTeacherById(teacherId);
    if (teacherErr) {
      safeLog("error", {
        phase: "TEACHER_LOOKUP_FAILED",
        teacher_id: teacherId,
        error: teacherErr instanceof Error ? teacherErr.message : String(teacherErr),
      });
      return jsonResponse({ success: false, message: "تعذر التحقق من حساب المعلم." }, 500);
    }
    if (!teacher || !teacher.id) {
      return jsonResponse({ success: false, message: "غير مصرح: المستخدم غير مسجل كمدرس." }, 403);
    }
    if (teacher.account_status && teacher.account_status.toLowerCase().trim() !== "active") {
      return jsonResponse({ success: false, message: "حسابك غير نشط. يرجى التواصل مع الدعم." }, 403);
    }

    let body: Record<string, unknown>;
    try {
      const parsed = await req.json();
      if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
        return jsonResponse({ success: false, message: "بيانات الطلب غير صالحة." }, 400);
      }
      body = parsed as Record<string, unknown>;
    } catch {
      return jsonResponse({ success: false, message: "تنسيق بيانات الطلب غير صالح." }, 400);
    }

    const planId = typeof body.planId === "string" ? body.planId.trim() : "";
    const billingPeriodRaw = typeof body.billingPeriod === "string" ? body.billingPeriod.trim().toLowerCase() : "monthly";
    const billingPeriod = billingPeriodRaw === "annual" ? "annual" : "monthly";
    const paymentMethod = typeof body.paymentMethod === "string" ? body.paymentMethod.trim() : "vodafone_cash";
    const payerPhone = typeof body.payerPhone === "string" ? body.payerPhone.trim() : "";
    const transferReference = typeof body.transferReference === "string" ? body.transferReference.trim() : null;
    const idempotencyKey = typeof body.idempotencyKey === "string" ? body.idempotencyKey.trim() : "";
    const rawFileName = body.fileName;
    const declaredMime = normalizeDeclaredMime(body.mimeType);
    const rawFileBase64 = typeof body.fileBase64 === "string" ? body.fileBase64 : "";

    if (!planId) {
      return jsonResponse({ success: false, message: "يرجى تحديد الباقة المطلوبة." }, 400);
    }
    if (!["monthly", "annual"].includes(billingPeriodRaw)) {
      return jsonResponse({ success: false, message: "مدة الاشتراك غير صالحة." }, 400);
    }
    if (paymentMethod !== "vodafone_cash") {
      return jsonResponse({ success: false, message: "طريقة الدفع غير مدعومة." }, 400);
    }
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(idempotencyKey)) {
      return jsonResponse({ success: false, message: "معرّف الطلب المرجعي مفقود أو غير صالح." }, 400);
    }

    if (!declaredMime) {
      return jsonResponse({ success: false, message: "نوع الملف غير مدعوم. يرجى إرسال صورة (JPG/PNG/WEBP) أو ملف PDF." }, 415);
    }

    if (!rawFileBase64.trim()) {
      return jsonResponse({ success: false, message: "محتوى الإيصال مفقود." }, 400);
    }

    const cleanBase64 = stripDataUrlPrefix(rawFileBase64);
    const maxAllowedBase64Len = Math.ceil(MAX_RECEIPT_BYTES / 3) * 4 + 16;
    if (cleanBase64.length > maxAllowedBase64Len) {
      return jsonResponse({ success: false, message: "حجم الإيصال يتجاوز الحد المسموح به (5 ميجابايت)." }, 413);
    }

    const decodedBytes = decodeBase64Bytes(cleanBase64);
    if (!decodedBytes || decodedBytes.length === 0) {
      return jsonResponse({ success: false, message: "بيانات ملف الإيصال غير صالحة أو تالفة." }, 400);
    }

    if (decodedBytes.length > MAX_RECEIPT_BYTES) {
      return jsonResponse({ success: false, message: "حجم الإيصال يتجاوز الحد المسموح به (5 ميجابايت)." }, 413);
    }

    const detectedMime = detectMimeTypeFromBytes(decodedBytes);
    if (!detectedMime || detectedMime !== declaredMime) {
      return jsonResponse({ success: false, message: "محتوى الملف الحقيقي لا يطابق صيغة الصورة أو PDF المسموح بها." }, 415);
    }

    const safeFileName = sanitizeFileName(rawFileName, detectedMime);

    const { data: plan, error: planErr } = await deps.getPlanById(planId);
    if (planErr || !plan || !plan.id) {
      return jsonResponse({ success: false, message: "الباقة المطلوبة غير متاحة." }, 404);
    }
    if (plan.is_active === false || plan.code === "center") {
      return jsonResponse({ success: false, message: "الباقة المطلوبة غير متاحة للمدرس المستقل." }, 400);
    }
    const monthlyPrice = Number(plan.monthly_price ?? 0);
    if (!Number.isFinite(monthlyPrice) || monthlyPrice <= 0) {
      return jsonResponse({ success: false, message: "الباقة المجانية لا تتطلب إرسال إيصال دفع." }, 400);
    }
    const authoritativePrice = billingPeriod === "annual" ? monthlyPrice * 10 : monthlyPrice;

    // Persist the subscription request BEFORE attempting provider delivery.
    // The database RPC serializes by teacher and replays the same request for the same key.
    if (!wahaBaseUrl) {
      return jsonResponse({ success: false, message: "إعدادات خادم واتساب غير مهيأة على الخادم." }, 500);
    }
    const formattedManagerPhone = normalizeWhatsAppPhone((deps.subscriptionReceiptWhatsapp || "").trim());
    if (!formattedManagerPhone || formattedManagerPhone.length < 10) {
      return jsonResponse({
        success: false,
        message: "رقم واتساب استقبال الإيصالات غير مهيأ بشكل صحيح على الخادم.",
      }, 500);
    }

    const { data: submitted, error: submitError } = await deps.submitWhatsAppRequest(
      rawAuthHeader,
      {
        p_plan_id: planId,
        p_billing_period: billingPeriod,
        p_payment_method: paymentMethod,
        p_payer_phone: payerPhone,
        p_transfer_reference: transferReference && transferReference.trim() ? transferReference.trim() : null,
        p_idempotency_key: idempotencyKey,
      },
    );
    if (submitError || !submitted || submitted.success !== true) {
      safeLog("warn", {
        phase: "SUBSCRIPTION_REQUEST_CREATE_FAILED",
        teacher_id: teacherId,
        idempotency_key: idempotencyKey,
        error: submitError instanceof Error ? submitError.message : String(submitError || ""),
      });
      return jsonResponse(
        { success: false, message: "تعذر إنشاء طلب الاشتراك. تحقق من البيانات ثم أعد المحاولة." },
        409,
      );
    }

    const requestId = String(submitted.request_id || "").trim();
    if (!requestId) {
      return jsonResponse({ success: false, message: "لم يؤكد الخادم إنشاء طلب الاشتراك." }, 502);
    }
    requestIdForError = requestId;
    const requestStatus = String(submitted.status || "pending");

    // Always reload authoritative delivery state after the idempotent RPC call.
    const { data: existingReq, error: existingReqError } =
      await deps.findExistingRequestByIdempotencyKey(teacherId, idempotencyKey);
    if (existingReqError || !existingReq || existingReq.id !== requestId) {
      safeLog("error", {
        phase: "SUBSCRIPTION_REQUEST_RELOAD_FAILED",
        teacher_id: teacherId,
        request_id: requestId,
        error: existingReqError instanceof Error ? existingReqError.message : String(existingReqError || ""),
      });
      return jsonResponse({
        success: false,
        requestId,
        message: "تم إنشاء الطلب لكن تعذر قراءة حالة تسليم الإيصال. أعد المحاولة بنفس الطلب.",
      }, 503);
    }

    const persistedStatus = String(existingReq.receipt_delivery_status || "pending").toLowerCase();
    if (persistedStatus === "sent" && existingReq.receipt_delivery_reference) {
      return jsonResponse({
        success: true,
        duplicatePrevented: true,
        requestId,
        status: requestStatus,
        durationDays: billingPeriod === "annual" ? 365 : 30,
        price: authoritativePrice,
        receiptDeliveryStatus: "sent",
        receiptReference: existingReq.receipt_delivery_reference,
      }, 200);
    }
    if (persistedStatus === "sending") {
      return jsonResponse({
        success: false,
        requestId,
        receiptDeliveryStatus: "sending",
        message: "الإيصال قيد التحقق من محاولة سابقة. لن نعيد الإرسال تلقائيًا حتى لا يصل مرتين.",
      }, 409);
    }
    if (!["pending", "failed"].includes(persistedStatus)) {
      return jsonResponse({
        success: false,
        requestId,
        receiptDeliveryStatus: persistedStatus,
        message: "حالة تسليم الإيصال لا تسمح بإعادة الإرسال.",
      }, 409);
    }

    // A DB compare-and-set claim prevents concurrent invocations from sending twice.
    const claim = await deps.updateReceiptDelivery(requestId, "sending", null);
    if (claim.error) {
      safeLog("info", {
        phase: "RECEIPT_CLAIM_REJECTED",
        teacher_id: teacherId,
        request_id: requestId,
        error: claim.error instanceof Error ? claim.error.message : String(claim.error),
      });
      return jsonResponse({
        success: false,
        duplicatePrevented: true,
        requestId,
        receiptDeliveryStatus: "sending",
        message: "جاري إرسال الإيصال أو التحقق من محاولة سابقة. أعد المحاولة بعد التحقق.",
      }, 409);
    }

    const setDeliveryStatus = async (
      status: "sent" | "failed",
      reference: string | null = null,
    ) => {
      const { error } = await deps.updateReceiptDelivery(requestId, status, reference);
      if (error) {
        safeLog("error", {
          phase: "RECEIPT_DELIVERY_STATE_UPDATE_FAILED",
          teacher_id: teacherId,
          request_id: requestId,
          intended_status: status,
          error: error instanceof Error ? error.message : String(error),
        });
        throw new Error("تعذر حفظ حالة تسليم الإيصال. ستظل المحاولة قيد التحقق لمنع التكرار.");
      }
    };

    try {
      const wahaHeaders: Record<string, string> = {
        "Content-Type": "application/json",
        Accept: "application/json",
      };
      if (wahaApiKey) wahaHeaders["X-Api-Key"] = wahaApiKey;

      const sessionResolution = await resolveManagerSession(
        fetchImpl,
        wahaBaseUrl,
        wahaHeaders,
        deps.wahaManagerSession || "",
      );
      if (!sessionResolution.sessionName) {
        await setDeliveryStatus("failed");
        return jsonResponse({
          success: false,
          requestId,
          receiptDeliveryStatus: "failed",
          message: sessionResolution.error || "جلسة واتساب الإدارة غير متصلة حاليًا.",
        }, sessionResolution.statusCode);
      }
      const managerSessionName = sessionResolution.sessionName;

      const chatResolution = await resolveManagerChatId(
        fetchImpl,
        wahaBaseUrl,
        wahaHeaders,
        managerSessionName,
        formattedManagerPhone,
      );
      if (!chatResolution.chatId) {
        await setDeliveryStatus("failed");
        return jsonResponse({
          success: false,
          requestId,
          receiptDeliveryStatus: "failed",
          message: chatResolution.error || "تعذر تحديد حساب واتساب الإدارة.",
        }, chatResolution.statusCode);
      }

      const isPdf = detectedMime === "application/pdf";
      const wahaEndpoint = isPdf ? "/api/sendFile" : "/api/sendImage";
      const caption = buildReceiptCaption({
        teacherName: teacher.full_name || "غير محدد",
        teacherId,
        planName: plan.name || plan.code || "غير محددة",
        billingPeriod,
        price: authoritativePrice,
        requestId,
        payerPhone,
        transferReference,
      });
      const wahaPayload = {
        session: managerSessionName,
        chatId: chatResolution.chatId,
        file: {
          mimetype: detectedMime,
          filename: safeFileName,
          data: cleanBase64,
        },
        caption,
      };

      const wahaRes = await fetchWithTimeout(
        fetchImpl,
        \`\${wahaBaseUrl}\${wahaEndpoint}\`,
        { method: "POST", headers: wahaHeaders, body: JSON.stringify(wahaPayload) },
        25_000,
      );
      const wahaBody = await readResponseJsonOrText(wahaRes);
      const wahaExplicitError = Boolean(
        wahaBody && typeof wahaBody === "object" &&
          "error" in wahaBody && (wahaBody as Record<string, unknown>).error,
      );

      if (!wahaRes.ok || wahaExplicitError) {
        // Treat explicit client/provider rejection as retryable failure. A 5xx may occur
        // after provider acceptance, so keep "sending" for admin reconciliation.
        if (wahaRes.status >= 400 && wahaRes.status < 500) {
          await setDeliveryStatus("failed");
        }
        safeLog("error", {
          phase: "WAHA_SEND_REJECTED_OR_AMBIGUOUS",
          teacher_id: teacherId,
          request_id: requestId,
          endpoint: wahaEndpoint,
          session: managerSessionName,
          waha_http_status: wahaRes.status,
          waha_response: wahaBody,
        });
        return jsonResponse({
          success: false,
          requestId,
          receiptDeliveryStatus: wahaRes.status >= 400 && wahaRes.status < 500 ? "failed" : "sending",
          waha_http_status: wahaRes.status,
          message: "تعذر تأكيد تسليم الإيصال إلى واتساب. لن تتم إعادة الإرسال تلقائيًا إذا كانت النتيجة غير مؤكدة.",
        }, 502);
      }

      const wahaMessageId = extractWahaMessageId(wahaBody);
      if (!wahaMessageId) {
        safeLog("warn", {
          phase: "WAHA_ACCEPTED_WITHOUT_MESSAGE_ID",
          teacher_id: teacherId,
          request_id: requestId,
          session: managerSessionName,
        });
        return jsonResponse({
          success: false,
          requestId,
          receiptDeliveryStatus: "sending",
          message: "استقبل واتساب الطلب دون مرجع رسالة واضح. تم تعليق إعادة الإرسال لحماية الطلب من التكرار.",
        }, 502);
      }

      const receiptReference = \`whatsapp://waha/\${wahaMessageId}\`;
      await setDeliveryStatus("sent", receiptReference);
      safeLog("info", {
        phase: "WAHA_RECEIPT_SENT_AND_RECORDED",
        teacher_id: teacherId,
        request_id: requestId,
        plan_id: plan.id,
        mime_type: detectedMime,
        bytes_length: decodedBytes.length,
        endpoint: wahaEndpoint,
        session: managerSessionName,
        waha_message_id: wahaMessageId,
      });

      return jsonResponse({
        success: true,
        duplicatePrevented: false,
        requestId,
        status: requestStatus,
        durationDays: billingPeriod === "annual" ? 365 : 30,
        price: authoritativePrice,
        messageId: wahaMessageId,
        receiptReference,
        receiptDeliveryStatus: "sent",
        managerSession: managerSessionName,
      }, 200);
    } catch (sendError) {
      // A timeout or 5xx is ambiguous: leave "sending" until admin reconciles it.
      safeLog("error", {
        phase: "WAHA_DELIVERY_AMBIGUOUS",
        teacher_id: teacherId,
        request_id: requestId,
        error: sendError instanceof Error ? sendError.message : String(sendError),
      });
      return jsonResponse({
        success: false,
        requestId,
        receiptDeliveryStatus: "sending",
        message: "تعذر تأكيد نتيجة الإرسال. تم تعليق إعادة الإرسال التلقائي لتجنب وصول الإيصال مرتين.",
      }, 502);
    }
  } catch (err) {
    safeLog("error", { phase: "UNHANDLED_ERROR", error: err instanceof Error ? err.message : String(err) });
    return jsonResponse({
      success: false,
      requestId: requestIdForError,
      receiptDeliveryStatus: requestIdForError ? "sending" : null,
      message: "حدث خطأ غير متوقع أثناء إرسال الإيصال إلى واتساب الإدارة.",
    }, 502);
  }
}
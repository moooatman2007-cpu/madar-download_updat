export const corsHeaders: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers":
    "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

export const MAX_RECEIPT_BYTES = 5 * 1024 * 1024; // 5 MB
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
  findExistingRequestByIdempotencyKey?: (
    teacherId: string,
    idempotencyKey: string,
  ) => Promise<{ data: { id: string; receipt_path?: string | null; status?: string | null } | null; error: unknown }>;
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
    // %PDF-
    if (
      bytes[0] === 0x25 &&
      bytes[1] === 0x50 &&
      bytes[2] === 0x44 &&
      bytes[3] === 0x46 &&
      bytes[4] === 0x2d
    ) {
      return "application/pdf";
    }
  }
  if (bytes.length >= 3) {
    // JPEG: FF D8 FF
    if (bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff) {
      return "image/jpeg";
    }
  }
  if (bytes.length >= 8) {
    // PNG: 89 50 4E 47 0D 0A 1A 0A
    if (
      bytes[0] === 0x89 &&
      bytes[1] === 0x50 &&
      bytes[2] === 0x4e &&
      bytes[3] === 0x47 &&
      bytes[4] === 0x0d &&
      bytes[5] === 0x0a &&
      bytes[6] === 0x1a &&
      bytes[7] === 0x0a
    ) {
      return "image/png";
    }
  }
  if (bytes.length >= 12) {
    // WEBP: RIFF....WEBP
    if (
      bytes[0] === 0x52 &&
      bytes[1] === 0x49 &&
      bytes[2] === 0x46 &&
      bytes[3] === 0x46 &&
      bytes[8] === 0x57 &&
      bytes[9] === 0x45 &&
      bytes[10] === 0x42 &&
      bytes[11] === 0x50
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

  // Fallback discovery of an existing WORKING non-teacher session on WAHA (read-only)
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

  // 1. Official WAHA LID lookup (WEBJS)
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
    // Continue to check-exists fallback
  }

  // 2. Contact check-exists endpoint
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
    // Fall back to @c.us if WAHA lookup endpoint is unavailable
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
    // 1. Verify authenticated JWT
    if (!rawAuthHeader || !rawAuthHeader.toLowerCase().startsWith("bearer ")) {
      return jsonResponse(
        { success: false, message: "غير مصرح: رمز الجلسة مفقود أو غير صالح." },
        401,
      );
    }

    if (!deps.supabaseServiceRoleKey) {
      return jsonResponse(
        { success: false, message: "خطأ في تهيئة الخادم: مفتاح الخدمة مفقود." },
        500,
      );
    }

    const { user, error: authError } = await deps.getUser(rawAuthHeader);
    if (authError || !user || !user.id) {
      return jsonResponse(
        { success: false, message: "انتهت جلسة تسجيل الدخول. يرجى إعادة تسجيل الدخول." },
        401,
      );
    }

    // Teacher ID strictly derived from verified JWT
    const teacherId = user.id;

    // 2. Verify registered teacher & status
    const { data: teacher, error: teacherErr } = await deps.getTeacherById(teacherId);
    if (teacherErr) {
      safeLog("error", {
        phase: "TEACHER_LOOKUP_FAILED",
        teacher_id: teacherId,
        error: teacherErr instanceof Error ? teacherErr.message : String(teacherErr),
      });
      return jsonResponse(
        { success: false, message: "تعذر التحقق من حساب المعلم." },
        500,
      );
    }
    if (!teacher || !teacher.id) {
      return jsonResponse(
        { success: false, message: "غير مصرح: المستخدم غير مسجل كمدرس." },
        403,
      );
    }
    if (
      teacher.account_status &&
      teacher.account_status.toLowerCase().trim() !== "active"
    ) {
      return jsonResponse(
        { success: false, message: "حسابك غير نشط. يرجى التواصل مع الدعم." },
        403,
      );
    }

    // 3. Parse and validate request JSON
    let body: Record<string, unknown>;
    try {
      const parsed = await req.json();
      if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
        return jsonResponse(
          { success: false, message: "بيانات الطلب غير صالحة." },
          400,
        );
      }
      body = parsed as Record<string, unknown>;
    } catch {
      return jsonResponse(
        { success: false, message: "تنسيق بيانات الطلب غير صالح." },
        400,
      );
    }

    const planId = typeof body.planId === "string" ? body.planId.trim() : "";
    const billingPeriodRaw = typeof body.billingPeriod === "string"
      ? body.billingPeriod.trim().toLowerCase()
      : "monthly";
    const billingPeriod = billingPeriodRaw === "annual" ? "annual" : "monthly";
    const payerPhone = typeof body.payerPhone === "string" ? body.payerPhone.trim() : "";
    const transferReference = typeof body.transferReference === "string"
      ? body.transferReference.trim()
      : null;
    const idempotencyKey = typeof body.idempotencyKey === "string"
      ? body.idempotencyKey.trim()
      : "";
    const rawFileName = body.fileName;
    const declaredMime = normalizeDeclaredMime(body.mimeType);
    const rawFileBase64 = typeof body.fileBase64 === "string" ? body.fileBase64 : "";

    if (!planId) {
      return jsonResponse(
        { success: false, message: "يرجى تحديد الباقة المطلوبة." },
        400,
      );
    }

    if (!idempotencyKey || !/^[A-Za-z0-9_-]{8,128}$/.test(idempotencyKey)) {
      return jsonResponse(
        { success: false, message: "معرّف الطلب المرجعي مفقود أو غير صالح." },
        400,
      );
    }

    if (!declaredMime) {
      return jsonResponse(
        {
          success: false,
          message: "نوع الملف غير مدعوم. يرجى إرسال صورة (JPG/PNG/WEBP) أو ملف PDF.",
        },
        415,
      );
    }

    if (!rawFileBase64.trim()) {
      return jsonResponse(
        { success: false, message: "محتوى الإيصال مفقود." },
        400,
      );
    }

    // 4. Validate Base64 payload size and real magic bytes BEFORE calling WAHA
    const cleanBase64 = stripDataUrlPrefix(rawFileBase64);
    const maxAllowedBase64Len = Math.ceil(MAX_RECEIPT_BYTES / 3) * 4 + 16;
    if (cleanBase64.length > maxAllowedBase64Len) {
      return jsonResponse(
        { success: false, message: "حجم الإيصال يتجاوز الحد المسموح به (5 ميجابايت)." },
        413,
      );
    }

    const decodedBytes = decodeBase64Bytes(cleanBase64);
    if (!decodedBytes || decodedBytes.length === 0) {
      return jsonResponse(
        { success: false, message: "بيانات ملف الإيصال غير صالحة أو تالفة." },
        400,
      );
    }

    if (decodedBytes.length > MAX_RECEIPT_BYTES) {
      return jsonResponse(
        { success: false, message: "حجم الإيصال يتجاوز الحد المسموح به (5 ميجابايت)." },
        413,
      );
    }

    const detectedMime = detectMimeTypeFromBytes(decodedBytes);
    if (!detectedMime || detectedMime !== declaredMime) {
      return jsonResponse(
        {
          success: false,
          message: "محتوى الملف الحقيقي لا يطابق صيغة الصورة أو PDF المسموح بها.",
        },
        415,
      );
    }

    const safeFileName = sanitizeFileName(rawFileName, detectedMime);

    // 5. Verify subscription plan server-side
    const { data: plan, error: planErr } = await deps.getPlanById(planId);
    if (planErr || !plan || !plan.id) {
      return jsonResponse(
        { success: false, message: "الباقة المطلوبة غير متاحة." },
        404,
      );
    }
    if (plan.is_active === false || plan.code === "center") {
      return jsonResponse(
        { success: false, message: "الباقة المطلوبة غير متاحة للمدرس المستقل." },
        400,
      );
    }
    const monthlyPrice = Number(plan.monthly_price ?? 0);
    if (!Number.isFinite(monthlyPrice) || monthlyPrice <= 0) {
      return jsonResponse(
        { success: false, message: "الباقة المجانية لا تتطلب إرسال إيصال دفع." },
        400,
      );
    }
    const authoritativePrice = billingPeriod === "annual"
      ? monthlyPrice * 10
      : monthlyPrice;

    // 6. Server-side idempotency & duplicate prevention
    const dedupKey = `${teacherId}:${idempotencyKey}`;
    const inFlightMap = deps.inFlightSends || defaultInFlightSends;
    const completedMap = deps.completedSends || defaultCompletedSends;

    const cachedCompleted = completedMap.get(dedupKey);
    if (
      cachedCompleted &&
      Date.now() - cachedCompleted.completedAt < COMPLETED_CACHE_TTL_MS
    ) {
      safeLog("info", {
        phase: "DUPLICATE_RECEIPT_PREVENTED_CACHE",
        teacher_id: teacherId,
        idempotency_key: idempotencyKey,
      });
      return jsonResponse(
        {
          success: true,
          duplicatePrevented: true,
          messageId: cachedCompleted.messageId,
          receiptReference: cachedCompleted.receiptReference,
          managerSession: cachedCompleted.sessionName,
        },
        200,
      );
    }

    if (typeof deps.findExistingRequestByIdempotencyKey === "function") {
      const { data: existingReq } = await deps.findExistingRequestByIdempotencyKey(
        teacherId,
        idempotencyKey,
      );
      if (existingReq && existingReq.id) {
        const existingRef = existingReq.receipt_path?.trim() ||
          `whatsapp://waha/request/${existingReq.id}`;
        safeLog("info", {
          phase: "DUPLICATE_RECEIPT_PREVENTED_DB",
          teacher_id: teacherId,
          idempotency_key: idempotencyKey,
        });
        return jsonResponse(
          {
            success: true,
            duplicatePrevented: true,
            messageId: existingReq.id,
            receiptReference: existingRef,
          },
          200,
        );
      }
    }

    const activeSend = inFlightMap.get(dedupKey);
    if (activeSend && Date.now() - activeSend.startedAt < IN_FLIGHT_LOCK_TTL_MS) {
      return jsonResponse(
        {
          success: false,
          duplicatePrevented: true,
          message: "جاري إرسال هذا الإيصال بالفعل، يرجى الانتظار.",
        },
        409,
      );
    }

    if (!wahaBaseUrl) {
      return jsonResponse(
        { success: false, message: "إعدادات خادم الواتساب غير مهيأة على الخادم." },
        500,
      );
    }

    const rawManagerPhone = (deps.subscriptionReceiptWhatsapp || "").trim();
    const formattedManagerPhone = normalizeWhatsAppPhone(rawManagerPhone);
    if (!formattedManagerPhone || formattedManagerPhone.length < 10) {
      return jsonResponse(
        {
          success: false,
          message: "رقم واتساب استقبال الإيصالات (SUBSCRIPTION_RECEIPT_WHATSAPP) غير مهيأ بشكل صحيح على الخادم.",
        },
        500,
      );
    }

    inFlightMap.set(dedupKey, { startedAt: Date.now() });

    try {
      const wahaHeaders: Record<string, string> = {
        "Content-Type": "application/json",
        Accept: "application/json",
      };
      if (wahaApiKey) {
        wahaHeaders["X-Api-Key"] = wahaApiKey;
      }

      // 7. Resolve existing manager WAHA session (read-only; NEVER teacher_${teacherId})
      const sessionResolution = await resolveManagerSession(
        fetchImpl,
        wahaBaseUrl,
        wahaHeaders,
        deps.wahaManagerSession || "",
      );

      if (!sessionResolution.sessionName) {
        safeLog("warn", {
          phase: "MANAGER_SESSION_UNAVAILABLE",
          teacher_id: teacherId,
          status_code: sessionResolution.statusCode,
        });
        return jsonResponse(
          {
            success: false,
            message: sessionResolution.error || "جلسة واتساب الإدارة غير متصلة حالياً.",
          },
          sessionResolution.statusCode,
        );
      }

      const managerSessionName = sessionResolution.sessionName;

      // 8. Resolve manager chatId for WAHA
      const chatResolution = await resolveManagerChatId(
        fetchImpl,
        wahaBaseUrl,
        wahaHeaders,
        managerSessionName,
        formattedManagerPhone,
      );

      if (!chatResolution.chatId) {
        return jsonResponse(
          {
            success: false,
            message: chatResolution.error || "تعذر تحديد حساب واتساب الإدارة.",
          },
          chatResolution.statusCode,
        );
      }

      // 9. Send media directly to WAHA (/api/sendImage or /api/sendFile)
      const isPdf = detectedMime === "application/pdf";
      const wahaEndpoint = isPdf ? "/api/sendFile" : "/api/sendImage";
      const caption = buildReceiptCaption({
        teacherName: teacher.full_name || "غير محدد",
        teacherId,
        planName: plan.name || plan.code || "غير محددة",
        billingPeriod,
        price: authoritativePrice,
        requestId: idempotencyKey,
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
        `${wahaBaseUrl}${wahaEndpoint}`,
        {
          method: "POST",
          headers: wahaHeaders,
          body: JSON.stringify(wahaPayload),
        },
        25_000,
      );

      const wahaBody = await readResponseJsonOrText(wahaRes);
      const wahaExplicitError = Boolean(
        wahaBody &&
          typeof wahaBody === "object" &&
          "error" in wahaBody &&
          (wahaBody as Record<string, unknown>).error,
      );

      if (!wahaRes.ok || wahaExplicitError) {
        safeLog("error", {
          phase: "WAHA_SEND_FAILED",
          teacher_id: teacherId,
          endpoint: wahaEndpoint,
          session: managerSessionName,
          waha_http_status: wahaRes.status,
          waha_response: wahaBody,
        });
        return jsonResponse(
          {
            success: false,
            waha_http_status: wahaRes.status,
            message: "تعذر إرسال الإيصال إلى واتساب الإدارة. يرجى إعادة المحاولة.",
          },
          502,
        );
      }

      const wahaMessageId = extractWahaMessageId(wahaBody) || `waha_${idempotencyKey}`;
      const receiptReference = `whatsapp://waha/${wahaMessageId}`;

      if (completedMap.size >= MAX_COMPLETED_CACHE_SIZE) {
        const oldestKey = completedMap.keys().next().value;
        if (oldestKey) completedMap.delete(oldestKey);
      }
      completedMap.set(dedupKey, {
        messageId: wahaMessageId,
        receiptReference,
        sessionName: managerSessionName,
        completedAt: Date.now(),
      });

      safeLog("info", {
        phase: "WAHA_RECEIPT_SENT",
        teacher_id: teacherId,
        plan_id: plan.id,
        mime_type: detectedMime,
        bytes_length: decodedBytes.length,
        endpoint: wahaEndpoint,
        session: managerSessionName,
        waha_message_id: wahaMessageId,
      });

      return jsonResponse(
        {
          success: true,
          duplicatePrevented: false,
          messageId: wahaMessageId,
          receiptReference,
          managerSession: managerSessionName,
        },
        200,
      );
    } finally {
      inFlightMap.delete(dedupKey);
    }
  } catch (err) {
    safeLog("error", {
      phase: "UNHANDLED_ERROR",
      error: err instanceof Error ? err.message : String(err),
    });
    return jsonResponse(
      {
        success: false,
        message: "حدث خطأ غير متوقع أثناء إرسال الإيصال إلى واتساب الإدارة.",
      },
      502,
    );
  }
}

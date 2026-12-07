export const corsHeaders: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers":
    "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

export interface RequestBody {
  action?: string;
  phoneNumber?: string;
  confirm_logout?: boolean;
  teacher_id?: string; // Ignored: strictly derived from verified JWT
  session_name?: string; // Ignored: strictly derived from verified JWT
}

export interface DbUpsertResult {
  error?: { message?: string } | null;
}

export interface InFlightOperation {
  operation: string;
  startedAt: number;
}

const DEFAULT_OPERATION_LOCK_TTL_MS = 60_000;
const defaultInFlightOperations = new Map<string, InFlightOperation>();

export interface WahaSessionDeps {
  supabaseUrl: string;
  supabaseAnonKey: string;
  supabaseServiceRoleKey: string;
  wahaBaseUrl: string;
  wahaApiKey: string;
  wahaWebhookSecret: string;
  getUser: (authHeader: string) => Promise<{ user: { id: string } | null; error: unknown }>;
  upsertSession: (payload: Record<string, unknown>) => Promise<DbUpsertResult | void>;
  getDbConnectedPhone: (teacherId: string) => Promise<string | null>;
  getSessionOwner?: (sessionName: string) => Promise<string | null>;
  inFlightOperations?: Map<string, InFlightOperation>;
  fetchImpl?: (url: string, init?: RequestInit) => Promise<Response>;
  logInfo?: (...args: unknown[]) => void;
  logWarn?: (...args: unknown[]) => void;
  logError?: (...args: unknown[]) => void;
  restartPollBudgetMs?: number;
  restartPollIntervalMs?: number;
  pairingPollBudgetMs?: number;
  pairingPollIntervalMs?: number;
}

export interface WahaServerInfo {
  version: string | null;
  engine: string | null;
  tier: string | null;
  version_http_status: number | null;
}

export interface DiagnosticDetails {
  phase: string;
  failed_endpoint?: string | null;
  waha_http_status: number | null;
  raw_session_status: string;
  waha_version: string | null;
  waha_engine: string | null;
  failure_reason: string | null;
  session_status_details: unknown;
  payload_data: unknown;
  engine_info: unknown;
  restart_attempted: boolean;
  restart_succeeded: boolean | null;
  restart_http_status: number | null;
  requires_reauth: boolean;
  next_action: string | null;
}

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      ...corsHeaders,
      "Content-Type": "application/json",
    },
  });
}

export function normalizeEgyptianPhone(value: string): string | null {
  if (typeof value !== "string") return null;
  const digits = value.replace(/\D/g, "");
  if (/^01[0125][0-9]{8}$/.test(digits)) return `20${digits.slice(1)}`;
  if (/^201[0125][0-9]{8}$/.test(digits)) return digits;
  if (/^00201[0125][0-9]{8}$/.test(digits)) return digits.slice(2);
  return digits.length >= 8 ? digits : null;
}

export function isWorkingStatus(status: unknown): boolean {
  if (typeof status !== "string") return false;
  const upper = status.toUpperCase();
  return upper === "WORKING" || upper === "CONNECTED";
}

export const KNOWN_WAHA_STATUSES = new Set([
  "WORKING",
  "CONNECTED",
  "SCAN_QR_CODE",
  "STARTING",
  "STOPPED",
  "DISCONNECTED",
  "FAILED",
  "NOT_FOUND",
  "UNAUTHORIZED",
  "NETWORK_ERROR",
  "PASSKEY_REQUIRED",
  "PASSKEY_CONFIRMATION_REQUIRED",
]);

export function isPasskeyStatus(status: unknown): boolean {
  if (typeof status !== "string") return false;
  const upper = status.trim().toUpperCase();
  return upper === "PASSKEY_REQUIRED" || upper === "PASSKEY_CONFIRMATION_REQUIRED";
}

export function isKnownWahaStatus(status: unknown): boolean {
  if (typeof status !== "string") return false;
  return KNOWN_WAHA_STATUSES.has(status.trim().toUpperCase());
}

/**
 * DB constraint: CHECK (status IN ('DISCONNECTED', 'SCAN_QR_CODE', 'CONNECTED', 'FAILED'))
 */
export function normalizeDbStatus(status: unknown): string {
  if (typeof status !== "string") return "DISCONNECTED";
  const s = status.trim().toUpperCase();
  if (s === "WORKING" || s === "CONNECTED") return "CONNECTED";
  if (
    s === "SCAN_QR_CODE" ||
    s === "STARTING" ||
    s === "PASSKEY_REQUIRED" ||
    s === "PASSKEY_CONFIRMATION_REQUIRED"
  ) {
    return "SCAN_QR_CODE";
  }
  if (s === "STOPPED" || s === "DISCONNECTED" || s === "NOT_FOUND") return "DISCONNECTED";
  if (s === "FAILED") return "FAILED";
  return "DISCONNECTED";
}

/**
 * Preserves granular WAHA status (including PASSKEY_* and unknown future statuses)
 * for API / Android UI diagnostics while keeping WORKING -> CONNECTED.
 * Never converts unknown future statuses into CONNECTED or FAILED.
 */
export function normalizeApiStatus(status: unknown): string {
  if (typeof status !== "string") return "DISCONNECTED";
  const s = status.trim().toUpperCase();
  if (s === "WORKING" || s === "CONNECTED") return "CONNECTED";
  if (s === "SCAN_QR_CODE") return "SCAN_QR_CODE";
  if (s === "STARTING") return "STARTING";
  if (s === "STOPPED") return "STOPPED";
  if (s === "DISCONNECTED") return "DISCONNECTED";
  if (s === "FAILED") return "FAILED";
  if (s === "NOT_FOUND") return "NOT_FOUND";
  if (s === "UNAUTHORIZED") return "UNAUTHORIZED";
  if (s === "NETWORK_ERROR") return "NETWORK_ERROR";
  if (s === "PASSKEY_REQUIRED") return "PASSKEY_REQUIRED";
  if (s === "PASSKEY_CONFIRMATION_REQUIRED") return "PASSKEY_CONFIRMATION_REQUIRED";
  return s || "DISCONNECTED";
}

export function extractRawStatus(status: unknown, fallback = "STOPPED"): string {
  if (typeof status !== "string" || !status.trim()) return fallback;
  return status.trim().toUpperCase();
}

export function redactSensitiveString(input: string, knownSecrets: string[] = []): string {
  let out = input;
  for (const secret of knownSecrets) {
    if (secret && secret.trim().length >= 4) {
      out = out.split(secret).join("[REDACTED]");
    }
  }
  out = out.replace(/Bearer\s+[A-Za-z0-9._-]+/gi, "Bearer [REDACTED]");
  out = out.replace(/data:image\/[a-zA-Z0-9.+-]+;base64,[A-Za-z0-9+/=]+/gi, "[REDACTED_QR_DATA]");
  if (out.length > 800) {
    out = `${out.slice(0, 800)}...[truncated]`;
  }
  return out;
}

export function redactSensitiveData(
  value: unknown,
  knownSecrets: string[] = [],
  depth = 0
): unknown {
  if (value === null || value === undefined) return value;
  if (depth > 6) return "[MAX_DEPTH]";

  if (typeof value === "string") {
    // Redact long base64-like blobs (e.g. raw QR payloads)
    if (value.length > 140 && /^[A-Za-z0-9+/=\s]+$/.test(value)) {
      return "[REDACTED_QR_DATA]";
    }
    return redactSensitiveString(value, knownSecrets);
  }

  if (typeof value === "number" || typeof value === "boolean") {
    return value;
  }

  if (Array.isArray(value)) {
    return value.slice(0, 25).map((item) => redactSensitiveData(item, knownSecrets, depth + 1));
  }

  if (typeof value === "object") {
    const obj = value as Record<string, unknown>;
    const sanitized: Record<string, unknown> = {};
    const sensitiveKeyRegex = /^(key|hmac_key|hmac_secret|secret|token|access_token|refresh_token|session_token|password|authorization|x-api-key|apikey|qr|qr_base64)$/i;
    for (const [k, v] of Object.entries(obj)) {
      if (sensitiveKeyRegex.test(k)) {
        sanitized[k] = "[REDACTED]";
      } else if (k.toLowerCase() === "hmac" && v && typeof v === "object") {
        sanitized[k] = { ...(v as Record<string, unknown>), key: "[REDACTED]" };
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
  timeoutMs = 12000
): Promise<Response> {
  const controller = new AbortController();
  const timeoutId = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const res = await fetchImpl(url, { ...options, signal: controller.signal });
    clearTimeout(timeoutId);
    return res;
  } catch (err) {
    clearTimeout(timeoutId);
    throw err;
  }
}

async function readResponseBody(res: Response): Promise<unknown> {
  try {
    if (typeof (res as any).text === "function") {
      const text = await res.text();
      if (!text) return null;
      try {
        return JSON.parse(text);
      } catch {
        return text;
      }
    }
    if (typeof (res as any).json === "function") {
      return await res.json();
    }
    return null;
  } catch {
    return null;
  }
}

function extractPhoneFromMePayload(meData: any): string | null {
  if (!meData) return null;
  let rawStr = "";

  if (typeof meData === "string") {
    rawStr = meData;
  } else if (typeof meData === "object") {
    if (typeof meData.id === "string") {
      rawStr = meData.id;
    } else if (meData.id && typeof meData.id === "object") {
      rawStr = meData.id._serialized || meData.id.user || meData.id.id || "";
    } else if (typeof meData.user === "string") {
      rawStr = meData.user;
    } else if (typeof meData._serialized === "string") {
      rawStr = meData._serialized;
    }
  }

  if (!rawStr) return null;
  const digits = rawStr.split("@")[0].replace(/\D/g, "");
  return digits.length >= 8 ? digits : null;
}

export function extractWahaErrorMessage(errData: unknown): string | null {
  if (!errData) return null;
  if (typeof errData === "string" && errData.trim()) return errData.trim();
  if (typeof errData === "object" && errData !== null) {
    const obj = errData as Record<string, any>;
    if (typeof obj.message === "string" && obj.message.trim()) return obj.message.trim();
    if (Array.isArray(obj.message) && obj.message.length > 0) {
      const joined = obj.message.filter((m: unknown) => typeof m === "string" && m.trim()).join(", ");
      if (joined) return joined;
    }
    if (obj.exception && typeof obj.exception === "object" && obj.exception !== null) {
      if (typeof obj.exception.message === "string" && obj.exception.message.trim()) {
        return obj.exception.message.trim();
      }
    }
    if (typeof obj.detail === "string" && obj.detail.trim()) return obj.detail.trim();
    if (typeof obj.error === "string" && obj.error.trim()) return obj.error.trim();
    if (typeof obj.reason === "string" && obj.reason.trim()) return obj.reason.trim();
    if (obj.payload && typeof obj.payload === "object") {
      const payloadMsg = extractWahaErrorMessage(obj.payload.data ?? obj.payload);
      if (payloadMsg) return payloadMsg;
    }
    if (obj.response && typeof obj.response === "object" && obj.response !== null) {
      const innerMsg = extractWahaErrorMessage(obj.response.data ?? obj.response.message);
      if (innerMsg) return innerMsg;
    }
    if (obj.cause && typeof obj.cause === "object" && obj.cause !== null) {
      const causeMsg = extractWahaErrorMessage(obj.cause);
      if (causeMsg) return causeMsg;
    }
  }
  return null;
}

export function extractSessionDiagnostics(
  sessionData: any,
  errorData: unknown,
  serverInfo: WahaServerInfo,
  knownSecrets: string[]
): {
  raw_session_status: string;
  waha_version: string | null;
  waha_engine: string | null;
  failure_reason: string | null;
  session_status_details: unknown;
  payload_data: unknown;
  engine_info: unknown;
} {
  const rawStatus = extractRawStatus(
    sessionData?.status ?? sessionData?.payload?.status,
    sessionData ? "STOPPED" : "UNKNOWN"
  );

  const engineFromSession =
    (typeof sessionData?.engine?.engine === "string" && sessionData.engine.engine.trim()) ||
    (typeof sessionData?.config?.engine === "string" && sessionData.config.engine.trim()) ||
    null;

  const wahaEngine = engineFromSession || serverInfo.engine || null;
  const wahaVersion =
    serverInfo.version ||
    (typeof sessionData?.engine?.WWebVersion === "string" ? sessionData.engine.WWebVersion : null) ||
    null;

  const failureCandidates = [
    extractWahaErrorMessage(errorData),
    typeof sessionData?.error === "string" ? sessionData.error : null,
    typeof sessionData?.reason === "string" ? sessionData.reason : null,
    typeof sessionData?.message === "string" ? sessionData.message : null,
    typeof sessionData?.engine?.error === "string" ? sessionData.engine.error : null,
    typeof sessionData?.engine?.reason === "string" ? sessionData.engine.reason : null,
    extractWahaErrorMessage(sessionData?.payload?.data),
    extractWahaErrorMessage(sessionData?.data),
  ];

  const failureReasonRaw =
    failureCandidates.find((c) => typeof c === "string" && c.trim().length > 0) ||
    (rawStatus === "FAILED" && typeof sessionData?.engine?.state === "string"
      ? `Engine state: ${sessionData.engine.state}`
      : null);

  const failureReason = failureReasonRaw
    ? redactSensitiveString(failureReasonRaw, knownSecrets)
    : null;

  const rawPayloadData =
    sessionData?.payload?.data ??
    (errorData && typeof errorData === "object" ? (errorData as any)?.payload?.data ?? (errorData as any)?.data : null) ??
    sessionData?.data ??
    null;

  const rawStatusDetails =
    sessionData?.payload?.status !== undefined || sessionData?.engine?.state !== undefined
      ? {
          status: sessionData?.status ?? null,
          payload_status: sessionData?.payload?.status ?? null,
          engine_state: sessionData?.engine?.state ?? null,
        }
      : sessionData?.status ?? null;

  return {
    raw_session_status: rawStatus,
    waha_version: wahaVersion,
    waha_engine: wahaEngine,
    failure_reason: failureReason,
    session_status_details: redactSensitiveData(rawStatusDetails, knownSecrets),
    payload_data: redactSensitiveData(rawPayloadData, knownSecrets),
    engine_info: redactSensitiveData(sessionData?.engine ?? null, knownSecrets),
  };
}

export function evaluateRequiresReauth(
  rawStatus: string,
  wahaHttpStatus: number | null,
  failureReason: string | null,
  restartAttempted: boolean,
  restartSucceeded: boolean | null
): { requires_reauth: boolean; next_action: string } {
  const lower = (failureReason || "").toLowerCase();
  const authKeywords =
    lower.includes("logged out") ||
    lower.includes("logout") ||
    lower.includes("unpaired") ||
    lower.includes("unauthorized") ||
    lower.includes("401") ||
    lower.includes("device_removed") ||
    lower.includes("conflict") ||
    lower.includes("corrupt") ||
    lower.includes("stream error") ||
    lower.includes("bad mac") ||
    lower.includes("not authenticated");

  if (isPasskeyStatus(rawStatus)) {
    return { requires_reauth: false, next_action: "COMPLETE_PASSKEY_IN_WHATSAPP" };
  }
  if (!isKnownWahaStatus(rawStatus)) {
    return { requires_reauth: false, next_action: "CHECK_STATUS" };
  }
  if (restartAttempted && restartSucceeded === false) {
    return { requires_reauth: true, next_action: "CONFIRM_LOGOUT_AND_START" };
  }
  if (authKeywords) {
    return { requires_reauth: true, next_action: "CONFIRM_LOGOUT_AND_START" };
  }
  if (rawStatus === "FAILED" && (wahaHttpStatus === 422 || wahaHttpStatus === 500)) {
    return { requires_reauth: true, next_action: "CONFIRM_LOGOUT_AND_START" };
  }
  return { requires_reauth: false, next_action: "RETRY_START" };
}

export async function handleWahaSessionRequest(
  req: Request,
  deps: WahaSessionDeps
): Promise<Response> {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }

  if (req.method !== "POST") {
    return jsonResponse({ success: false, error: "Method not allowed" }, 405);
  }

  const fetchImpl = deps.fetchImpl || fetch;
  const logInfo = deps.logInfo || console.log;
  const logWarn = deps.logWarn || console.warn;
  const logError = deps.logError || console.error;

  const restartPollBudgetMs = deps.restartPollBudgetMs ?? 6000;
  const restartPollIntervalMs = deps.restartPollIntervalMs ?? 1000;
  const pairingPollBudgetMs = deps.pairingPollBudgetMs ?? 10000;
  const pairingPollIntervalMs = deps.pairingPollIntervalMs ?? 1000;

  try {
    let body: RequestBody = {};
    try {
      body = await req.json();
    } catch {
      body = {};
    }

    const action = body.action || "TEST_WAHA_CONNECTION";
    const supportedActions = new Set([
      "START",
      "GET_QR",
      "LOGOUT",
      "REINIT_AFTER_CONFIRMATION",
      "TEST_WAHA_CONNECTION",
      "REQUEST_PAIRING_CODE",
    ]);

    if (!supportedActions.has(action)) {
      return jsonResponse(
        { success: false, message: `Unsupported action: ${action}` },
        400
      );
    }

    // Validate User Authentication via JWT
    const authHeader = req.headers.get("Authorization");
    if (!authHeader || !authHeader.startsWith("Bearer ")) {
      return jsonResponse(
        { success: false, message: "Authorization header missing or invalid" },
        401
      );
    }

    if (!deps.supabaseServiceRoleKey) {
      return jsonResponse(
        {
          success: false,
          message: "Server configuration error: Service role key missing",
        },
        500
      );
    }

    const { user, error: authError } = await deps.getUser(authHeader);
    if (authError || !user) {
      return jsonResponse(
        { success: false, message: "Invalid or expired authorization token" },
        401
      );
    }

    // Derive Teacher ID & Session Name strictly server-side from verified JWT
    const teacherId = user.id;
    const sessionName = `teacher_${teacherId}`;

    const wahaBaseUrl = (deps.wahaBaseUrl || "").replace(/\/+$/, "");
    const wahaApiKey = deps.wahaApiKey || "";
    const wahaWebhookSecret = deps.wahaWebhookSecret || "";

    const knownSecrets = [
      wahaApiKey,
      wahaWebhookSecret,
      deps.supabaseServiceRoleKey,
      deps.supabaseAnonKey,
      authHeader.replace(/^Bearer\s+/i, "").trim(),
    ].filter((s) => Boolean(s && s.trim()));

    if (!wahaBaseUrl) {
      return jsonResponse(
        { success: false, message: "WAHA_BASE_URL is not configured" },
        500
      );
    }

    const wahaHeaders: Record<string, string> = {
      "Content-Type": "application/json",
      Accept: "application/json",
    };
    if (wahaApiKey) {
      wahaHeaders["X-Api-Key"] = wahaApiKey;
    }

    const webhookUrl = `${deps.supabaseUrl.replace(/\/+$/, "")}/functions/v1/waha-webhook`;

    function safeLog(
      level: "info" | "warn" | "error",
      payload: Record<string, unknown>
    ) {
      const scrubbed = redactSensitiveData(payload, knownSecrets);
      const line = JSON.stringify({ tag: "WAHA_DIAG", ...(scrubbed as Record<string, unknown>) });
      if (level === "error") logError(line);
      else if (level === "warn") logWarn(line);
      else logInfo(line);
    }

    const mutatingActions = new Set([
      "START",
      "GET_QR",
      "REQUEST_PAIRING_CODE",
      "REINIT_AFTER_CONFIRMATION",
      "LOGOUT",
    ]);

    if (action === "REINIT_AFTER_CONFIRMATION" && body.confirm_logout !== true) {
      return jsonResponse(
        {
          success: false,
          requires_confirmation: true,
          message: "يتطلب فصل الجلسة وإعادة التهيئة تأكيدًا صريحًا من المدرس قبل التنفيذ.",
        },
        400
      );
    }

    if (mutatingActions.has(action) && typeof deps.getSessionOwner === "function") {
      const existingOwner = await deps.getSessionOwner(sessionName);
      if (existingOwner && existingOwner !== teacherId) {
        safeLog("warn", {
          action,
          phase: "OWNERSHIP_MISMATCH_DB",
          session_name: sessionName,
        });
        return jsonResponse(
          {
            success: false,
            message: "Session ownership verification failed",
          },
          403
        );
      }
    }

    const opsMap = deps.inFlightOperations || defaultInFlightOperations;
    let lockAcquired = false;
    if (mutatingActions.has(action)) {
      const existingOp = opsMap.get(sessionName);
      if (existingOp && Date.now() - existingOp.startedAt < DEFAULT_OPERATION_LOCK_TTL_MS) {
        safeLog("warn", {
          action,
          phase: "CONCURRENT_OPERATION_REJECTED",
          session_name: sessionName,
          active_operation: existingOp.operation,
        });
        return jsonResponse(
          {
            success: false,
            operation_in_progress: true,
            active_operation: existingOp.operation,
            session_name: sessionName,
            message: "هناك عملية تشغيل أو إعادة تهيئة جارية بالفعل لهذه الجلسة. يرجى الانتظار لحين اكتمالها.",
          },
          409
        );
      }
      opsMap.set(sessionName, { operation: action, startedAt: Date.now() });
      lockAcquired = true;
    }

    function hasWahaSessionOwnershipMismatch(data: any): boolean {
      const reportedName =
        typeof data?.name === "string" && data.name.trim()
          ? data.name.trim()
          : null;
      return Boolean(reportedName && reportedName !== sessionName);
    }

    try {

    async function fetchWahaServerInfo(): Promise<WahaServerInfo> {
      const info: WahaServerInfo = {
        version: null,
        engine: null,
        tier: null,
        version_http_status: null,
      };
      const endpoints = [
        `${wahaBaseUrl}/api/version`,
        `${wahaBaseUrl}/api/server/version`,
      ];
      for (const endpoint of endpoints) {
        try {
          const res = await fetchWithTimeout(
            fetchImpl,
            endpoint,
            { method: "GET", headers: wahaHeaders },
            4000
          );
          info.version_http_status = res.status;
          if (res.ok) {
            const data: any = await readResponseBody(res);
            if (data && typeof data === "object") {
              info.version = typeof data.version === "string" ? data.version.trim() : null;
              info.engine = typeof data.engine === "string" ? data.engine.trim().toUpperCase() : null;
              info.tier = typeof data.tier === "string" ? data.tier.trim().toUpperCase() : null;
              return info;
            }
          }
          if (res.status !== 404) {
            break;
          }
        } catch {
          // Version probe is strictly diagnostic and must never fail session operations
          break;
        }
      }
      return info;
    }

    async function fetchWahaMePhone(): Promise<string | null> {
      try {
        const res = await fetchWithTimeout(
          fetchImpl,
          `${wahaBaseUrl}/api/${encodeURIComponent(sessionName)}/me`,
          { method: "GET", headers: wahaHeaders },
          5000
        );
        if (res.ok) {
          const meData = await readResponseBody(res);
          return extractPhoneFromMePayload(meData);
        }
      } catch {
        // Ignore error
      }
      return null;
    }

    function resolveSessionEngine(sessionData: any, serverInfo?: any): string {
      const candidate =
        sessionData?.engine?.engine ??
        sessionData?.engine ??
        serverInfo?.engine?.engine ??
        serverInfo?.engine ??
        "";
      return typeof candidate === "string" ? candidate.trim().toUpperCase() : "";
    }

    function buildSessionConfig(
      url: string,
      secret: string,
      existingConfig?: Record<string, unknown> | null,
      engineName = ""
    ) {
      const base =
        existingConfig && typeof existingConfig === "object" && !Array.isArray(existingConfig)
          ? { ...existingConfig }
          : {};
      const currentWebhooks = Array.isArray(base.webhooks) ? base.webhooks : [];
      const matchingWebhook = currentWebhooks.find(
        (webhook: any) => typeof webhook?.url === "string" && webhook.url.trim() === url.trim()
      ) || {};
      const mergedEvents = Array.from(new Set([
        ...(Array.isArray(matchingWebhook.events) ? matchingWebhook.events : []),
        "message",
        "message.ack",
        "session.status",
      ]));
      const managedWebhook = {
        ...matchingWebhook,
        url,
        events: mergedEvents,
        retries: matchingWebhook.retries || { policy: "constant", delaySeconds: 2, attempts: 15 },
        hmac: {
          ...(matchingWebhook.hmac && typeof matchingWebhook.hmac === "object"
            ? matchingWebhook.hmac
            : {}),
          key: secret,
        },
      };
      const next: Record<string, unknown> = {
        ...base,
        webhooks: [
          ...currentWebhooks.filter(
            (webhook: any) => typeof webhook?.url !== "string" || webhook.url.trim() !== url.trim()
          ),
          managedWebhook,
        ],
      };
      if (engineName.toUpperCase() === "WEBJS") {
        const webjsConfig =
          base.webjs && typeof base.webjs === "object" && !Array.isArray(base.webjs)
            ? base.webjs as Record<string, unknown>
            : {};
        next.webjs = { ...webjsConfig, tagsEventsOn: true };
      }
      return next;
    }

    function isWebhookConfigured(
      config: any,
      targetUrl: string,
      secret: string,
      engineName = ""
    ): boolean {
      if (!config || !Array.isArray(config.webhooks) || config.webhooks.length === 0) {
        return false;
      }
      if (!secret || !secret.trim()) {
        return false;
      }
      const webhookReady = config.webhooks.some((w: any) => {
        const urlMatch =
          typeof w.url === "string" && w.url.trim() === targetUrl.trim();
        const eventsMatch =
          Array.isArray(w.events) && (w.events.includes("*") || ["message", "message.ack", "session.status"].every((event) => w.events.includes(event)));
        const hmacKey =
          w.hmac && typeof w.hmac.key === "string" ? w.hmac.key.trim() : "";
        const hmacMatch = hmacKey === secret.trim();
        return urlMatch && eventsMatch && hmacMatch;
      });
      const hasWebJsConfig =
        config.webjs && typeof config.webjs === "object" && !Array.isArray(config.webjs);
      const requiresWebJsAckFlag =
        engineName.toUpperCase() === "WEBJS" || Boolean(hasWebJsConfig);
      return webhookReady && (!requiresWebJsAckFlag || config.webjs?.tagsEventsOn === true);
    }

    async function reconcileSessionConfig(
      existingConfig?: Record<string, unknown> | null,
      engineName = ""
    ): Promise<{ ok: boolean; status: number; error?: string }> {
      try {
        const putRes = await fetchWithTimeout(
          fetchImpl,
          `${wahaBaseUrl}/api/sessions/${encodeURIComponent(sessionName)}`,
          {
            method: "PUT",
            headers: wahaHeaders,
            body: JSON.stringify({
              name: sessionName,
              config: buildSessionConfig(webhookUrl, wahaWebhookSecret, existingConfig, engineName),
            }),
          },
          10000
        );
        if (!putRes.ok) {
          const errBody = await readResponseBody(putRes);
          const errorMsg = typeof errBody === "object" ? JSON.stringify(redactSensitiveData(errBody, knownSecrets)) : redactSensitiveString(String(errBody), knownSecrets);
          safeLog("error", {
            action,
            session_name: sessionName,
            endpoint: `/api/sessions/${sessionName}`,
            method: "PUT",
            waha_http_status: putRes.status,
            sanitized_body: errBody,
          });
          return {
            ok: false,
            status: putRes.status,
            error: errorMsg,
          };
        }

        const verifyRes = await fetchWithTimeout(
          fetchImpl,
          `${wahaBaseUrl}/api/sessions/${encodeURIComponent(sessionName)}`,
          { method: "GET", headers: wahaHeaders },
          8000
        );

        if (!verifyRes.ok) {
          const verifyErrBody = await readResponseBody(verifyRes);
          safeLog("error", {
            action,
            session_name: sessionName,
            endpoint: `/api/sessions/${sessionName}`,
            method: "GET_VERIFY",
            waha_http_status: verifyRes.status,
            sanitized_body: verifyErrBody,
          });
          return {
            ok: false,
            status: verifyRes.status,
            error: `Failed to verify WAHA session config after PUT update (status ${verifyRes.status})`,
          };
        }

        const verifyData: any = await readResponseBody(verifyRes);
        const verified = isWebhookConfigured(verifyData?.config, webhookUrl, wahaWebhookSecret, engineName);
        if (!verified) {
          safeLog("error", {
            action,
            session_name: sessionName,
            endpoint: `/api/sessions/${sessionName}`,
            method: "VERIFY_WEBHOOK",
            waha_http_status: verifyRes.status,
            error: "Webhook mismatch after PUT update",
          });
          return {
            ok: false,
            status: 502,
            error: "WAHA accepted session config update but webhook verification failed (config mismatch)",
          };
        }

        return { ok: true, status: putRes.status };
      } catch (err) {
        const msg = err instanceof Error ? err.message : String(err);
        safeLog("warn", {
          action,
          session_name: sessionName,
          endpoint: `/api/sessions/${sessionName}`,
          method: "PUT",
          error: msg,
        });
        return { ok: false, status: 0, error: redactSensitiveString(msg, knownSecrets) };
      }
    }

    async function updateDbSession(
      status: string,
      connectedPhone: string | null = null
    ) {
      const now = new Date().toISOString();
      const dbStatus = normalizeDbStatus(status);
      const payload: Record<string, unknown> = {
        teacher_id: teacherId,
        session_name: sessionName,
        status: dbStatus,
        last_connected_at: isWorkingStatus(status) ? now : null,
        updated_at: now,
      };
      if (connectedPhone !== null || !isWorkingStatus(status)) {
        payload.connected_phone = connectedPhone;
      }
      const result = await deps.upsertSession(payload);
      if (result?.error) {
        safeLog("error", {
          action,
          phase: "DB_SESSION_UPSERT_FAILED",
          session_name: sessionName,
          error: result.error.message || "Database upsert failed",
        });
        throw new Error("تعذر حفظ حالة جلسة واتساب في قاعدة البيانات.");
      }
    }

    async function resolveConnectedPhone(sessionData: any): Promise<string | null> {
      let phone = extractPhoneFromMePayload(sessionData?.me);
      if (!phone) {
        phone = await fetchWahaMePhone();
      }
      if (!phone) {
        phone = await deps.getDbConnectedPhone(teacherId);
      }
      return phone;
    }

    async function fetchQrCode(): Promise<{ qrData: { mimetype: string; data: string } | null; qrHttpStatus: number | null; qrErrorBody: unknown }> {
      try {
        const qrRes = await fetchWithTimeout(
          fetchImpl,
          `${wahaBaseUrl}/api/${encodeURIComponent(sessionName)}/auth/qr`,
          {
            method: "GET",
            headers: { ...wahaHeaders, Accept: "application/json, image/png" },
          },
          8000
        );

        if (qrRes.ok) {
          const contentType = qrRes.headers?.get?.("content-type")?.toLowerCase() || "application/json";
          if (contentType.includes("image/")) {
            const buffer = await qrRes.arrayBuffer();
            const bytes = new Uint8Array(buffer);
            let binary = "";
            const chunkSize = 8192;
            for (let i = 0; i < bytes.length; i += chunkSize) {
              binary += String.fromCharCode(...bytes.subarray(i, i + chunkSize));
            }
            return {
              qrData: { mimetype: contentType, data: btoa(binary) },
              qrHttpStatus: qrRes.status,
              qrErrorBody: null,
            };
          } else {
            const parsed: any = await readResponseBody(qrRes);
            const qrString = parsed?.data || parsed?.qr || parsed?.value || "";
            if (qrString) {
              return {
                qrData: {
                  mimetype: parsed?.mimetype || "image/png",
                  data: qrString,
                },
                qrHttpStatus: qrRes.status,
                qrErrorBody: null,
              };
            }
            return { qrData: null, qrHttpStatus: qrRes.status, qrErrorBody: null };
          }
        } else {
          const errBody = await readResponseBody(qrRes);
          safeLog("warn", {
            action,
            session_name: sessionName,
            endpoint: `/api/${sessionName}/auth/qr`,
            waha_http_status: qrRes.status,
            sanitized_body: errBody,
          });
          return { qrData: null, qrHttpStatus: qrRes.status, qrErrorBody: errBody };
        }
      } catch (err) {
        safeLog("warn", {
          action,
          session_name: sessionName,
          endpoint: `/api/${sessionName}/auth/qr`,
          error: err instanceof Error ? err.message : String(err),
        });
        return { qrData: null, qrHttpStatus: 0, qrErrorBody: null };
      }
    }

    /**
     * Phase 2 safe recovery for a FAILED session:
     * Executes at most ONE POST /api/sessions/{sessionName}/restart and polls boundedly
     * for transition to WORKING, SCAN_QR_CODE, or STARTING.
     * NEVER calls DELETE or LOGOUT automatically.
     */
    async function attemptSingleRestartForFailedSession(
      initialSessionData: any,
      serverInfo: WahaServerInfo
    ): Promise<{
      recovered: boolean;
      rawStatus: string;
      sessionData: any;
      restartHttpStatus: number | null;
      restartBody: unknown;
      timedOutWaiting: boolean;
    }> {
      let restartHttpStatus: number | null = null;
      let restartBody: unknown = null;

      try {
        const restartRes = await fetchWithTimeout(
          fetchImpl,
          `${wahaBaseUrl}/api/sessions/${encodeURIComponent(sessionName)}/restart`,
          { method: "POST", headers: wahaHeaders },
          12000
        );
        restartHttpStatus = restartRes.status;
        restartBody = await readResponseBody(restartRes);

        safeLog(restartRes.ok || restartRes.status === 409 ? "info" : "error", {
          action,
          phase: "FAILED_SESSION_RESTART",
          session_name: sessionName,
          endpoint: `/api/sessions/${sessionName}/restart`,
          waha_http_status: restartRes.status,
          waha_version: serverInfo.version,
          waha_engine: serverInfo.engine,
          sanitized_body: restartBody,
        });

        if (!restartRes.ok && restartRes.status !== 409) {
          return {
            recovered: false,
            rawStatus: "FAILED",
            sessionData: initialSessionData,
            restartHttpStatus,
            restartBody,
            timedOutWaiting: false,
          };
        }

        // If restart response already carries a new non-FAILED status, capture it
        const immediateRestartStatus =
          typeof (restartBody as any)?.status === "string"
            ? extractRawStatus((restartBody as any).status)
            : null;
        if (
          immediateRestartStatus &&
          (isWorkingStatus(immediateRestartStatus) || immediateRestartStatus === "SCAN_QR_CODE")
        ) {
          return {
            recovered: true,
            rawStatus: immediateRestartStatus,
            sessionData: typeof restartBody === "object" && restartBody ? restartBody : initialSessionData,
            restartHttpStatus,
            restartBody,
            timedOutWaiting: false,
          };
        }
      } catch (err) {
        const msg = err instanceof Error ? err.message : String(err);
        safeLog("warn", {
          action,
          phase: "FAILED_SESSION_RESTART_EXCEPTION",
          session_name: sessionName,
          endpoint: `/api/sessions/${sessionName}/restart`,
          error: msg,
        });
        restartBody = { message: msg };
      }

      // Poll GET /api/sessions/{sessionName} boundedly for transition
      const deadline = Date.now() + restartPollBudgetMs;
      let latestData: any = initialSessionData;
      let latestStatus = "FAILED";
      let attempts = 0;

      while (attempts === 0 || Date.now() < deadline) {
        attempts++;
        try {
          const pollRes = await fetchWithTimeout(
            fetchImpl,
            `${wahaBaseUrl}/api/sessions/${encodeURIComponent(sessionName)}`,
            { method: "GET", headers: wahaHeaders },
            4000
          );
          if (pollRes.ok) {
            const pollData: any = await readResponseBody(pollRes);
            latestData = pollData;
            latestStatus = extractRawStatus(pollData?.status, "FAILED");
            safeLog("info", {
              action,
              phase: "POST_RESTART_POLL",
              session_name: sessionName,
              endpoint: `/api/sessions/${sessionName}`,
              waha_http_status: pollRes.status,
              raw_session_status: latestStatus,
              sanitized_body: pollData,
            });

            if (
              isWorkingStatus(latestStatus) ||
              latestStatus === "SCAN_QR_CODE" ||
              latestStatus === "STARTING"
            ) {
              return {
                recovered: true,
                rawStatus: latestStatus,
                sessionData: latestData,
                restartHttpStatus,
                restartBody,
                timedOutWaiting: false,
              };
            }
            if (latestStatus === "STOPPED") {
              return {
                recovered: false,
                rawStatus: latestStatus,
                sessionData: latestData,
                restartHttpStatus,
                restartBody,
                timedOutWaiting: false,
              };
            }
          }
        } catch {
          // Single poll glitch; retry if budget remains
        }

        const remaining = deadline - Date.now();
        if (remaining <= 0) break;
        const sleepMs = Math.min(restartPollIntervalMs, remaining);
        if (sleepMs > 0) {
          await new Promise((resolve) => setTimeout(resolve, sleepMs));
        }
      }

      return {
        recovered: false,
        rawStatus: latestStatus,
        sessionData: latestData,
        restartHttpStatus,
        restartBody,
        timedOutWaiting: true,
      };
    }

    // =========================================================================
    // ACTION: TEST_WAHA_CONNECTION (Read-Only Diagnostic Probe)
    // =========================================================================
    if (action === "TEST_WAHA_CONNECTION") {
      const startTime = Date.now();
      let serverReachable = false;
      let sessionExists = false;
      let rawStatus = "NOT_FOUND";
      let sessionStatus = "NOT_FOUND";
      let connectedPhone: string | null = null;
      let latencyMs = 0;
      let wahaHttpStatus: number | null = null;
      let webhookConfigured = false;
      let webhookSyncAttempted = false;
      let webhookSyncError: string | null = null;
      let detectedSessionEngine = "";
      let sessionProbeError: string | null = null;
      let sessionData: any = null;
      let errorData: unknown = null;

      const serverInfo = await fetchWahaServerInfo();
      try {

            const sessionRes = await fetchWithTimeout(
              fetchImpl,
              `${wahaBaseUrl}/api/sessions/${encodeURIComponent(sessionName)}`,
              { method: "GET", headers: wahaHeaders },
              8000
            );

            latencyMs = Date.now() - startTime;
            serverReachable = true;
            wahaHttpStatus = sessionRes.status;

            if (sessionRes.ok) {
              sessionExists = true;
              sessionData = await readResponseBody(sessionRes);
              rawStatus = extractRawStatus(sessionData?.status, "STOPPED");
              sessionStatus = normalizeApiStatus(rawStatus);

              safeLog("info", {
                action,
                session_name: sessionName,
                endpoint: `/api/sessions/${sessionName}`,
                waha_http_status: sessionRes.status,
                raw_session_status: rawStatus,
                sanitized_body: sessionData,
              });

              if (wahaWebhookSecret) {
                const engineName = resolveSessionEngine(sessionData, serverInfo);
                detectedSessionEngine = engineName;
                webhookConfigured = isWebhookConfigured(
                  sessionData?.config,
                  webhookUrl,
                  wahaWebhookSecret,
                  engineName
                );
                if (!webhookConfigured) {
                  webhookSyncAttempted = true;
                  const sync = await reconcileSessionConfig(sessionData?.config, engineName);
                  webhookConfigured = sync.ok;
                  webhookSyncError = sync.ok ? null : (sync.error || `Webhook sync failed (HTTP ${sync.status})`);
                  safeLog(sync.ok ? "info" : "error", {
                    action,
                    phase: sync.ok ? "AUTO_REPAIR_WEBHOOK_SUCCEEDED" : "AUTO_REPAIR_WEBHOOK_FAILED",
                    session_name: sessionName,
                    waha_engine: engineName || "UNKNOWN",
                    waha_http_status: sync.status,
                    error: sync.error || null,
                  });
                }
              }

              connectedPhone = extractPhoneFromMePayload(sessionData?.me);
              if (!connectedPhone && isWorkingStatus(rawStatus)) {
                connectedPhone = await fetchWahaMePhone();
              }
              if (!connectedPhone && isWorkingStatus(rawStatus)) {
                connectedPhone = await deps.getDbConnectedPhone(teacherId);
              }
            } else if (sessionRes.status === 404) {
              sessionExists = false;
              rawStatus = "NOT_FOUND";
              sessionStatus = "NOT_FOUND";
            } else if (sessionRes.status === 401 || sessionRes.status === 403) {
              sessionExists = false;
              rawStatus = "UNAUTHORIZED";
              sessionStatus = "UNAUTHORIZED";
              errorData = await readResponseBody(sessionRes);
            } else {
              errorData = await readResponseBody(sessionRes);
              rawStatus = "FAILED";
              sessionStatus = "FAILED";
              safeLog("error", {
                action,
                session_name: sessionName,
                endpoint: `/api/sessions/${sessionName}`,
                waha_http_status: sessionRes.status,
                sanitized_body: errorData,
              });
            }
          } catch (probeError) {
            sessionProbeError = redactSensitiveString(
              probeError instanceof Error ? probeError.message : String(probeError),
              knownSecrets
            );
            safeLog("error", {
              action,
              phase: "SESSION_STATUS_PROBE_FAILED",
              session_name: sessionName,
              error: sessionProbeError,
            });
            try {
              const pingRes = await fetchWithTimeout(
                fetchImpl,
                `${wahaBaseUrl}/api/sessions`,
                { method: "GET", headers: wahaHeaders },
                5000
              );
              latencyMs = Date.now() - startTime;
              serverReachable = pingRes.ok || pingRes.status === 401;
              wahaHttpStatus = pingRes.status;
            } catch {
              latencyMs = Date.now() - startTime;
              serverReachable = false;
              rawStatus = "NETWORK_ERROR";
              sessionStatus = "NETWORK_ERROR";
            }
      } catch (probeError) {
        sessionProbeError = redactSensitiveString(
          probeError instanceof Error ? probeError.message : String(probeError),
          knownSecrets
        );
        safeLog("error", {
          action,
          phase: "SESSION_STATUS_PROBE_FAILED",
          session_name: sessionName,
          error: sessionProbeError,
        });
        try {
          const pingRes = await fetchWithTimeout(
            fetchImpl,
            `${wahaBaseUrl}/api/sessions`,
            { method: "GET", headers: wahaHeaders },
            5000
          );
          latencyMs = Date.now() - startTime;
          serverReachable = pingRes.ok || pingRes.status === 401;
          wahaHttpStatus = pingRes.status;
        } catch {
          latencyMs = Date.now() - startTime;
          serverReachable = false;
          rawStatus = "NETWORK_ERROR";
          sessionStatus = "NETWORK_ERROR";
        }
      }

      const diagExtracted = extractSessionDiagnostics(sessionData, errorData, serverInfo, knownSecrets);
      const effectiveRawStatus = sessionExists ? diagExtracted.raw_session_status : rawStatus;
      const reauthEval = evaluateRequiresReauth(
        effectiveRawStatus,
        wahaHttpStatus,
        diagExtracted.failure_reason,
        false,
        null
      );

      const diagnostic: DiagnosticDetails = {
        phase: "TEST_WAHA_CONNECTION",
        failed_endpoint: sessionStatus === "FAILED" || sessionStatus === "UNAUTHORIZED" ? `/api/sessions/${sessionName}` : null,
        waha_http_status: wahaHttpStatus,
        raw_session_status: effectiveRawStatus,
        waha_version: diagExtracted.waha_version,
        waha_engine: diagExtracted.waha_engine,
        failure_reason: diagExtracted.failure_reason,
        session_status_details: diagExtracted.session_status_details,
        payload_data: diagExtracted.payload_data,
        engine_info: diagExtracted.engine_info,
        restart_attempted: false,
        restart_succeeded: null,
        restart_http_status: null,
        requires_reauth: reauthEval.requires_reauth,
        next_action: reauthEval.next_action,
      };

      const isConnected = isWorkingStatus(sessionStatus);
      let message = "";
      if (!serverReachable) {
        message = "Could not reach WAHA server.";
      } else if (!sessionExists) {
        message =
          "WAHA server is reachable, but this teacher session does not exist yet.";
      } else if (isConnected) {
        message = webhookConfigured
          ? "WAHA session is connected and notification delivery acknowledgements are configured."
          : webhookSyncError
            ? `WAHA is connected, but notification acknowledgements could not be configured: ${webhookSyncError}`
            : "WAHA is connected, but notification webhook configuration is incomplete.";
      } else if (sessionStatus === "FAILED") {
        message = diagExtracted.failure_reason
          ? `WAHA session is in FAILED state: ${diagExtracted.failure_reason}`
          : "WAHA session is in FAILED state.";
      } else if (isPasskeyStatus(sessionStatus)) {
        message = `WAHA session requires passkey confirmation (${sessionStatus}).`;
      } else if (!isKnownWahaStatus(sessionStatus)) {
        message = `WAHA session returned unrecognized status: ${sessionStatus}.`;
      } else {
        message = `WAHA session exists with status: ${sessionStatus}.`;
      }

      return jsonResponse({
        success: isConnected,
        reachable: serverReachable,
        session_exists: sessionExists,
        status: wahaHttpStatus ?? 0,
        waha_http_status: wahaHttpStatus ?? 0,
        session_name: sessionName,
        session_status: sessionStatus,
        raw_session_status: effectiveRawStatus,
        whatsapp_connected: isConnected,
        webhook_configured: webhookConfigured,
        webhook_sync_attempted: webhookSyncAttempted,
        webhook_sync_error: webhookSyncError,
        webhook_engine_detected: detectedSessionEngine || null,
        session_probe_error: sessionProbeError,
        connected_phone: connectedPhone,
        waha_version: diagExtracted.waha_version,
        waha_engine: diagExtracted.waha_engine,
        requires_reauth: reauthEval.requires_reauth,
        next_action: reauthEval.next_action,
        diagnostic,
        latency_ms: latencyMs,
        message,
      });
    }

    // =========================================================================
    // ACTION: START / GET_QR
    // =========================================================================
    if (action === "START" || action === "GET_QR") {
      if (!wahaWebhookSecret || !wahaWebhookSecret.trim()) {
        return jsonResponse(
          {
            success: false,
            message: "Server configuration error: WAHA_WEBHOOK_SECRET is not configured",
          },
          500
        );
      }

      const serverInfo = await fetchWahaServerInfo();
      let rawStatus = "STOPPED";
      let sessionData: any = null;
      let connectedPhone: string | null = null;
      let sessionExists = false;
      let restartAttempted = false;
      let restartSucceeded: boolean | null = null;
      let restartHttpStatus: number | null = null;

      // Step A: Inspect existing session state in WAHA
      try {
        const getSessionRes = await fetchWithTimeout(
          fetchImpl,
          `${wahaBaseUrl}/api/sessions/${encodeURIComponent(sessionName)}`,
          { method: "GET", headers: wahaHeaders }
        );

        if (getSessionRes.status === 404) {
          const createRes = await fetchWithTimeout(
            fetchImpl,
            `${wahaBaseUrl}/api/sessions`,
            {
              method: "POST",
              headers: wahaHeaders,
              body: JSON.stringify({
                name: sessionName,
                start: false,
                config: buildSessionConfig(webhookUrl, wahaWebhookSecret, null, resolveSessionEngine(null, serverInfo)),
              }),
            }
          );

          if (!createRes.ok && createRes.status !== 409) {
            const errBody = await readResponseBody(createRes);
            const errMsg = extractWahaErrorMessage(errBody);
            safeLog("error", {
              action,
              phase: "CREATE_SESSION_FAILED",
              session_name: sessionName,
              endpoint: "/api/sessions",
              waha_http_status: createRes.status,
              waha_version: serverInfo.version,
              waha_engine: serverInfo.engine,
              sanitized_body: errBody,
            });
            return jsonResponse(
              {
                success: false,
                reachable: true,
                session_exists: false,
                status: "FAILED",
                session_status: "FAILED",
                raw_session_status: "NOT_FOUND",
                waha_http_status: createRes.status,
                status_code: createRes.status,
                waha_response: redactSensitiveData(errBody, knownSecrets),
                waha_version: serverInfo.version,
                waha_engine: serverInfo.engine,
                message: errMsg || `Could not create WAHA session (status ${createRes.status})`,
              },
              502
            );
          }

          if (createRes.status === 409) {
            const conflictGetRes = await fetchWithTimeout(
              fetchImpl,
              `${wahaBaseUrl}/api/sessions/${encodeURIComponent(sessionName)}`,
              { method: "GET", headers: wahaHeaders },
              8000
            );

            if (!conflictGetRes.ok) {
              const conflictErrBody = await readResponseBody(conflictGetRes);
              safeLog("error", {
                action,
                phase: "CONFLICT_GET_FAILED",
                session_name: sessionName,
                endpoint: `/api/sessions/${sessionName}`,
                waha_http_status: conflictGetRes.status,
                sanitized_body: conflictErrBody,
              });
              return jsonResponse(
                {
                  success: false,
                  reachable: true,
                  session_exists: false,
                  status: "FAILED",
                  session_status: "FAILED",
                  waha_http_status: conflictGetRes.status,
                  status_code: conflictGetRes.status,
                  waha_response: redactSensitiveData(conflictErrBody, knownSecrets),
                  waha_version: serverInfo.version,
                  waha_engine: serverInfo.engine,
                  message: `Could not read WAHA session after 409 conflict (status ${conflictGetRes.status})`,
                },
                502
              );
            }

            sessionExists = true;
            sessionData = await readResponseBody(conflictGetRes);
            rawStatus = extractRawStatus(sessionData?.status, "STOPPED");

            const sessionEngine = resolveSessionEngine(sessionData, serverInfo);
            if (!isWebhookConfigured(sessionData?.config, webhookUrl, wahaWebhookSecret, sessionEngine)) {
              const recResult = await reconcileSessionConfig(sessionData?.config, sessionEngine);
              if (!recResult.ok) {
                return jsonResponse(
                  {
                    success: false,
                    reachable: true,
                    session_exists: true,
                    status: "FAILED",
                    session_status: "FAILED",
                    raw_session_status: rawStatus,
                    waha_http_status: recResult.status,
                    waha_version: serverInfo.version,
                    waha_engine: serverInfo.engine,
                    message: `Failed to configure required webhooks on WAHA session (status ${recResult.status})${recResult.error ? `: ${recResult.error}` : ""}`,
                  },
                  502
                );
              }
            }

            if (isWorkingStatus(rawStatus)) {
              connectedPhone = await resolveConnectedPhone(sessionData);
            }
          } else {
            sessionExists = true;
            rawStatus = "STOPPED";
          }
        } else if (getSessionRes.ok) {
          sessionExists = true;
          sessionData = await readResponseBody(getSessionRes);
          if (hasWahaSessionOwnershipMismatch(sessionData)) {
            safeLog("warn", {
              action,
              phase: "OWNERSHIP_MISMATCH_WAHA",
              session_name: sessionName,
            });
            return jsonResponse(
              {
                success: false,
                message: "Session ownership verification failed",
              },
              403
            );
          }
          rawStatus = extractRawStatus(sessionData?.status, "STOPPED");

          safeLog("info", {
            action,
            phase: "PRE_START_SESSION_CHECK",
            session_name: sessionName,
            endpoint: `/api/sessions/${sessionName}`,
            waha_http_status: getSessionRes.status,
            raw_session_status: rawStatus,
            waha_version: serverInfo.version,
            waha_engine: sessionData?.engine?.engine || serverInfo.engine,
            sanitized_body: sessionData,
          });

          const sessionEngine = resolveSessionEngine(sessionData, serverInfo);
          if (!isWebhookConfigured(sessionData?.config, webhookUrl, wahaWebhookSecret, sessionEngine)) {
            const recResult = await reconcileSessionConfig(sessionData?.config, sessionEngine);
            if (!recResult.ok) {
              return jsonResponse(
                {
                  success: false,
                  reachable: true,
                  session_exists: true,
                  status: "FAILED",
                  session_status: "FAILED",
                  raw_session_status: rawStatus,
                  waha_http_status: recResult.status,
                  waha_version: serverInfo.version,
                  waha_engine: serverInfo.engine,
                  message: `Failed to configure required webhooks on WAHA session (status ${recResult.status})${recResult.error ? `: ${recResult.error}` : ""}`,
                },
                502
              );
            }
          }

          if (isWorkingStatus(rawStatus)) {
            connectedPhone = await resolveConnectedPhone(sessionData);
          }
        } else {
          // Non-404, non-OK response from GET /api/sessions/{sessionName}
          const getErrBody = await readResponseBody(getSessionRes);
          const diag = extractSessionDiagnostics(null, getErrBody, serverInfo, knownSecrets);
          safeLog("error", {
            action,
            phase: "GET_SESSION_ERROR",
            session_name: sessionName,
            endpoint: `/api/sessions/${sessionName}`,
            waha_http_status: getSessionRes.status,
            waha_version: diag.waha_version,
            waha_engine: diag.waha_engine,
            sanitized_body: getErrBody,
          });
          return jsonResponse(
            {
              success: false,
              reachable: true,
              session_exists: false,
              status: getSessionRes.status === 401 || getSessionRes.status === 403 ? "UNAUTHORIZED" : "FAILED",
              session_status: getSessionRes.status === 401 || getSessionRes.status === 403 ? "UNAUTHORIZED" : "FAILED",
              raw_session_status: "UNKNOWN",
              waha_http_status: getSessionRes.status,
              status_code: getSessionRes.status,
              waha_response: redactSensitiveData(getErrBody, knownSecrets),
              waha_version: diag.waha_version,
              waha_engine: diag.waha_engine,
              message: diag.failure_reason || `تعذر قراءة حالة جلسة واتساب (رمز الخطأ: ${getSessionRes.status})`,
            },
            502
          );
        }
      } catch (err) {
        const msg = err instanceof Error ? err.message : String(err);
        safeLog("error", {
          action,
          phase: "GET_SESSION_EXCEPTION",
          session_name: sessionName,
          endpoint: `/api/sessions/${sessionName}`,
          error: msg,
        });
        return jsonResponse(
          {
            success: false,
            reachable: false,
            message: "تعذر بدء ربط واتساب",
          },
          502
        );
      }

      // Step B: If already WORKING/CONNECTED -> preserve session and return immediately
      if (isWorkingStatus(rawStatus)) {
        await updateDbSession("CONNECTED", connectedPhone);
        const diag = extractSessionDiagnostics(sessionData, null, serverInfo, knownSecrets);
        return jsonResponse({
          success: true,
          reachable: true,
          session_exists: true,
          status: "CONNECTED",
          session_status: "CONNECTED",
          raw_session_status: rawStatus,
          session_name: sessionName,
          connected_phone: connectedPhone,
          whatsapp_connected: true,
          waha_version: diag.waha_version,
          waha_engine: diag.waha_engine,
          qr: null,
          message: "WhatsApp session is already connected",
        });
      }

      // Step C: Phase 2 Safe Recovery if FAILED -> execute ONE /restart (never /start, DELETE, or /logout)
      if (rawStatus === "FAILED") {
        restartAttempted = true;
        const restartResult = await attemptSingleRestartForFailedSession(sessionData, serverInfo);
        restartHttpStatus = restartResult.restartHttpStatus;
        restartSucceeded = restartResult.recovered;
        sessionData = restartResult.sessionData;
        rawStatus = restartResult.rawStatus;

        if (!restartResult.recovered) {
          await updateDbSession("FAILED", null);
          const diag = extractSessionDiagnostics(
            sessionData,
            restartResult.restartBody,
            serverInfo,
            knownSecrets
          );
          const reauthEval = evaluateRequiresReauth(
            rawStatus,
            restartHttpStatus,
            diag.failure_reason,
            true,
            false
          );
          const diagnostic: DiagnosticDetails = {
            phase: "START_FAILED_RESTART_UNSUCCESSFUL",
            failed_endpoint: `/api/sessions/${sessionName}/restart`,
            waha_http_status: restartHttpStatus,
            raw_session_status: rawStatus,
            waha_version: diag.waha_version,
            waha_engine: diag.waha_engine,
            failure_reason: diag.failure_reason,
            session_status_details: diag.session_status_details,
            payload_data: diag.payload_data,
            engine_info: diag.engine_info,
            restart_attempted: true,
            restart_succeeded: false,
            restart_http_status: restartHttpStatus,
            requires_reauth: reauthEval.requires_reauth,
            next_action: reauthEval.next_action,
          };

          return jsonResponse(
            {
              success: false,
              reachable: true,
              session_exists: true,
              status: "FAILED",
              session_status: "FAILED",
              raw_session_status: rawStatus,
              session_name: sessionName,
              waha_http_status: restartHttpStatus ?? 0,
              status_code: restartHttpStatus ?? 0,
              waha_response: redactSensitiveData(restartResult.restartBody, knownSecrets),
              waha_version: diag.waha_version,
              waha_engine: diag.waha_engine,
              restart_attempted: true,
              restart_succeeded: false,
              restart_http_status: restartHttpStatus,
              requires_reauth: reauthEval.requires_reauth,
              next_action: reauthEval.next_action,
              diagnostic,
              message:
                diag.failure_reason
                  ? `تعذرت إعادة تشغيل جلسة واتساب (${diag.failure_reason}). يمكنك إعادة المحاولة أو تأكيد فصل الجلسة لإعادة الربط.`
                  : `تعذرت إعادة تشغيل جلسة واتساب (رمز الخطأ: ${restartHttpStatus ?? "timeout"}). يمكنك إعادة المحاولة أو تأكيد فصل الجلسة لإعادة الربط.`,
            },
            502
          );
        }

        // Recovered! Handle transition to WORKING
        if (isWorkingStatus(rawStatus)) {
          connectedPhone = await resolveConnectedPhone(sessionData);
          await updateDbSession("CONNECTED", connectedPhone);
          const diag = extractSessionDiagnostics(sessionData, null, serverInfo, knownSecrets);
          return jsonResponse({
            success: true,
            reachable: true,
            session_exists: true,
            status: "CONNECTED",
            session_status: "CONNECTED",
            raw_session_status: rawStatus,
            session_name: sessionName,
            connected_phone: connectedPhone,
            whatsapp_connected: true,
            waha_version: diag.waha_version,
            waha_engine: diag.waha_engine,
            restart_attempted: true,
            restart_succeeded: true,
            restart_http_status: restartHttpStatus,
            qr: null,
            message: "تمت استعادة اتصال جلسة واتساب بنجاح بعد إعادة التشغيل.",
          });
        }
      } else if (isPasskeyStatus(rawStatus)) {
        // Explicit PASSKEY_REQUIRED / PASSKEY_CONFIRMATION_REQUIRED handling:
        // Never call /start, /restart, /logout, or DELETE; inform teacher cleanly
        await updateDbSession("SCAN_QR_CODE", null);
        const diag = extractSessionDiagnostics(sessionData, null, serverInfo, knownSecrets);
        return jsonResponse({
          success: true,
          reachable: true,
          session_exists: true,
          status: rawStatus,
          session_status: rawStatus,
          raw_session_status: rawStatus,
          requires_passkey: true,
          requires_reauth: false,
          next_action: "COMPLETE_PASSKEY_IN_WHATSAPP",
          session_name: sessionName,
          waha_version: diag.waha_version,
          waha_engine: diag.waha_engine,
          qr: null,
          message:
            "تتطلب جلسة واتساب تأكيد مفتاح المرور (Passkey) من تطبيق واتساب لإكمال الربط.",
        });
      } else if (rawStatus === "STOPPED" || rawStatus === "DISCONNECTED") {
        // Step C2: Session is STOPPED -> call /start
        try {
          const startRes = await fetchWithTimeout(
            fetchImpl,
            `${wahaBaseUrl}/api/sessions/${encodeURIComponent(sessionName)}/start`,
            { method: "POST", headers: wahaHeaders },
            12000
          );
          if (!startRes.ok && startRes.status !== 409) {
            const startErr = await readResponseBody(startRes);
            safeLog("error", {
              action,
              phase: "START_SESSION_FAILED",
              session_name: sessionName,
              endpoint: `/api/sessions/${sessionName}/start`,
              waha_http_status: startRes.status,
              raw_session_status: rawStatus,
              waha_version: serverInfo.version,
              waha_engine: serverInfo.engine,
              sanitized_body: startErr,
            });

            // Re-probe GET /api/sessions/{sessionName} once to uncover real post-error state
            let latestData: any = sessionData;
            let latestRawStatus = rawStatus;
            try {
              const checkAfterErr = await fetchWithTimeout(
                fetchImpl,
                `${wahaBaseUrl}/api/sessions/${encodeURIComponent(sessionName)}`,
                { method: "GET", headers: wahaHeaders },
                4000
              );
              if (checkAfterErr.ok) {
                latestData = await readResponseBody(checkAfterErr);
                latestRawStatus = extractRawStatus(latestData?.status, rawStatus);
              }
            } catch {
              // Ignore probe error
            }

            if (isWorkingStatus(latestRawStatus)) {
              connectedPhone = await resolveConnectedPhone(latestData);
              await updateDbSession("CONNECTED", connectedPhone);
              const diag = extractSessionDiagnostics(latestData, null, serverInfo, knownSecrets);
              return jsonResponse({
                success: true,
                reachable: true,
                session_exists: true,
                status: "CONNECTED",
                session_status: "CONNECTED",
                raw_session_status: latestRawStatus,
                session_name: sessionName,
                connected_phone: connectedPhone,
                whatsapp_connected: true,
                waha_version: diag.waha_version,
                waha_engine: diag.waha_engine,
                qr: null,
                message: "WhatsApp session is already connected",
              });
            }

            if (latestRawStatus === "FAILED") {
              await updateDbSession("FAILED", null);
            }

            const diag = extractSessionDiagnostics(latestData, startErr, serverInfo, knownSecrets);
            const reauthEval = evaluateRequiresReauth(
              latestRawStatus,
              startRes.status,
              diag.failure_reason,
              false,
              null
            );

            const diagnostic: DiagnosticDetails = {
              phase: "START_REQUEST_FAILED",
              failed_endpoint: `/api/sessions/${sessionName}/start`,
              waha_http_status: startRes.status,
              raw_session_status: latestRawStatus,
              waha_version: diag.waha_version,
              waha_engine: diag.waha_engine,
              failure_reason: diag.failure_reason,
              session_status_details: diag.session_status_details,
              payload_data: diag.payload_data,
              engine_info: diag.engine_info,
              restart_attempted: false,
              restart_succeeded: null,
              restart_http_status: null,
              requires_reauth: reauthEval.requires_reauth,
              next_action: reauthEval.next_action,
            };

            return jsonResponse(
              {
                success: false,
                reachable: true,
                session_exists: true,
                status: "FAILED",
                session_status: "FAILED",
                raw_session_status: latestRawStatus,
                session_name: sessionName,
                waha_http_status: startRes.status,
                status_code: startRes.status,
                waha_response: redactSensitiveData(startErr, knownSecrets),
                waha_version: diag.waha_version,
                waha_engine: diag.waha_engine,
                requires_reauth: reauthEval.requires_reauth,
                next_action: reauthEval.next_action,
                diagnostic,
                message:
                  diag.failure_reason ||
                  `فشل تشغيل جلسة واتساب في الخادم (رمز الخطأ: ${startRes.status})`,
              },
              502
            );
          } else {
            const startBody: any = await readResponseBody(startRes);
            if (startBody && typeof startBody === "object" && typeof startBody.status === "string") {
              rawStatus = extractRawStatus(startBody.status, rawStatus);
              sessionData = startBody;
            }
          }
        } catch (err) {
          safeLog("warn", {
            action,
            phase: "START_REQUEST_NOTICE",
            session_name: sessionName,
            endpoint: `/api/sessions/${sessionName}/start`,
            error: err instanceof Error ? err.message : String(err),
          });
        }
      } else if (rawStatus !== "SCAN_QR_CODE" && rawStatus !== "STARTING") {
        // Unknown future WAHA status: preserve status verbatim; NEVER convert to CONNECTED or FAILED,
        // NEVER invoke /start, /restart, /logout, or DELETE automatically.
        const diag = extractSessionDiagnostics(sessionData, null, serverInfo, knownSecrets);
        safeLog("warn", {
          action,
          phase: "UNRECOGNIZED_SESSION_STATUS",
          session_name: sessionName,
          raw_session_status: rawStatus,
          waha_version: diag.waha_version,
          waha_engine: diag.waha_engine,
          payload_data: diag.payload_data,
        });
        const diagnostic: DiagnosticDetails = {
          phase: "UNRECOGNIZED_SESSION_STATUS",
          failed_endpoint: null,
          waha_http_status: 200,
          raw_session_status: rawStatus,
          waha_version: diag.waha_version,
          waha_engine: diag.waha_engine,
          failure_reason: diag.failure_reason,
          session_status_details: diag.session_status_details,
          payload_data: diag.payload_data,
          engine_info: diag.engine_info,
          restart_attempted: false,
          restart_succeeded: null,
          restart_http_status: null,
          requires_reauth: false,
          next_action: "CHECK_STATUS",
        };
        return jsonResponse({
          success: false,
          reachable: true,
          session_exists: true,
          status: rawStatus,
          session_status: rawStatus,
          raw_session_status: rawStatus,
          whatsapp_connected: false,
          requires_reauth: false,
          next_action: "CHECK_STATUS",
          session_name: sessionName,
          waha_version: diag.waha_version,
          waha_engine: diag.waha_engine,
          diagnostic,
          qr: null,
          message: `أرجع خادم واتساب حالة غير معروفة (${rawStatus}). تم الحفاظ على الجلسة دون تغيير.`,
        });
      }

      // If session is currently STARTING (either initially or after restart/start), return STARTING cleanly so client polls
      if (rawStatus === "STARTING") {
        await updateDbSession("SCAN_QR_CODE", null);
        const diag = extractSessionDiagnostics(sessionData, null, serverInfo, knownSecrets);
        return jsonResponse({
          success: true,
          reachable: true,
          session_exists: true,
          status: "STARTING",
          session_status: "STARTING",
          raw_session_status: "STARTING",
          session_name: sessionName,
          waha_version: diag.waha_version,
          waha_engine: diag.waha_engine,
          restart_attempted: restartAttempted,
          restart_succeeded: restartSucceeded,
          restart_http_status: restartHttpStatus,
          qr: null,
          message: "جاري تشغيل جلسة واتساب في الخادم، يرجى الانتظار...",
        });
      }

      // Step D: Fetch QR code
      const { qrData, qrHttpStatus, qrErrorBody } = await fetchQrCode();

      // If /auth/qr returned 422 because session is actually still STARTING, report STARTING accurately
      if (!qrData && qrHttpStatus === 422) {
        const qrErrMsg = (extractWahaErrorMessage(qrErrorBody) || "").toLowerCase();
        if (qrErrMsg.includes("starting")) {
          await updateDbSession("SCAN_QR_CODE", null);
          const diag = extractSessionDiagnostics(sessionData, qrErrorBody, serverInfo, knownSecrets);
          return jsonResponse({
            success: true,
            reachable: true,
            session_exists: true,
            status: "STARTING",
            session_status: "STARTING",
            raw_session_status: "STARTING",
            session_name: sessionName,
            waha_version: diag.waha_version,
            waha_engine: diag.waha_engine,
            restart_attempted: restartAttempted,
            restart_succeeded: restartSucceeded,
            restart_http_status: restartHttpStatus,
            qr: null,
            message: "جاري تشغيل جلسة واتساب، يرجى الانتظار...",
          });
        }
      }

      if (qrData) {
        safeLog("info", {
          action,
          phase: "QR_FETCHED",
          session_name: sessionName,
          endpoint: `/api/${sessionName}/auth/qr`,
          waha_http_status: qrHttpStatus,
          has_qr: true,
        });
      }

      await updateDbSession("SCAN_QR_CODE", null);
      const diag = extractSessionDiagnostics(sessionData, null, serverInfo, knownSecrets);

      return jsonResponse({
        success: true,
        reachable: true,
        session_exists: sessionExists || true,
        status: "SCAN_QR_CODE",
        session_status: "SCAN_QR_CODE",
        raw_session_status: rawStatus === "STOPPED" ? "SCAN_QR_CODE" : rawStatus,
        session_name: sessionName,
        waha_version: diag.waha_version,
        waha_engine: diag.waha_engine,
        restart_attempted: restartAttempted,
        restart_succeeded: restartSucceeded,
        restart_http_status: restartHttpStatus,
        qr: qrData,
        message: qrData
          ? "Scan the QR code with WhatsApp"
          : "WAHA session started. QR code is being generated, please wait...",
      });
    }

    // =========================================================================
    // ACTION: REQUEST_PAIRING_CODE
    // =========================================================================
    if (action === "REQUEST_PAIRING_CODE") {
      if (!wahaWebhookSecret || !wahaWebhookSecret.trim()) {
        return jsonResponse(
          {
            success: false,
            message: "Server configuration error: WAHA_WEBHOOK_SECRET is not configured",
          },
          500
        );
      }

      const rawPhone = body.phoneNumber || "";
      const normalizedPhone = normalizeEgyptianPhone(rawPhone);

      if (!normalizedPhone) {
        return jsonResponse(
          { success: false, message: "Invalid phone number provided" },
          400
        );
      }

      const serverInfo = await fetchWahaServerInfo();
      let restartAttempted = false;
      let restartSucceeded: boolean | null = null;
      let restartHttpStatus: number | null = null;

      // Ensure session exists and webhook is configured
      try {
        const getSessionRes = await fetchWithTimeout(
          fetchImpl,
          `${wahaBaseUrl}/api/sessions/${encodeURIComponent(sessionName)}`,
          { method: "GET", headers: wahaHeaders },
          5000
        );

        if (getSessionRes.status === 404) {
          const createRes = await fetchWithTimeout(
            fetchImpl,
            `${wahaBaseUrl}/api/sessions`,
            {
              method: "POST",
              headers: wahaHeaders,
              body: JSON.stringify({
                name: sessionName,
                start: false,
                config: buildSessionConfig(webhookUrl, wahaWebhookSecret, null, resolveSessionEngine(null, serverInfo)),
              }),
            }
          );
          if (!createRes.ok && createRes.status !== 409) {
            const errBody = await readResponseBody(createRes);
            safeLog("error", {
              action,
              phase: "PAIRING_CREATE_SESSION_FAILED",
              session_name: sessionName,
              endpoint: "/api/sessions",
              waha_http_status: createRes.status,
              sanitized_body: errBody,
            });
            return jsonResponse(
              {
                success: false,
                waha_http_status: createRes.status,
                status_code: createRes.status,
                waha_response: redactSensitiveData(errBody, knownSecrets),
                waha_version: serverInfo.version,
                waha_engine: serverInfo.engine,
                message: `Could not create WAHA session with webhook configuration (status ${createRes.status})`,
              },
              502
            );
          }

          if (createRes.status === 409) {
            const conflictGetRes = await fetchWithTimeout(
              fetchImpl,
              `${wahaBaseUrl}/api/sessions/${encodeURIComponent(sessionName)}`,
              { method: "GET", headers: wahaHeaders },
              5000
            );

            if (!conflictGetRes.ok) {
              return jsonResponse(
                {
                  success: false,
                  waha_http_status: conflictGetRes.status,
                  status_code: conflictGetRes.status,
                  message: `Could not verify WAHA session after conflict in pairing code (status ${conflictGetRes.status})`,
                },
                502
              );
            }

            const conflictData: any = await readResponseBody(conflictGetRes);
            const sessionEngine = resolveSessionEngine(conflictData, serverInfo);
            if (!isWebhookConfigured(conflictData?.config, webhookUrl, wahaWebhookSecret, sessionEngine)) {
              const recResult = await reconcileSessionConfig(conflictData?.config, sessionEngine);
              if (!recResult.ok) {
                return jsonResponse(
                  {
                    success: false,
                    waha_http_status: recResult.status,
                    message: `Failed to configure required webhooks on WAHA session (status ${recResult.status})${recResult.error ? `: ${recResult.error}` : ""}`,
                  },
                  502
                );
              }
            }
          }
        } else if (getSessionRes.ok) {
          const sessionData: any = await readResponseBody(getSessionRes);
          const sessionEngine = resolveSessionEngine(sessionData, serverInfo);
          if (!isWebhookConfigured(sessionData?.config, webhookUrl, wahaWebhookSecret, sessionEngine)) {
            const recResult = await reconcileSessionConfig(sessionData?.config, sessionEngine);
            if (!recResult.ok) {
              return jsonResponse(
                {
                  success: false,
                  waha_http_status: recResult.status,
                  message: `Failed to configure required webhooks on WAHA session (status ${recResult.status})${recResult.error ? `: ${recResult.error}` : ""}`,
                },
                502
              );
            }
          }
        }
      } catch (err) {
        safeLog("warn", {
          action,
          phase: "PAIRING_ENSURE_SESSION_ERROR",
          session_name: sessionName,
          error: err instanceof Error ? err.message : String(err),
        });
        return jsonResponse(
          {
            success: false,
            message: "Could not verify or configure WAHA session webhook",
          },
          502
        );
      }

      // 1. Pre-check current session state
      let currentSessionData: any = null;
      let currentStatus = "STOPPED";
      let meId: unknown = null;

      try {
        const statusRes = await fetchWithTimeout(
          fetchImpl,
          `${wahaBaseUrl}/api/sessions/${encodeURIComponent(sessionName)}`,
          { method: "GET", headers: wahaHeaders },
          4000
        );

        if (statusRes.ok) {
          currentSessionData = await readResponseBody(statusRes);
          if (hasWahaSessionOwnershipMismatch(currentSessionData)) {
            safeLog("warn", {
              action,
              phase: "OWNERSHIP_MISMATCH_WAHA",
              session_name: sessionName,
            });
            return jsonResponse(
              {
                success: false,
                message: "Session ownership verification failed",
              },
              403
            );
          }
          currentStatus = extractRawStatus(currentSessionData?.status, "STOPPED");
          meId = currentSessionData?.me?.id || currentSessionData?.me || null;
          safeLog("info", {
            action,
            phase: "PAIRING_PRE_CHECK",
            session_name: sessionName,
            endpoint: `/api/sessions/${sessionName}`,
            waha_http_status: statusRes.status,
            raw_session_status: currentStatus,
            waha_version: serverInfo.version,
            waha_engine: currentSessionData?.engine?.engine || serverInfo.engine,
            sanitized_body: currentSessionData,
          });
        } else if (statusRes.status !== 404) {
          const errBody = await readResponseBody(statusRes);
          const diag = extractSessionDiagnostics(null, errBody, serverInfo, knownSecrets);
          safeLog("error", {
            action,
            phase: "PAIRING_PRE_CHECK_FAILED",
            session_name: sessionName,
            endpoint: `/api/sessions/${sessionName}`,
            waha_http_status: statusRes.status,
            sanitized_body: errBody,
          });
          return jsonResponse(
            {
              success: false,
              message: diag.failure_reason || "تعذر التحقق من حالة جلسة واتساب في خادم WAHA",
              status_code: statusRes.status,
              waha_http_status: statusRes.status,
              waha_response: redactSensitiveData(errBody, knownSecrets),
              waha_version: diag.waha_version,
              waha_engine: diag.waha_engine,
            },
            502
          );
        }
      } catch {
        safeLog("warn", {
          action,
          phase: "PAIRING_PRE_CHECK_TIMEOUT",
          session_name: sessionName,
          endpoint: `/api/sessions/${sessionName}`,
        });
        return jsonResponse(
          {
            success: false,
            message: "انتهت مهلة التحقق من حالة جلسة واتساب. يرجى إعادة المحاولة.",
          },
          504
        );
      }

      // 2. Already connected guard
      if (isWorkingStatus(currentStatus)) {
        const cleanPhone = (await resolveConnectedPhone(currentSessionData)) || "";
        await updateDbSession("CONNECTED", cleanPhone || null);
        const diag = extractSessionDiagnostics(currentSessionData, null, serverInfo, knownSecrets);

        return jsonResponse({
          success: true,
          alreadyConnected: true,
          status: "CONNECTED",
          session_status: "CONNECTED",
          raw_session_status: currentStatus,
          connected_phone: cleanPhone || null,
          session_name: sessionName,
          waha_version: diag.waha_version,
          waha_engine: diag.waha_engine,
          message: "جلسة واتساب متصلة بالفعل ونشطة.",
        });
      }

      // 3. Phase 2 safe recovery if FAILED -> ONE restart
      if (currentStatus === "FAILED") {
        restartAttempted = true;
        const restartResult = await attemptSingleRestartForFailedSession(currentSessionData, serverInfo);
        restartHttpStatus = restartResult.restartHttpStatus;
        restartSucceeded = restartResult.recovered;
        currentSessionData = restartResult.sessionData;
        currentStatus = restartResult.rawStatus;

        if (!restartResult.recovered) {
          await updateDbSession("FAILED", null);
          const diag = extractSessionDiagnostics(
            currentSessionData,
            restartResult.restartBody,
            serverInfo,
            knownSecrets
          );
          const reauthEval = evaluateRequiresReauth(
            currentStatus,
            restartHttpStatus,
            diag.failure_reason,
            true,
            false
          );
          const diagnostic: DiagnosticDetails = {
            phase: "PAIRING_FAILED_RESTART_UNSUCCESSFUL",
            failed_endpoint: `/api/sessions/${sessionName}/restart`,
            waha_http_status: restartHttpStatus,
            raw_session_status: currentStatus,
            waha_version: diag.waha_version,
            waha_engine: diag.waha_engine,
            failure_reason: diag.failure_reason,
            session_status_details: diag.session_status_details,
            payload_data: diag.payload_data,
            engine_info: diag.engine_info,
            restart_attempted: true,
            restart_succeeded: false,
            restart_http_status: restartHttpStatus,
            requires_reauth: reauthEval.requires_reauth,
            next_action: reauthEval.next_action,
          };
          return jsonResponse(
            {
              success: false,
              status: "FAILED",
              session_status: "FAILED",
              raw_session_status: currentStatus,
              status_code: restartHttpStatus ?? 0,
              waha_http_status: restartHttpStatus ?? 0,
              waha_response: redactSensitiveData(restartResult.restartBody, knownSecrets),
              waha_version: diag.waha_version,
              waha_engine: diag.waha_engine,
              restart_attempted: true,
              restart_succeeded: false,
              restart_http_status: restartHttpStatus,
              requires_reauth: reauthEval.requires_reauth,
              next_action: reauthEval.next_action,
              diagnostic,
              message:
                diag.failure_reason
                  ? `تعذرت إعادة تشغيل جلسة واتساب (${diag.failure_reason}). يمكنك إعادة المحاولة أو تأكيد فصل الجلسة لإعادة الربط.`
                  : "تعذرت إعادة تشغيل جلسة واتساب المتوقفة. يمكنك إعادة المحاولة أو تأكيد فصل الجلسة لإعادة الربط.",
            },
            502
          );
        }

        if (isWorkingStatus(currentStatus)) {
          const cleanPhone = (await resolveConnectedPhone(currentSessionData)) || "";
          await updateDbSession("CONNECTED", cleanPhone || null);
          const diag = extractSessionDiagnostics(currentSessionData, null, serverInfo, knownSecrets);
          return jsonResponse({
            success: true,
            alreadyConnected: true,
            status: "CONNECTED",
            session_status: "CONNECTED",
            raw_session_status: currentStatus,
            connected_phone: cleanPhone || null,
            session_name: sessionName,
            waha_version: diag.waha_version,
            waha_engine: diag.waha_engine,
            restart_attempted: true,
            restart_succeeded: true,
            restart_http_status: restartHttpStatus,
            message: "تمت استعادة اتصال جلسة واتساب بنجاح.",
          });
        }
      } else if (currentStatus === "STOPPED") {
        // 3b. If STOPPED, start it
        try {
          const startRes = await fetchWithTimeout(
            fetchImpl,
            `${wahaBaseUrl}/api/sessions/${encodeURIComponent(sessionName)}/start`,
            { method: "POST", headers: wahaHeaders },
            5000
          );
          if (!startRes.ok && startRes.status !== 409) {
            const startErr = await readResponseBody(startRes);
            const diag = extractSessionDiagnostics(currentSessionData, startErr, serverInfo, knownSecrets);
            safeLog("error", {
              action,
              phase: "PAIRING_START_FAILED",
              session_name: sessionName,
              endpoint: `/api/sessions/${sessionName}/start`,
              waha_http_status: startRes.status,
              waha_version: diag.waha_version,
              waha_engine: diag.waha_engine,
              sanitized_body: startErr,
            });
            const reauthEval = evaluateRequiresReauth(
              currentStatus,
              startRes.status,
              diag.failure_reason,
              false,
              null
            );
            return jsonResponse(
              {
                success: false,
                status: "FAILED",
                session_status: "FAILED",
                raw_session_status: currentStatus,
                message: diag.failure_reason || "تعذر تشغيل جلسة واتساب في الخادم.",
                status_code: startRes.status,
                waha_http_status: startRes.status,
                waha_response: redactSensitiveData(startErr, knownSecrets),
                waha_version: diag.waha_version,
                waha_engine: diag.waha_engine,
                requires_reauth: reauthEval.requires_reauth,
                next_action: reauthEval.next_action,
              },
              502
            );
          }
          currentStatus = "STARTING";
        } catch {
          currentStatus = "STARTING";
        }
      } else if (isPasskeyStatus(currentStatus)) {
        await updateDbSession("SCAN_QR_CODE", null);
        const diag = extractSessionDiagnostics(currentSessionData, null, serverInfo, knownSecrets);
        return jsonResponse({
          success: false,
          status: currentStatus,
          session_status: currentStatus,
          raw_session_status: currentStatus,
          requires_passkey: true,
          requires_reauth: false,
          next_action: "COMPLETE_PASSKEY_IN_WHATSAPP",
          session_name: sessionName,
          waha_version: diag.waha_version,
          waha_engine: diag.waha_engine,
          message: "تتطلب جلسة واتساب تأكيد مفتاح المرور (Passkey) من الهاتف قبل طلب كود جديد.",
        });
      } else if (currentStatus !== "SCAN_QR_CODE" && currentStatus !== "STARTING") {
        // Unknown future status in pairing code pre-check: preserve status, never convert to CONNECTED/FAILED
        const diag = extractSessionDiagnostics(currentSessionData, null, serverInfo, knownSecrets);
        return jsonResponse({
          success: false,
          status: currentStatus,
          session_status: currentStatus,
          raw_session_status: currentStatus,
          whatsapp_connected: false,
          requires_reauth: false,
          next_action: "CHECK_STATUS",
          session_name: sessionName,
          waha_version: diag.waha_version,
          waha_engine: diag.waha_engine,
          message: `أرجع خادم واتساب حالة غير معروفة (${currentStatus}). تم الحفاظ على الجلسة دون تغيير.`,
        });
      }

      // 4. Bounded polling waiting for SCAN_QR_CODE or WORKING readiness
      const overallDeadline = Date.now() + pairingPollBudgetMs;
      let sessionReadyForPairing = currentStatus === "SCAN_QR_CODE";

      while (!sessionReadyForPairing && Date.now() < overallDeadline) {
        const remainingMs = Math.max(1000, overallDeadline - Date.now());
        const perRequestTimeout = Math.min(2500, remainingMs);

        try {
          const pollRes = await fetchWithTimeout(
            fetchImpl,
            `${wahaBaseUrl}/api/sessions/${encodeURIComponent(sessionName)}`,
            { method: "GET", headers: wahaHeaders },
            perRequestTimeout
          );

          if (pollRes.ok) {
            const pollData: any = await readResponseBody(pollRes);
            const polledStatus = extractRawStatus(pollData?.status, "");
            currentStatus = polledStatus || currentStatus;
            currentSessionData = pollData;

            if (isWorkingStatus(polledStatus)) {
              const cleanPhone = (await resolveConnectedPhone(pollData)) || "";
              await updateDbSession("CONNECTED", cleanPhone || null);
              const diag = extractSessionDiagnostics(pollData, null, serverInfo, knownSecrets);
              return jsonResponse({
                success: true,
                alreadyConnected: true,
                status: "CONNECTED",
                session_status: "CONNECTED",
                raw_session_status: polledStatus,
                connected_phone: cleanPhone || null,
                session_name: sessionName,
                waha_version: diag.waha_version,
                waha_engine: diag.waha_engine,
                restart_attempted: restartAttempted,
                restart_succeeded: restartSucceeded,
                message: "جلسة واتساب متصلة بالفعل ونشطة.",
              });
            }

            if (polledStatus === "SCAN_QR_CODE") {
              sessionReadyForPairing = true;
              break;
            }

            if (isPasskeyStatus(polledStatus)) {
              await updateDbSession("SCAN_QR_CODE", null);
              const diag = extractSessionDiagnostics(pollData, null, serverInfo, knownSecrets);
              return jsonResponse({
                success: false,
                status: polledStatus,
                session_status: polledStatus,
                raw_session_status: polledStatus,
                requires_passkey: true,
                requires_reauth: false,
                next_action: "COMPLETE_PASSKEY_IN_WHATSAPP",
                session_name: sessionName,
                waha_version: diag.waha_version,
                waha_engine: diag.waha_engine,
                message: "تتطلب جلسة واتساب تأكيد مفتاح المرور (Passkey) من الهاتف.",
              });
            }

            if (polledStatus === "FAILED" || polledStatus === "STOPPED") {
              if (polledStatus === "FAILED") {
                await updateDbSession("FAILED", null);
              }
              const diag = extractSessionDiagnostics(pollData, null, serverInfo, knownSecrets);
              const reauthEval = evaluateRequiresReauth(
                polledStatus,
                pollRes.status,
                diag.failure_reason,
                restartAttempted,
                false
              );
              return jsonResponse(
                {
                  success: false,
                  message: diag.failure_reason || "توقفت جلسة واتساب في الخادم أثناء محاولة التهيئة. يرجى المحاولة لاحقاً.",
                  status: polledStatus,
                  session_status: polledStatus,
                  raw_session_status: polledStatus,
                  waha_http_status: pollRes.status,
                  waha_version: diag.waha_version,
                  waha_engine: diag.waha_engine,
                  requires_reauth: reauthEval.requires_reauth,
                  next_action: reauthEval.next_action,
                },
                502
              );
            }

            if (polledStatus && polledStatus !== "STARTING" && !isKnownWahaStatus(polledStatus)) {
              const diag = extractSessionDiagnostics(pollData, null, serverInfo, knownSecrets);
              return jsonResponse({
                success: false,
                status: polledStatus,
                session_status: polledStatus,
                raw_session_status: polledStatus,
                whatsapp_connected: false,
                requires_reauth: false,
                next_action: "CHECK_STATUS",
                session_name: sessionName,
                waha_version: diag.waha_version,
                waha_engine: diag.waha_engine,
                message: `أرجع خادم واتساب حالة غير معروفة (${polledStatus}). تم الحفاظ على الجلسة دون تغيير.`,
              });
            }
          }
        } catch {
          // Retry if time permits
        }

        if (!sessionReadyForPairing) {
          const sleepTime = Math.min(pairingPollIntervalMs, Math.max(50, overallDeadline - Date.now()));
          if (Date.now() >= overallDeadline) break;
          await new Promise((resolve) => setTimeout(resolve, sleepTime));
        }
      }

      if (!sessionReadyForPairing) {
        const diag = extractSessionDiagnostics(currentSessionData, null, serverInfo, knownSecrets);
        return jsonResponse(
          {
            success: false,
            message: "خادم واتساب لا يزال قيد بدء التشغيل (STARTING). يرجى الانتظار بضع ثوانٍ ثم إعادة المحاولة.",
            session_status: currentStatus,
            raw_session_status: currentStatus,
            waha_version: diag.waha_version,
            waha_engine: diag.waha_engine,
          },
          503
        );
      }

      // 5. Request pairing code from WAHA
      let pairingRes: Response | null = null;
      let usedEndpoint = "";

      const requestCodeEndpoints = [
        `${wahaBaseUrl}/api/${encodeURIComponent(sessionName)}/auth/request-code`,
        `${wahaBaseUrl}/api/${encodeURIComponent(sessionName)}/request-code`,
      ];

      for (const endpoint of requestCodeEndpoints) {
        try {
          pairingRes = await fetchWithTimeout(
            fetchImpl,
            endpoint,
            {
              method: "POST",
              headers: wahaHeaders,
              body: JSON.stringify({ phoneNumber: normalizedPhone }),
            },
            10000
          );
          usedEndpoint = endpoint;
          if (pairingRes.status !== 404) {
            break;
          }
        } catch {
          safeLog("warn", {
            action,
            phase: "REQUEST_CODE_TIMEOUT",
            session_name: sessionName,
            endpoint,
          });
          return jsonResponse(
            {
              success: false,
              message: "انتهت مهلة الاتصال بخادم واتساب أثناء طلب كود الاقتران. يرجى المحاولة مرة أخرى.",
            },
            504
          );
        }
      }

      if (!pairingRes) {
        return jsonResponse(
          {
            success: false,
            message: "تعذر الوصول إلى نقطة اتصال كود الاقتران في خادم WAHA.",
          },
          502
        );
      }

      if (!pairingRes.ok) {
        const cachedErrData = await readResponseBody(pairingRes);
        const diag = extractSessionDiagnostics(currentSessionData, cachedErrData, serverInfo, knownSecrets);
        safeLog("error", {
          action,
          phase: "REQUEST_CODE_FAILED",
          session_name: sessionName,
          endpoint: usedEndpoint.replace(wahaBaseUrl, ""),
          waha_http_status: pairingRes.status,
          waha_version: diag.waha_version,
          waha_engine: diag.waha_engine,
          sanitized_body: cachedErrData,
        });

        let userMessage = diag.failure_reason || "رفض خادم واتساب إنشاء كود الاقتران.";
        const lowerErr = String(diag.failure_reason || "").toLowerCase();
        if (lowerErr.includes("invalid") && lowerErr.includes("phone")) {
          userMessage = "رقم الهاتف غير مسجل في واتساب أو غير صالح للاقتران.";
        } else if (lowerErr.includes("rate") || lowerErr.includes("too many")) {
          userMessage = "تم تجاوز الحد المسموح لمحاولات طلب الكود. يرجى الانتظار قليلاً.";
        } else if (lowerErr.includes("conflict") || lowerErr.includes("already")) {
          userMessage = "هناك عملية اقتران أو جلسة نشطة بالفعل في الخادم.";
        }

        const reauthEval = evaluateRequiresReauth(
          currentStatus,
          pairingRes.status,
          diag.failure_reason,
          restartAttempted,
          restartSucceeded
        );

        return jsonResponse(
          {
            success: false,
            message: userMessage,
            status_code: pairingRes.status,
            waha_http_status: pairingRes.status,
            waha_response: redactSensitiveData(cachedErrData, knownSecrets),
            raw_session_status: currentStatus,
            waha_version: diag.waha_version,
            waha_engine: diag.waha_engine,
            requires_reauth: reauthEval.requires_reauth,
            next_action: reauthEval.next_action,
          },
          502
        );
      }

      const pairingData: any = await readResponseBody(pairingRes);
      let code: string | null = null;
      if (typeof pairingData?.code === "string") {
        code = pairingData.code.trim();
      } else if (typeof pairingData?.data?.code === "string") {
        code = pairingData.data.code.trim();
      } else if (typeof pairingData?.result?.code === "string") {
        code = pairingData.result.code.trim();
      } else if (typeof pairingData?.pairingCode === "string") {
        code = pairingData.pairingCode.trim();
      }

      if (!code) {
        return jsonResponse(
          {
            success: false,
            message: "لم يتم العثور على رمز اقتران صالح في استجابة خادم واتساب.",
            waha_response: redactSensitiveData(pairingData, knownSecrets),
          },
          502
        );
      }

      await updateDbSession("SCAN_QR_CODE", null);
      const diag = extractSessionDiagnostics(currentSessionData, null, serverInfo, knownSecrets);

      return jsonResponse({
        success: true,
        code,
        status: "SCAN_QR_CODE",
        session_status: "SCAN_QR_CODE",
        raw_session_status: "SCAN_QR_CODE",
        session_name: sessionName,
        waha_version: diag.waha_version,
        waha_engine: diag.waha_engine,
        restart_attempted: restartAttempted,
        restart_succeeded: restartSucceeded,
        message: "تم إنشاء كود الاقتران بنجاح.",
      });
    }

    // =========================================================================
    // ACTION: REINIT_AFTER_CONFIRMATION (Phase 3: Teacher-confirmed Logout -> Start)
    // =========================================================================
    if (action === "REINIT_AFTER_CONFIRMATION") {
      if (body.confirm_logout !== true) {
        return jsonResponse(
          {
            success: false,
            requires_confirmation: true,
            message: "يتطلب فصل الجلسة وإعادة التهيئة تأكيدًا صريحًا من المدرس قبل التنفيذ.",
          },
          400
        );
      }

      if (!wahaWebhookSecret || !wahaWebhookSecret.trim()) {
        return jsonResponse(
          {
            success: false,
            message: "Server configuration error: WAHA_WEBHOOK_SECRET is not configured",
          },
          500
        );
      }

      const serverInfo = await fetchWahaServerInfo();

      // 1. Read existing session first so we preserve non-webhook config if present
      let existingConfig: Record<string, unknown> | null = null;
      try {
        const preGetRes = await fetchWithTimeout(
          fetchImpl,
          `${wahaBaseUrl}/api/sessions/${encodeURIComponent(sessionName)}`,
          { method: "GET", headers: wahaHeaders },
          5000
        );
        if (preGetRes.ok) {
          const preData: any = await readResponseBody(preGetRes);
          if (hasWahaSessionOwnershipMismatch(preData)) {
            safeLog("warn", {
              action,
              phase: "OWNERSHIP_MISMATCH_WAHA",
              session_name: sessionName,
            });
            return jsonResponse(
              {
                success: false,
                message: "Session ownership verification failed",
              },
              403
            );
          }
          if (preData?.config && typeof preData.config === "object") {
            existingConfig = preData.config;
          }
        }
      } catch {
        // Non-fatal
      }

      // 2. Execute LOGOUT (only because confirm_logout === true)
      let logoutHttpStatus: number | null = null;
      try {
        const logoutRes = await fetchWithTimeout(
          fetchImpl,
          `${wahaBaseUrl}/api/sessions/${encodeURIComponent(sessionName)}/logout`,
          { method: "POST", headers: wahaHeaders },
          12000
        );
        logoutHttpStatus = logoutRes.status;
        const logoutBody = await readResponseBody(logoutRes);
        safeLog(logoutRes.ok || logoutRes.status === 404 || logoutRes.status === 422 ? "info" : "error", {
          action,
          phase: "CONFIRMED_LOGOUT",
          session_name: sessionName,
          endpoint: `/api/sessions/${sessionName}/logout`,
          waha_http_status: logoutRes.status,
          sanitized_body: logoutBody,
        });

        if (!logoutRes.ok && logoutRes.status !== 404 && logoutRes.status !== 422) {
          return jsonResponse(
            {
              success: false,
              status: "FAILED",
              session_status: "FAILED",
              waha_http_status: logoutRes.status,
              status_code: logoutRes.status,
              waha_response: redactSensitiveData(logoutBody, knownSecrets),
              waha_version: serverInfo.version,
              waha_engine: serverInfo.engine,
              message: extractWahaErrorMessage(logoutBody) || `فشل فصل جلسة واتساب (رمز الخطأ: ${logoutRes.status})`,
            },
            502
          );
        }
      } catch (err) {
        const msg = err instanceof Error ? err.message : String(err);
        safeLog("error", {
          action,
          phase: "CONFIRMED_LOGOUT_EXCEPTION",
          session_name: sessionName,
          error: msg,
        });
        return jsonResponse(
          {
            success: false,
            message: "تعذر الاتصال بخادم واتساب أثناء فصل الجلسة.",
          },
          502
        );
      }

      await updateDbSession("DISCONNECTED", null);

      // 3. Ensure session exists with preserved config + webhook (never DELETE)
      try {
        const checkRes = await fetchWithTimeout(
          fetchImpl,
          `${wahaBaseUrl}/api/sessions/${encodeURIComponent(sessionName)}`,
          { method: "GET", headers: wahaHeaders },
          5000
        );
        if (checkRes.status === 404) {
          const createRes = await fetchWithTimeout(
            fetchImpl,
            `${wahaBaseUrl}/api/sessions`,
            {
              method: "POST",
              headers: wahaHeaders,
              body: JSON.stringify({
                name: sessionName,
                start: false,
                config: buildSessionConfig(webhookUrl, wahaWebhookSecret, existingConfig, engineName),
              }),
            },
            10000
          );
          if (!createRes.ok && createRes.status !== 409) {
            const errBody = await readResponseBody(createRes);
            return jsonResponse(
              {
                success: false,
                waha_http_status: createRes.status,
                waha_response: redactSensitiveData(errBody, knownSecrets),
                message: `تعذر تجهيز الجلسة بعد الفصل (رمز الخطأ: ${createRes.status})`,
              },
              502
            );
          }
        } else if (checkRes.ok) {
          const checkData: any = await readResponseBody(checkRes);
          const sessionEngine = resolveSessionEngine(checkData, checkData?.serverInfo);
          if (!isWebhookConfigured(checkData?.config, webhookUrl, wahaWebhookSecret, sessionEngine)) {
            const rec = await reconcileSessionConfig(checkData?.config ?? existingConfig, sessionEngine);
            if (!rec.ok) {
              return jsonResponse(
                {
                  success: false,
                  waha_http_status: rec.status,
                  message: `فشل التحقق من إعدادات Webhook بعد الفصل (رمز الخطأ: ${rec.status})`,
                },
                502
              );
            }
          }
        }
      } catch {
        return jsonResponse(
          {
            success: false,
            message: "تعذر التحقق من الجلسة بعد فصلها.",
          },
          502
        );
      }

      // 4. Execute START after confirmed LOGOUT
      try {
        const startRes = await fetchWithTimeout(
          fetchImpl,
          `${wahaBaseUrl}/api/sessions/${encodeURIComponent(sessionName)}/start`,
          { method: "POST", headers: wahaHeaders },
          12000
        );
        const startBody: any = await readResponseBody(startRes);
        safeLog(startRes.ok || startRes.status === 409 ? "info" : "error", {
          action,
          phase: "START_AFTER_CONFIRMED_LOGOUT",
          session_name: sessionName,
          endpoint: `/api/sessions/${sessionName}/start`,
          waha_http_status: startRes.status,
          sanitized_body: startBody,
        });

        if (!startRes.ok && startRes.status !== 409) {
          await updateDbSession("FAILED", null);
          return jsonResponse(
            {
              success: false,
              status: "FAILED",
              session_status: "FAILED",
              waha_http_status: startRes.status,
              status_code: startRes.status,
              waha_response: redactSensitiveData(startBody, knownSecrets),
              waha_version: serverInfo.version,
              waha_engine: serverInfo.engine,
              message: extractWahaErrorMessage(startBody) || `فشل بدء الجلسة بعد الفصل (رمز الخطأ: ${startRes.status})`,
            },
            502
          );
        }
      } catch (err) {
        safeLog("warn", {
          action,
          phase: "START_AFTER_CONFIRMED_LOGOUT_NOTICE",
          session_name: sessionName,
          error: err instanceof Error ? err.message : String(err),
        });
      }

      // 5. Inspect post-start status & fetch QR if SCAN_QR_CODE
      let postStatus = "SCAN_QR_CODE";
      try {
        const postGetRes = await fetchWithTimeout(
          fetchImpl,
          `${wahaBaseUrl}/api/sessions/${encodeURIComponent(sessionName)}`,
          { method: "GET", headers: wahaHeaders },
          5000
        );
        if (postGetRes.ok) {
          const postData: any = await readResponseBody(postGetRes);
          postStatus = extractRawStatus(postData?.status, "SCAN_QR_CODE");
        }
      } catch {
        // Fallback to SCAN_QR_CODE
      }

      if (postStatus === "STARTING") {
        await updateDbSession("SCAN_QR_CODE", null);
        return jsonResponse({
          success: true,
          reinitialized: true,
          logout_http_status: logoutHttpStatus,
          status: "STARTING",
          session_status: "STARTING",
          raw_session_status: "STARTING",
          session_name: sessionName,
          waha_version: serverInfo.version,
          waha_engine: serverInfo.engine,
          qr: null,
          message: "تم فصل الجلسة القديمة وبدأت إعادة التهيئة، يرجى الانتظار...",
        });
      }

      const { qrData } = await fetchQrCode();
      await updateDbSession("SCAN_QR_CODE", null);

      return jsonResponse({
        success: true,
        reinitialized: true,
        logout_http_status: logoutHttpStatus,
        status: "SCAN_QR_CODE",
        session_status: "SCAN_QR_CODE",
        raw_session_status: postStatus,
        session_name: sessionName,
        waha_version: serverInfo.version,
        waha_engine: serverInfo.engine,
        qr: qrData,
        message: "تم فصل الجلسة القديمة وتجهيز الجلسة للربط من جديد.",
      });
    }

    // =========================================================================
    // ACTION: LOGOUT
    // =========================================================================
    if (action === "LOGOUT") {
      try {
        const logoutRes = await fetchWithTimeout(
          fetchImpl,
          `${wahaBaseUrl}/api/sessions/${encodeURIComponent(sessionName)}/logout`,
          { method: "POST", headers: wahaHeaders },
          12000
        );
        safeLog("info", {
          action,
          session_name: sessionName,
          endpoint: `/api/sessions/${sessionName}/logout`,
          waha_http_status: logoutRes.status,
        });
      } catch (err) {
        safeLog("warn", {
          action,
          session_name: sessionName,
          endpoint: `/api/sessions/${sessionName}/logout`,
          error: err instanceof Error ? err.message : String(err),
        });
      }

      await updateDbSession("DISCONNECTED", null);

      return jsonResponse({
        success: true,
        status: "DISCONNECTED",
        session_status: "DISCONNECTED",
        raw_session_status: "STOPPED",
        session_name: sessionName,
        message: "WhatsApp session disconnected",
      });
    }

    return jsonResponse(
      { success: false, message: `Action not handled: ${action}` },
      400
    );
    } finally {
      if (lockAcquired) {
        opsMap.delete(sessionName);
      }
    }
  } catch (error) {
    logError("waha-session unhandled error:", error instanceof Error ? error.message : String(error));
    return jsonResponse(
      {
        success: false,
        message: error instanceof Error ? error.message : "Internal error",
      },
      500
    );
  }
}

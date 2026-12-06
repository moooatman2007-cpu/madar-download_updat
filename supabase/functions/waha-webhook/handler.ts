export const corsHeaders: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers":
    "content-type, authorization, apikey, x-client-info",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

export const ALLOWED_DB_SESSION_STATUSES = new Set([
  "DISCONNECTED",
  "SCAN_QR_CODE",
  "CONNECTED",
  "FAILED",
]);

export interface WebhookSessionRow {
  teacher_id: string;
  session_name: string;
  status: string;
  connected_phone?: string | null;
}

export interface WahaWebhookDeps {
  wahaBaseUrl: string;
  wahaApiKey: string;
  wahaWebhookSecret: string;
  findSessionByName: (sessionName: string) => Promise<{
    data: WebhookSessionRow | null;
    error: { message?: string } | null;
  }>;
  upsertSessionStatus: (payload: {
    teacher_id: string;
    session_name: string;
    status: string;
    last_connected_at: string | null;
    updated_at: string;
  }) => Promise<{ error?: { message?: string } | null } | void>;
  findContact: (
    teacherId: string,
    phoneE164: string
  ) => Promise<{ id: string } | null>;
  updateContact: (
    contactId: string,
    payload: Record<string, unknown>
  ) => Promise<{ error?: { message?: string } | null }>;
  insertContact: (
    payload: Record<string, unknown>
  ) => Promise<{ data: { id: string } | null; error?: { message?: string } | null }>;
  updateContactByTeacherAndPhone: (
    teacherId: string,
    phoneE164: string,
    payload: Record<string, unknown>
  ) => Promise<{ error?: { message?: string } | null }>;
  recordMessageAck: (payload: {
    session_name: string;
    provider_message_id: string;
    ack: number;
    ack_name: string;
  }) => Promise<{
    data?: { matched_attempts?: number; buffered?: boolean } | null;
    error?: { message?: string } | null;
  }>;
  fetchImpl?: (url: string, init?: RequestInit) => Promise<Response>;
  logInfo?: (...args: unknown[]) => void;
  logWarn?: (...args: unknown[]) => void;
  logError?: (...args: unknown[]) => void;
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
  if (typeof value !== "string") {
    return null;
  }

  const digits = value.replace(/\D/g, "");

  if (/^01[0125][0-9]{8}$/.test(digits)) {
    return `20${digits.slice(1)}`;
  }

  if (/^201[0125][0-9]{8}$/.test(digits)) {
    return digits;
  }

  if (/^00201[0125][0-9]{8}$/.test(digits)) {
    return digits.slice(2);
  }

  if (digits.length >= 8 && digits.length <= 15) {
    return digits;
  }

  return null;
}

function cleanWhatsAppId(value: string): string {
  return value
    .replace(/@c\.us$/i, "")
    .replace(/@lid$/i, "")
    .trim();
}

export function maskIdentifier(value: string | null | undefined): string {
  if (!value) return "null";
  const clean = value.toString();
  if (clean.length <= 6) return "***";
  return `${clean.slice(0, 3)}***${clean.slice(-3)}`;
}

export function isWorkingStatus(status: unknown): boolean {
  if (typeof status !== "string") return false;
  const upper = status.trim().toUpperCase();
  return upper === "WORKING" || upper === "CONNECTED";
}

/**
 * Maps WAHA session.status events safely to the exact CHECK constraint on
 * public.teacher_whatsapp_sessions(status):
 *   CHECK (status IN ('DISCONNECTED', 'SCAN_QR_CODE', 'CONNECTED', 'FAILED'))
 *
 * Unknown future statuses return dbStatus = null so we NEVER convert unknown states
 * into CONNECTED or FAILED and preserve the current DB row while logging diagnostics.
 */
export function normalizeWebhookDbStatus(rawStatus: unknown): {
  rawUpper: string;
  dbStatus: "DISCONNECTED" | "SCAN_QR_CODE" | "CONNECTED" | "FAILED" | null;
  known: boolean;
  isTransient: boolean;
  requiresPasskey: boolean;
} {
  const rawUpper =
    typeof rawStatus === "string" ? rawStatus.trim().toUpperCase() : "";

  if (!rawUpper) {
    return {
      rawUpper: "",
      dbStatus: null,
      known: false,
      isTransient: false,
      requiresPasskey: false,
    };
  }

  if (rawUpper === "WORKING" || rawUpper === "CONNECTED") {
    return {
      rawUpper,
      dbStatus: "CONNECTED",
      known: true,
      isTransient: false,
      requiresPasskey: false,
    };
  }

  if (rawUpper === "SCAN_QR_CODE") {
    return {
      rawUpper,
      dbStatus: "SCAN_QR_CODE",
      known: true,
      isTransient: false,
      requiresPasskey: false,
    };
  }

  if (rawUpper === "STARTING") {
    return {
      rawUpper,
      dbStatus: "SCAN_QR_CODE",
      known: true,
      isTransient: true,
      requiresPasskey: false,
    };
  }

  if (
    rawUpper === "PASSKEY_REQUIRED" ||
    rawUpper === "PASSKEY_CONFIRMATION_REQUIRED"
  ) {
    return {
      rawUpper,
      dbStatus: "SCAN_QR_CODE",
      known: true,
      isTransient: true,
      requiresPasskey: true,
    };
  }

  if (rawUpper === "FAILED") {
    return {
      rawUpper,
      dbStatus: "FAILED",
      known: true,
      isTransient: false,
      requiresPasskey: false,
    };
  }

  if (
    rawUpper === "STOPPED" ||
    rawUpper === "DISCONNECTED" ||
    rawUpper === "NOT_FOUND"
  ) {
    return {
      rawUpper,
      dbStatus: "DISCONNECTED",
      known: true,
      isTransient: false,
      requiresPasskey: false,
    };
  }

  // Unknown future WAHA status: never force CONNECTED or FAILED
  return {
    rawUpper,
    dbStatus: null,
    known: false,
    isTransient: false,
    requiresPasskey: false,
  };
}

export function redactSensitiveString(
  input: string,
  knownSecrets: string[] = []
): string {
  let out = input;
  for (const secret of knownSecrets) {
    if (secret && secret.trim().length >= 4) {
      out = out.split(secret).join("[REDACTED]");
    }
  }
  out = out.replace(/Bearer\s+[A-Za-z0-9._-]+/gi, "Bearer [REDACTED]");
  out = out.replace(
    /data:image\/[a-zA-Z0-9.+-]+;base64,[A-Za-z0-9+/=]+/gi,
    "[REDACTED_QR_DATA]"
  );
  if (out.length > 500) {
    out = `${out.slice(0, 500)}...[truncated]`;
  }
  return out;
}

export function redactSensitiveData(
  value: unknown,
  knownSecrets: string[] = [],
  depth = 0
): unknown {
  if (value === null || value === undefined) return value;
  if (depth > 5) return "[MAX_DEPTH]";

  if (typeof value === "string") {
    if (value.length > 140 && /^[A-Za-z0-9+/=\s]+$/.test(value)) {
      return "[REDACTED_QR_DATA]";
    }
    return redactSensitiveString(value, knownSecrets);
  }

  if (typeof value === "number" || typeof value === "boolean") {
    return value;
  }

  if (Array.isArray(value)) {
    return value
      .slice(0, 20)
      .map((item) => redactSensitiveData(item, knownSecrets, depth + 1));
  }

  if (typeof value === "object") {
    const obj = value as Record<string, unknown>;
    const sanitized: Record<string, unknown> = {};
    const sensitiveKeyRegex =
      /^(key|hmac_key|secret|token|access_token|refresh_token|password|authorization|x-api-key|apikey|qr|qr_base64)$/i;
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

function extractSender(payload: any): string | null {
  const candidates = [
    payload?.from,
    payload?.author,
    payload?.participant,
    payload?.chatId,
  ];
  for (const candidate of candidates) {
    if (typeof candidate === "string" && candidate.trim()) {
      return candidate.trim();
    }
  }
  return null;
}

function timingSafeEqual(a: string, b: string): boolean {
  if (a.length !== b.length) {
    return false;
  }
  let mismatch = 0;
  for (let i = 0; i < a.length; i++) {
    mismatch |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return mismatch === 0;
}

export async function handleWahaWebhookRequest(
  req: Request,
  deps: WahaWebhookDeps
): Promise<Response> {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }

  if (req.method !== "POST") {
    return jsonResponse({ ok: false, error: "Method not allowed" }, 405);
  }

  const fetchImpl = deps.fetchImpl || fetch;
  const logInfo = deps.logInfo || console.log;
  const logWarn = deps.logWarn || console.warn;
  const logError = deps.logError || console.error;

  const wahaBaseUrl = (deps.wahaBaseUrl || "").replace(/\/+$/, "");
  const wahaApiKey = deps.wahaApiKey || "";
  const webhookSecret = (deps.wahaWebhookSecret || "").trim();
  const knownSecrets = [wahaApiKey, webhookSecret].filter((s) => Boolean(s && s.trim()));

  async function wahaGet(path: string, timeoutMs = 10000) {
    const controller = new AbortController();
    const timeoutId = setTimeout(() => controller.abort(), timeoutMs);
    const startedAt = Date.now();
    try {
      const response = await fetchImpl(`${wahaBaseUrl}${path}`, {
        method: "GET",
        headers: {
          Accept: "application/json",
          "X-Api-Key": wahaApiKey,
        },
        signal: controller.signal,
      });
      const latencyMs = Date.now() - startedAt;
      const raw = await response.text();
      let data: unknown = null;
      try {
        data = raw ? JSON.parse(raw) : null;
      } catch {
        data = raw;
      }
      return { ok: response.ok, status: response.status, latencyMs, data };
    } finally {
      clearTimeout(timeoutId);
    }
  }

  async function resolveLid(sessionName: string, lid: string) {
    const encodedSession = encodeURIComponent(sessionName);
    const encodedLid = encodeURIComponent(lid);
    let res = await wahaGet(`/api/${encodedSession}/lids/${encodedLid}`);
    if (!res.ok) {
      res = await wahaGet(`/api/lids/${encodedLid}`);
    }
    return res;
  }

  try {
    if (!webhookSecret) {
      logError("WAHA_WEBHOOK_SECRET is not configured");
      return jsonResponse(
        { ok: false, error: "Unauthorized webhook configuration" },
        401
      );
    }

    const signatureHeader =
      req.headers.get("X-Webhook-Hmac") ||
      req.headers.get("X-Hub-Signature") ||
      req.headers.get("X-WAHA-Signature");

    if (!signatureHeader) {
      logWarn("WAHA webhook rejected: missing signature header");
      return jsonResponse({ ok: false, error: "Missing webhook signature" }, 401);
    }

    const cleanSig = signatureHeader
      .replace(/^sha256=/i, "")
      .replace(/^sha512=/i, "")
      .trim()
      .toLowerCase();

    const rawBody = await req.text();
    if (!rawBody) {
      return jsonResponse({ ok: false, error: "Empty request body" }, 400);
    }

    const enc = new TextEncoder();
    const keyData = enc.encode(webhookSecret);
    const msgData = enc.encode(rawBody);

    let isValidSignature = false;
    for (const hashAlg of ["SHA-256", "SHA-512"] as const) {
      try {
        const cryptoKey = await crypto.subtle.importKey(
          "raw",
          keyData,
          { name: "HMAC", hash: hashAlg },
          false,
          ["sign"]
        );
        const signatureBuffer = await crypto.subtle.sign(
          "HMAC",
          cryptoKey,
          msgData
        );
        const signatureArray = Array.from(new Uint8Array(signatureBuffer));
        const computedHex = signatureArray
          .map((b) => b.toString(16).padStart(2, "0"))
          .join("")
          .toLowerCase();

        if (timingSafeEqual(computedHex, cleanSig)) {
          isValidSignature = true;
          break;
        }
      } catch {
        // Try next algorithm
      }
    }

    if (!isValidSignature) {
      logWarn("WAHA webhook rejected: invalid signature");
      return jsonResponse({ ok: false, error: "Invalid webhook signature" }, 401);
    }

    let body: any;
    try {
      body = JSON.parse(rawBody);
    } catch {
      return jsonResponse({ ok: false, error: "Invalid JSON payload" }, 400);
    }

    const event = body?.event;
    if (event !== "message" && event !== "message.ack" && event !== "session.status") {
      return jsonResponse({
        ok: true,
        ignored: true,
        reason: "Unsupported event type",
        event: event ?? null,
      });
    }

    if (event === "message.ack") {
      const sessionName = typeof body?.session === "string" ? body.session.trim() : "";
      const payload = body?.payload;
      if (!sessionName || !payload || typeof payload !== "object") {
        return jsonResponse({ ok: false, error: "Invalid message.ack payload" }, 400);
      }
      if (payload.fromMe !== true) {
        return jsonResponse({ ok: true, ignored: true, reason: "Incoming message acknowledgement" });
      }
      const providerMessageId = typeof payload.id === "string" ? payload.id.trim() : "";
      const ack = Number(payload.ack);
      if (!providerMessageId || !Number.isInteger(ack) || ack < -1 || ack > 4) {
        return jsonResponse({ ok: false, error: "Invalid message acknowledgement identity or status" }, 400);
      }
      const ackNames: Record<number, string> = {
        [-1]: "ERROR",
        0: "PENDING",
        1: "SERVER",
        2: "DEVICE",
        3: "READ",
        4: "PLAYED",
      };
      const { data: session, error: sessionError } = await deps.findSessionByName(sessionName);
      if (sessionError) {
        logError("[waha-webhook] message.ack session lookup failed:", sessionError.message || "unknown");
        return jsonResponse({ ok: false, error: "Session lookup failed" }, 503);
      }
      if (!session?.teacher_id) {
        return jsonResponse({ ok: true, ignored: true, reason: "Unknown WhatsApp session" });
      }
      if (
        sessionName.startsWith("teacher_") &&
        sessionName !== `teacher_${session.teacher_id}`
      ) {
        return jsonResponse({ ok: true, ignored: true, reason: "Session ownership mismatch" });
      }

      const recorded = await deps.recordMessageAck({
        session_name: sessionName,
        provider_message_id: providerMessageId,
        ack,
        ack_name: ackNames[ack],
      });
      if (recorded?.error) {
        logError("[waha-webhook] message.ack persistence failed:", recorded.error.message || "unknown");
        return jsonResponse({ ok: false, error: "Failed to persist message acknowledgement" }, 503);
      }
      return jsonResponse({
        ok: true,
        processed: true,
        event: "message.ack",
        ack,
        ack_name: ackNames[ack],
        matched_attempts: recorded?.data?.matched_attempts ?? 0,
        buffered: recorded?.data?.buffered ?? false,
      });
    }

    if (event === "session.status") {
      const sessionName =
        (typeof body?.session === "string" && body.session.trim()) ||
        (typeof body?.payload?.name === "string" && body.payload.name.trim()) ||
        (typeof body?.payload?.session === "string" &&
          body.payload.session.trim()) ||
        "";

      const rawStatus =
        (typeof body?.payload?.status === "string" &&
          body.payload.status.trim()) ||
        (typeof body?.payload === "string" && body.payload.trim()) ||
        (typeof body?.status === "string" && body.status.trim()) ||
        "";

      if (sessionName && rawStatus) {
        const mapped = normalizeWebhookDbStatus(rawStatus);
        const { data: session } = await deps.findSessionByName(sessionName);

        // Cross-teacher ownership check
        if (
          session?.teacher_id &&
          sessionName.startsWith("teacher_") &&
          sessionName !== `teacher_${session.teacher_id}`
        ) {
          logWarn(
            "[waha-webhook] session.status rejected: session ownership mismatch",
            JSON.stringify({
              session: maskIdentifier(sessionName),
              owner: maskIdentifier(session.teacher_id),
            })
          );
          return jsonResponse({
            ok: true,
            ignored: true,
            reason: "Session ownership mismatch",
          });
        }

        let teacherId = session?.teacher_id || null;
        if (!teacherId && sessionName.startsWith("teacher_")) {
          const candidateId = sessionName.substring("teacher_".length).trim();
          const uuidRegex =
            /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
          if (uuidRegex.test(candidateId)) {
            teacherId = candidateId;
          }
        }

        if (teacherId) {
          const now = new Date().toISOString();
          const rawReason =
            body?.payload?.reason ||
            body?.payload?.error ||
            body?.payload?.message ||
            body?.reason ||
            body?.error ||
            null;
          const sanitizedReason =
            typeof rawReason === "string"
              ? redactSensitiveString(rawReason, knownSecrets).slice(0, 300)
              : redactSensitiveData(rawReason, knownSecrets);
          const sanitizedPayloadData = redactSensitiveData(
            body?.payload?.data ?? null,
            knownSecrets
          );

          if (mapped.rawUpper === "FAILED") {
            logError(
              "[waha-webhook] session.status FAILED diagnostic:",
              JSON.stringify({
                session: sessionName,
                teacher_id: maskIdentifier(teacherId),
                raw_status: mapped.rawUpper,
                reason: sanitizedReason,
                payload_data: sanitizedPayloadData,
              })
            );
          } else if (mapped.requiresPasskey || !mapped.known) {
            logInfo(
              "[waha-webhook] session.status diagnostic:",
              JSON.stringify({
                session: sessionName,
                teacher_id: maskIdentifier(teacherId),
                raw_status: mapped.rawUpper,
                mapped_db_status: mapped.dbStatus,
                known_status: mapped.known,
                payload_data: sanitizedPayloadData,
              })
            );
          }

          // Unknown future status: never convert to CONNECTED or FAILED, and preserve current DB row
          if (!mapped.known || !mapped.dbStatus) {
            return jsonResponse({
              ok: true,
              processed: true,
              event: "session.status",
              raw_status: mapped.rawUpper,
              db_status_preserved: true,
            });
          }

          // Guard: Do not overwrite an existing CONNECTED session with transient STARTING/PASSKEY events
          if (session?.status === "CONNECTED" && mapped.isTransient) {
            logInfo(
              `[waha-webhook] Preserving CONNECTED status for session ${sessionName}, ignoring transient status: ${mapped.rawUpper}`
            );
            return jsonResponse({
              ok: true,
              processed: true,
              event: "session.status",
              raw_status: mapped.rawUpper,
              db_status_preserved: true,
            });
          }

          if (!ALLOWED_DB_SESSION_STATUSES.has(mapped.dbStatus)) {
            return jsonResponse({
              ok: true,
              processed: true,
              event: "session.status",
              raw_status: mapped.rawUpper,
              db_status_preserved: true,
            });
          }

          await deps.upsertSessionStatus({
            teacher_id: teacherId,
            session_name: sessionName,
            status: mapped.dbStatus,
            last_connected_at: mapped.dbStatus === "CONNECTED" ? now : null,
            updated_at: now,
          });

          return jsonResponse({
            ok: true,
            processed: true,
            event: "session.status",
            raw_status: mapped.rawUpper,
            db_status: mapped.dbStatus,
          });
        }
      }

      return jsonResponse({ ok: true, processed: true, event: "session.status" });
    }

    const sessionName = body?.session;
    const payload = body?.payload;

    if (
      typeof sessionName !== "string" ||
      !sessionName.trim() ||
      !payload ||
      typeof payload !== "object"
    ) {
      return jsonResponse(
        { ok: false, error: "Invalid WAHA message payload" },
        400
      );
    }

    if (payload?.fromMe === true) {
      return jsonResponse({
        ok: true,
        ignored: true,
        reason: "Outgoing message",
      });
    }

    const sender = extractSender(payload);
    if (!sender) {
      return jsonResponse({
        ok: true,
        ignored: true,
        reason: "No sender identifier",
      });
    }

    if (sender.endsWith("@g.us")) {
      return jsonResponse({
        ok: true,
        ignored: true,
        reason: "Group message",
      });
    }

    const { data: session, error: sessionError } =
      await deps.findSessionByName(sessionName);

    if (sessionError) {
      logError(
        "WAHA webhook session lookup failed:",
        sessionError.message
      );
      return jsonResponse({ ok: false, error: "Session lookup failed" }, 200);
    }

    if (!session) {
      logWarn(
        "WAHA webhook received event for unknown session:",
        sessionName
      );
      return jsonResponse({
        ok: true,
        ignored: true,
        reason: "Unknown WhatsApp session",
        session: sessionName,
      });
    }

    if (!isWorkingStatus(session.status)) {
      return jsonResponse({
        ok: true,
        ignored: true,
        reason: "WhatsApp session is not working",
        session: sessionName,
        session_status: session.status,
      });
    }

    let phoneE164: string | null = null;
    let chatId = sender;

    if (sender.endsWith("@c.us")) {
      const rawPhone = cleanWhatsAppId(sender);
      phoneE164 = normalizeEgyptianPhone(rawPhone);

      if (!phoneE164) {
        logWarn(
          "Non-Egyptian or invalid phone from WAHA @c.us sender:",
          maskIdentifier(rawPhone)
        );
        return jsonResponse({
          ok: true,
          saved: false,
          ignored: true,
          reason: "Non-standard or invalid phone number",
        });
      }
    } else if (sender.endsWith("@lid")) {
      const lidNumber = cleanWhatsAppId(sender);
      const lidResponse = await resolveLid(sessionName, lidNumber);

      if (!lidResponse.ok) {
        logWarn("WAHA LID lookup failed:", {
          status: lidResponse.status,
          lid: maskIdentifier(lidNumber),
        });
        return jsonResponse({
          ok: true,
          saved: false,
          reason: "Could not resolve WhatsApp LID",
          session: sessionName,
        });
      }

      const lidData = lidResponse.data as {
        lid?: string | null;
        pn?: string | null;
      };

      if (!lidData?.pn) {
        return jsonResponse({
          ok: true,
          saved: false,
          reason: "WAHA has no phone mapping for this LID yet",
          session: sessionName,
        });
      }

      const rawPhone = cleanWhatsAppId(lidData.pn);
      phoneE164 = normalizeEgyptianPhone(rawPhone);

      if (!phoneE164) {
        return jsonResponse({
          ok: true,
          saved: false,
          reason: "Invalid phone returned by WAHA LID mapping",
        });
      }

      chatId = sender;
    } else {
      return jsonResponse({
        ok: true,
        ignored: true,
        reason: "Unsupported WhatsApp sender type",
      });
    }

    if (!phoneE164) {
      return jsonResponse({
        ok: true,
        saved: false,
        reason: "Could not resolve sender phone",
      });
    }

    const now = new Date().toISOString();
    let contactId: string | null = null;

    const existingContact = await deps.findContact(
      session.teacher_id,
      phoneE164
    );

    if (existingContact?.id) {
      contactId = existingContact.id;
      const { error: updateError } = await deps.updateContact(
        existingContact.id,
        {
          session_name: session.session_name,
          chat_id: chatId,
          updated_at: now,
          last_seen_at: now,
        }
      );

      if (updateError) {
        logError("WAHA contact update failed:", updateError.message);
      }
    } else {
      const { data: inserted, error: insertError } = await deps.insertContact({
        teacher_id: session.teacher_id,
        session_name: session.session_name,
        phone_e164: phoneE164,
        chat_id: chatId,
        updated_at: now,
        last_seen_at: now,
      });

      if (insertError) {
        logWarn(
          "WAHA contact insert notice, attempting update fallback:",
          insertError.message
        );
        await deps.updateContactByTeacherAndPhone(
          session.teacher_id,
          phoneE164,
          {
            session_name: session.session_name,
            chat_id: chatId,
            updated_at: now,
            last_seen_at: now,
          }
        );
      } else {
        contactId = inserted?.id ?? null;
      }
    }

    logInfo(
      "WHATSAPP CONTACT SAVED",
      JSON.stringify({
        teacher_id: maskIdentifier(session.teacher_id),
        session_name: session.session_name,
        phone_e164: maskIdentifier(phoneE164),
        chat_id: maskIdentifier(chatId),
      })
    );

    return jsonResponse({
      ok: true,
      saved: true,
      session: sessionName,
      phone_e164: phoneE164,
      chat_id: chatId,
      contact_id: contactId,
    });
  } catch (error) {
    if (error instanceof DOMException && error.name === "AbortError") {
      return jsonResponse({ ok: false, error: "WAHA request timed out" }, 200);
    }

    logError(
      "WAHA webhook unexpected error:",
      error instanceof Error ? error.message : "Unknown error"
    );

    return jsonResponse({ ok: false, error: "Internal webhook error" }, 200);
  }
}

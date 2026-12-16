// ============================================================================
// MADAR FAMILY — Edge Function: dispatch-family-notifications
// Transactional Outbox Worker -> FCM HTTP v1 Dispatcher.
// Requires Server-Side Secrets:
//   - SUPABASE_URL
//   - SUPABASE_SERVICE_ROLE_KEY
//   - FCM_SERVICE_ACCOUNT_JSON (Google Service Account JSON with firebase.messaging scope)
// ============================================================================

import { createClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";

interface ServiceAccount {
  project_id: string;
  client_email: string;
  private_key: string;
}

interface OutboxItem {
  outbox_id: string;
  family_notification_id: string;
  recipient_user_id: string;
  event_type: string;
  payload: {
    notification_id?: string;
    event_type?: string;
    title?: string;
    body?: string;
    data?: Record<string, unknown>;
  };
  attempt_count: number;
  max_attempts: number;
  lease_token: string;
}

function base64UrlEncode(input: Uint8Array | string): string {
  const bytes = typeof input === "string" ? new TextEncoder().encode(input) : input;
  let binary = "";
  for (const b of bytes) binary += String.fromCharCode(b);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function pemToDer(pem: string): ArrayBuffer {
  const clean = pem
    .replace(/-----BEGIN PRIVATE KEY-----/g, "")
    .replace(/-----END PRIVATE KEY-----/g, "")
    .replace(/\s+/g, "");
  const binary = atob(clean);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return bytes.buffer;
}

async function getFcmAccessToken(sa: ServiceAccount): Promise<string> {
  const now = Math.floor(Date.now() / 1000);
  const header = base64UrlEncode(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claim = base64UrlEncode(
    JSON.stringify({
      iss: sa.client_email,
      scope: "https://www.googleapis.com/auth/firebase.messaging",
      aud: "https://oauth2.googleapis.com/token",
      iat: now,
      exp: now + 3600,
    }),
  );
  const unsigned = `${header}.${claim}`;

  const cryptoKey = await crypto.subtle.importKey(
    "pkcs8",
    pemToDer(sa.private_key),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const sig = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    cryptoKey,
    new TextEncoder().encode(unsigned),
  );
  const assertion = `${unsigned}.${base64UrlEncode(new Uint8Array(sig))}`;

  const resp = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  });

  if (!resp.ok) {
    throw new Error(`FCM OAuth token exchange failed (${resp.status})`);
  }
  const tokenJson = await resp.json();
  return tokenJson.access_token;
}

function isUuid(value: unknown): value is string {
  return typeof value === "string" &&
    /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(value);
}

function buildNotificationDeepLink(data: Record<string, unknown> | undefined): string | null {
  if (!data) return null;
  const role = String(data.recipient_role ?? "").toUpperCase();
  const destination = String(data.destination ?? "").toUpperCase();
  const studentId = data.family_student_id;
  const teacherId = data.teacher_id;
  const threadId = data.thread_id;

  if (role === "PARENT") {
    switch (destination) {
      case "ATTENDANCE":
        return isUuid(studentId) ? `madar://parent/attendance/${studentId}` : "madar://parent/notifications";
      case "HOMEWORK":
        return "madar://parent/homework";
      case "EXAMS":
        return isUuid(studentId) ? `madar://parent/exams/${studentId}` : "madar://parent/notifications";
      case "ANNOUNCEMENTS":
        return "madar://parent/announcements";
      case "PAYMENTS":
        return "madar://parent/payments";
      case "TEACHER_DETAILS":
        if (isUuid(threadId)) return `madar://parent/messages/${threadId}`;
        if (isUuid(studentId) && isUuid(teacherId)) return `madar://parent/teacher/${studentId}/${teacherId}`;
        return "madar://parent/messages";
      default:
        return "madar://parent/notifications";
    }
  }

  if (role === "STUDENT") {
    switch (destination) {
      case "ATTENDANCE":
        return "madar://student/attendance";
      case "HOMEWORK":
        return "madar://student/homework";
      case "EXAMS":
        return "madar://student/exams";
      case "ANNOUNCEMENTS":
        return "madar://student/announcements";
      case "TEACHER_DETAILS":
        if (isUuid(threadId)) return `madar://student/messages/${threadId}`;
        if (isUuid(teacherId)) return `madar://student/teacher/${teacherId}`;
        return "madar://student/messages";
      default:
        return "madar://student/notifications";
    }
  }

  if (role === "TEACHER" && destination === "TEACHER_MESSAGES") {
    return isUuid(threadId) ? `madar://teacher/messages/${threadId}` : "madar://teacher/messages";
  }

  return null;
}

function stringifyDataValues(
  data: Record<string, unknown> | undefined,
  notificationId?: string,
): Record<string, string> {
  const out: Record<string, string> = {};
  if (data) {
    for (const [k, v] of Object.entries(data)) {
      if (v !== undefined && v !== null && typeof v !== "object") out[k] = String(v);
    }
  }
  if (notificationId) out.notification_id = notificationId;
  const deepLink = buildNotificationDeepLink(data);
  if (deepLink) out.deep_link = deepLink;
  return out;
}

Deno.serve(async (req: Request) => {
  if (req.method !== "POST") {
    return new Response(JSON.stringify({ error_code: "METHOD_NOT_ALLOWED" }), { status: 405 });
  }

  const supabaseUrl = Deno.env.get("SUPABASE_URL");
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  const cronSecret = Deno.env.get("MADAR_DISPATCH_SECRET");
  const fcmJsonRaw = Deno.env.get("FCM_SERVICE_ACCOUNT_JSON") ?? Deno.env.get("FIREBASE_SERVICE_ACCOUNT_JSON");

  if (!supabaseUrl || !serviceRoleKey) {
    return new Response(JSON.stringify({ error_code: "TEMPORARY_FAILURE", message: "Supabase config missing" }), {
      status: 500,
      headers: { "Content-Type": "application/json" },
    });
  }

  // Require server-side authorization (Service Role Bearer token or dedicated cron secret)
  const authHeader = req.headers.get("authorization") ?? "";
  const cronHeader = req.headers.get("x-madar-cron-secret") ?? "";
  const isAuthorizedService = authHeader === `Bearer ${serviceRoleKey}`;
  const isAuthorizedCron = Boolean(cronSecret && cronHeader === cronSecret);

  if (!isAuthorizedService && !isAuthorizedCron) {
    return new Response(JSON.stringify({ error_code: "UNAUTHENTICATED", message: "Unauthorized dispatcher invocation" }), {
      status: 401,
      headers: { "Content-Type": "application/json" },
    });
  }

  if (!fcmJsonRaw) {
    return new Response(
      JSON.stringify({
        error_code: "FCM_NOT_CONFIGURED",
        message: "FCM_SERVICE_ACCOUNT_JSON secret is not configured yet",
      }),
      { status: 503, headers: { "Content-Type": "application/json" } },
    );
  }

  let sa: ServiceAccount;
  try {
    sa = JSON.parse(fcmJsonRaw);
    if (!sa.project_id || !sa.client_email || !sa.private_key) {
      throw new Error("Missing service account fields");
    }
  } catch {
    return new Response(JSON.stringify({ error_code: "FCM_INVALID_CONFIG" }), {
      status: 500,
      headers: { "Content-Type": "application/json" },
    });
  }

  const adminClient = createClient(supabaseUrl, serviceRoleKey, {
    auth: { autoRefreshToken: false, persistSession: false },
  });

  const { data: batch, error: claimErr } = await adminClient.rpc(
    "claim_family_notification_outbox_batch",
    { p_batch_size: 25, p_lease_seconds: 60 },
  );

  if (claimErr) {
    return new Response(JSON.stringify({ error_code: "TEMPORARY_FAILURE", message: claimErr.message }), {
      status: 500,
      headers: { "Content-Type": "application/json" },
    });
  }

  const items = (batch ?? []) as OutboxItem[];
  if (items.length === 0) {
    return new Response(JSON.stringify({ claimed: 0, sent: 0, failed: 0 }), {
      status: 200,
      headers: { "Content-Type": "application/json" },
    });
  }

  const accessToken = await getFcmAccessToken(sa);
  const fcmEndpoint = `https://fcm.googleapis.com/v1/projects/${sa.project_id}/messages:send`;

  let sentCount = 0;
  let failedCount = 0;

  for (const item of items) {
    const { data: tokens, error: tokErr } = await adminClient
      .from("push_notification_tokens")
      .select("id, device_token")
      .eq("user_id", item.recipient_user_id)
      .eq("is_active", true);

    if (tokErr) {
      failedCount++;
      await adminClient.rpc("complete_family_notification_outbox_item", {
        p_outbox_id: item.outbox_id,
        p_lease_token: item.lease_token,
        p_status: "RETRY_SCHEDULED",
        p_error: "Token lookup error",
      });
      continue;
    }

    if (!tokens || tokens.length === 0) {
      failedCount++;
      await adminClient.rpc("complete_family_notification_outbox_item", {
        p_outbox_id: item.outbox_id,
        p_lease_token: item.lease_token,
        p_status: "INVALID_TOKEN",
        p_error: "No active FCM tokens for recipient",
      });
      continue;
    }

    let acceptedAny = false;
    let lastError = "";

    for (const tok of tokens) {
      const pushData = stringifyDataValues(
        item.payload?.data,
        item.payload?.notification_id ?? item.family_notification_id,
      );
      const isTeacherChat =
        String(pushData.destination ?? "").toUpperCase() === "TEACHER_MESSAGES" ||
        (
          String(pushData.recipient_role ?? "").toUpperCase() === "TEACHER" &&
          String(pushData.event_type ?? item.event_type).toUpperCase().includes("MESSAGE")
        );
      const fcmResp = await fetch(fcmEndpoint, {
        method: "POST",
        headers: {
          Authorization: `Bearer ${accessToken}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          message: {
            token: tok.device_token,
            notification: {
              title: item.payload?.title ?? "مدار للأسرة",
              body: item.payload?.body ?? "",
            },
            data: pushData,
            android: {
              priority: "HIGH",
              notification: {
                visibility: item.event_type === "LESSON_PAYMENT_RECORDED" ? "PRIVATE" : "PUBLIC",
                ...(isTeacherChat ? { channel_id: "midar_chat_messages_v1" } : {}),
              },
            },
          },
        }),
      });

      if (fcmResp.ok) {
        acceptedAny = true;
      } else {
        const errBody = await fcmResp.text();
        lastError = `FCM HTTP ${fcmResp.status}`;
        if (errBody.includes("UNREGISTERED") || errBody.includes("INVALID_ARGUMENT")) {
          await adminClient
            .from("push_notification_tokens")
            .update({ is_active: false, updated_at: new Date().toISOString() })
            .eq("id", tok.id);
        }
      }
    }

    if (acceptedAny) {
      sentCount++;
      await adminClient.rpc("complete_family_notification_outbox_item", {
        p_outbox_id: item.outbox_id,
        p_lease_token: item.lease_token,
        p_status: "ACCEPTED_BY_FCM",
        p_error: null,
      });
    } else {
      failedCount++;
      await adminClient.rpc("complete_family_notification_outbox_item", {
        p_outbox_id: item.outbox_id,
        p_lease_token: item.lease_token,
        p_status: "RETRY_SCHEDULED",
        p_error: lastError || "FCM delivery failed",
      });
    }
  }

  return new Response(
    JSON.stringify({ claimed: items.length, sent: sentCount, failed: failedCount }),
    { status: 200, headers: { "Content-Type": "application/json" } },
  );
});

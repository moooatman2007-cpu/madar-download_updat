export interface SubscriptionReviewDeps {
  getUser: (authorization: string) => Promise<{ id: string | null; error?: unknown }>;
  reviewSubscriptionPayment: (params: {
    p_request_id: string;
    p_decision: "approved" | "rejected";
    p_note: string | null;
    p_period_days: number;
  }) => Promise<{ data: unknown; error?: { message?: string } | null }>;
}

const corsHeaders: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Content-Type": "application/json",
};

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: corsHeaders });
}

export async function handleSubscriptionReviewRequest(
  req: Request,
  deps: SubscriptionReviewDeps,
): Promise<Response> {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (req.method !== "POST") return json({ success: false, error: "Method not allowed" }, 405);

  const authorization = req.headers.get("Authorization") || "";
  if (!/^Bearer\s+\S+/i.test(authorization)) {
    return json({ success: false, error: "Authentication required" }, 401);
  }

  const { id: userId, error: authError } = await deps.getUser(authorization);
  if (authError || !userId) return json({ success: false, error: "Invalid session" }, 401);

  const body = await req.json().catch(() => null) as Record<string, unknown> | null;
  const requestId = typeof body?.request_id === "string" ? body.request_id.trim() : "";
  const decision = typeof body?.decision === "string" ? body.decision.trim().toLowerCase() : "";
  const note = typeof body?.review_note === "string" ? body.review_note.trim() : null;

  if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(requestId)) {
    return json({ success: false, error: "Invalid payment request id" }, 400);
  }
  if (decision !== "approved" && decision !== "rejected") {
    return json({ success: false, error: "Invalid review decision" }, 400);
  }
  if (note && note.length > 1000) {
    return json({ success: false, error: "Review note is too long" }, 400);
  }

  // This RPC performs the entire review in one Postgres transaction and verifies
  // the active admin against admin_users using auth.uid(). No service-role bypass.
  const { data, error } = await deps.reviewSubscriptionPayment({
    p_request_id: requestId,
    p_decision: decision,
    p_note: note || null,
    p_period_days: 30,
  });
  if (error) {
    const message = error.message || "Subscription review failed";
    const lower = message.toLowerCase();
    const status = lower.includes("not authorized") || lower.includes("admin privileges")
      ? 403
      : lower.includes("not found")
      ? 404
      : 409;
    return json({ success: false, error: message }, status);
  }

  return json({ success: true, result: data }, 200);
}

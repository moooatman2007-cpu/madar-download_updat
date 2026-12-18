// auth-send-email-hook — Supabase Auth "Send Email" HTTPS hook for MADAR.
// Email is sent first (replaces the built-in sender). For eligible, verified teachers a copy of the
// SAME Supabase token is mirrored to WhatsApp via WAHA. The token is never stored or logged.
import { createClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";
import {
  buildWhatsAppText, isLoginAction, maskPhoneLast4, planEmailJobs, rateLimited, verifyStandardWebhook,
} from "./logic.ts";
import { emailConfigured, readEmailEnv, sendEmails } from "./email.ts";

const json = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json", "Cache-Control": "no-store" } });
const hookError = (status: number, message: string) => json(status, { error: { http_code: status, message } });

type Wa = { ok: boolean; reason: string };

async function sendWhatsApp(phone: string, code: string, timeoutMs: number): Promise<Wa> {
  const base = (Deno.env.get("WAHA_BASE_URL") ?? "").replace(/\/+$/, "");
  const key = Deno.env.get("WAHA_API_KEY") ?? "";
  const session = Deno.env.get("WAHA_OTP_SESSION") ?? "";
  if (!base || !key || !session) return { ok: false, reason: "WAHA_NOT_CONFIGURED" };
  const headers = { "X-Api-Key": key, "Content-Type": "application/json", Accept: "application/json" };
  const ctl = new AbortController();
  const timer = setTimeout(() => ctl.abort(), timeoutMs);
  try {
    const chk = await fetch(
      `${base}/api/contacts/check-exists?phone=${encodeURIComponent(phone)}&session=${encodeURIComponent(session)}`,
      { headers, signal: ctl.signal },
    );
    if (!chk.ok) return { ok: false, reason: `CHECK_HTTP_${chk.status}` };
    const c = await chk.json();
    const chatId = typeof c?.chatId === "string" ? c.chatId : typeof c?.id === "string" ? c.id : "";
    if (c?.numberExists !== true || !chatId) return { ok: false, reason: "NUMBER_NOT_ON_WHATSAPP" };
    const res = await fetch(`${base}/api/sendText`, {
      method: "POST", headers, signal: ctl.signal,
      body: JSON.stringify({ session, chatId, text: buildWhatsAppText(code) }),
    });
    return res.ok ? { ok: true, reason: "SENT" } : { ok: false, reason: `SEND_HTTP_${res.status}` };
  } catch (e) {
    return { ok: false, reason: (e as Error)?.name === "AbortError" ? "WAHA_TIMEOUT" : "WAHA_NETWORK" };
  } finally {
    clearTimeout(timer);
  }
}

Deno.serve(async (req: Request) => {
  if (req.method !== "POST") return hookError(405, "POST required");
  const raw = await req.text();
  const ok = await verifyStandardWebhook(
    raw,
    { id: req.headers.get("webhook-id"), timestamp: req.headers.get("webhook-timestamp"), signature: req.headers.get("webhook-signature") },
    Deno.env.get("SEND_EMAIL_HOOK_SECRET") ?? "", Date.now(),
  );
  if (!ok) return hookError(401, "invalid signature");

  const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
  const emailEnv = readEmailEnv();
  // Fail closed: never accept the hook while the email path is not fully configured/confirmed.
  if (!supabaseUrl || !serviceKey || !emailConfigured(emailEnv)) return hookError(500, "email transport not configured");

  let p: any;
  try { p = JSON.parse(raw); } catch { return hookError(400, "invalid json"); }
  const user = p?.user, ed = p?.email_data;
  const actionType: string = ed?.email_action_type ?? "";
  if (!user?.id || !user?.email || !actionType) return hookError(400, "invalid payload");

  const db = createClient(supabaseUrl, serviceKey, { auth: { autoRefreshToken: false, persistSession: false } });
  const webhookId = req.headers.get("webhook-id")!;

  const { data: prior } = await db.from("auth_whatsapp_otp_attempts").select("email_status").eq("webhook_id", webhookId).maybeSingle();
  if (prior?.email_status === "sent") return json(200, {}); // duplicate delivery of an already-handled event
  if (!prior) {
    await db.from("auth_whatsapp_otp_attempts").insert({ webhook_id: webhookId, user_id: user.id, email_action_type: actionType });
  }
  const log = (patch: Record<string, unknown>) =>
    db.from("auth_whatsapp_otp_attempts").update({ ...patch, updated_at: new Date().toISOString() }).eq("webhook_id", webhookId);

  // ---- WhatsApp eligibility (never throws; any doubt => not eligible) ----
  let phone: string | null = null;
  let waState: "disabled" | "not_eligible" | "rate_limited" | "eligible" = "disabled";
  let waReason = "FLAG_OFF";
  try {
    const flagOn = Deno.env.get("WHATSAPP_OTP_ENABLED") === "true";
    const allow = (Deno.env.get("WHATSAPP_OTP_ALLOWLIST") ?? "").split(",").map((s) => s.trim()).filter(Boolean);
    if (flagOn) {
      if (!isLoginAction(actionType)) { waState = "not_eligible"; waReason = "ACTION_NOT_LOGIN"; }
      else if (!ed?.token) { waState = "not_eligible"; waReason = "NO_TOKEN"; }
      else if (allow.length > 0 && !allow.includes(user.id)) { waState = "not_eligible"; waReason = "NOT_IN_ALLOWLIST"; }
      else {
        const { data: t, error } = await db.rpc("madar_resolve_whatsapp_otp_target", { p_user_id: user.id });
        const row = Array.isArray(t) ? t[0] : t;
        if (error || !row?.eligible || !row?.phone_e164) { waState = "not_eligible"; waReason = error ? "RESOLVE_ERROR" : (row?.reason ?? "UNKNOWN"); }
        else {
          const now = Date.now();
          const since = (ms: number) => new Date(now - ms).toISOString();
          const count = async (ms: number) =>
            (await db.from("auth_whatsapp_otp_attempts").select("id", { count: "exact", head: true })
              .eq("user_id", user.id).in("whatsapp_status", ["sent", "failed"]).gt("created_at", since(ms))).count ?? 0;
          if (rateLimited(await count(10 * 60_000), await count(60 * 60_000))) { waState = "rate_limited"; waReason = "RATE_LIMITED"; }
          else { waState = "eligible"; waReason = "OK"; phone = row.phone_e164; }
        }
      }
    }
  } catch { waState = "not_eligible"; waReason = "RESOLVE_EXCEPTION"; }

  const waTimeout = Number(Deno.env.get("WAHA_TIMEOUT_MS") ?? "4000");
  const runWa = async () => {
    const r = await sendWhatsApp(phone!, String(ed.token), waTimeout);
    await log({ whatsapp_status: r.ok ? "sent" : "failed", whatsapp_reason: r.reason, phone_last4: maskPhoneLast4(phone) });
    return r;
  };

  // ---- Email first ----
  const jobs = planEmailJobs({
    actionType, email: user.email, newEmail: user.new_email,
    token: ed.token, tokenHash: ed.token_hash, tokenNew: ed.token_new, tokenHashNew: ed.token_hash_new,
  });
  let emailOk = true;
  try {
    await sendEmails(emailEnv, jobs, ed.site_url ?? "", ed.redirect_to ?? "", supabaseUrl);
  } catch (e) {
    emailOk = false;
    console.error("email send failed:", (e as Error)?.message === "EMAIL_TIMEOUT" ? "timeout" : "smtp_error");
  }

  if (emailOk) {
    await log({ email_status: "sent", ...(waState === "eligible" ? {} : { whatsapp_status: waState, whatsapp_reason: waReason }) });
    if (waState === "eligible") {
      const p2 = runWa().catch(() => {});
      const rt = (globalThis as any).EdgeRuntime;
      if (rt?.waitUntil) rt.waitUntil(p2); else await p2;
    }
    return json(200, {});
  }

  // Email failed: an eligible teacher may still receive the code through WhatsApp.
  await log({ email_status: "failed" });
  if (waState === "eligible") {
    const r = await runWa().catch(() => ({ ok: false, reason: "WAHA_EXCEPTION" }));
    if (r.ok) return json(200, {});
  } else {
    await log({ whatsapp_status: waState, whatsapp_reason: waReason });
  }
  return hookError(500, "could not deliver authentication message");
});

// Pure helpers for the MADAR Send Email Hook. No I/O, no secrets, fully unit-testable.

export function decodeHookSecret(secret: string): Uint8Array {
  const raw = secret.trim().replace(/^v1,/, "").replace(/^whsec_/, "");
  const bin = atob(raw);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

function b64(bytes: ArrayBuffer): string {
  let s = "";
  for (const b of new Uint8Array(bytes)) s += String.fromCharCode(b);
  return btoa(s);
}

function safeEqual(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

/** Standard Webhooks verification (id.timestamp.body, HMAC-SHA256, v1 signatures). */
export async function verifyStandardWebhook(
  rawBody: string,
  h: { id: string | null; timestamp: string | null; signature: string | null },
  secret: string,
  nowMs: number,
  toleranceSec = 300,
): Promise<boolean> {
  if (!h.id || !h.timestamp || !h.signature || !secret) return false;
  const ts = Number(h.timestamp);
  if (!Number.isFinite(ts)) return false;
  if (Math.abs(nowMs / 1000 - ts) > toleranceSec) return false;
  let keyBytes: Uint8Array;
  try {
    keyBytes = decodeHookSecret(secret);
  } catch {
    return false;
  }
  const key = await crypto.subtle.importKey(
    "raw",
    keyBytes,
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const mac = await crypto.subtle.sign(
    "HMAC",
    key,
    new TextEncoder().encode(`${h.id}.${h.timestamp}.${rawBody}`),
  );
  const expected = b64(mac);
  for (const part of h.signature.split(" ")) {
    const [version, sig] = part.split(",");
    if (version === "v1" && sig && safeEqual(sig, expected)) return true;
  }
  return false;
}

/** Only genuine sign-in emails may be mirrored to WhatsApp. */
export const WHATSAPP_ELIGIBLE_ACTIONS = new Set(["magiclink", "email"]);
export function isLoginAction(actionType: string | undefined | null): boolean {
  return !!actionType && WHATSAPP_ELIGIBLE_ACTIONS.has(actionType);
}

export function maskPhoneLast4(p: string | null | undefined): string | null {
  const d = (p ?? "").replace(/\D/g, "");
  return d.length >= 4 ? d.slice(-4) : null;
}

export function buildWhatsAppText(code: string): string {
  return `كود تسجيل الدخول إلى مدار: ${code}\nلا تشاركه مع أي شخص.`;
}

export function rateLimited(
  last10min: number,
  lastHour: number,
  max10 = 3,
  maxHour = 8,
): boolean {
  return last10min >= max10 || lastHour >= maxHour;
}

export type EmailJob = { to: string; token: string; tokenHash: string; type: string };

/** Token mapping for email_change per current Supabase docs (names are reversed on purpose). */
export function planEmailJobs(p: {
  actionType: string;
  email: string;
  newEmail?: string | null;
  token?: string;
  tokenHash?: string;
  tokenNew?: string;
  tokenHashNew?: string;
}): EmailJob[] {
  if (p.actionType === "email_change") {
    const to2 = p.newEmail || p.email;
    if (p.tokenHash && p.tokenHashNew) {
      return [
        { to: p.email, token: p.token ?? "", tokenHash: p.tokenHashNew, type: p.actionType },
        { to: to2, token: p.tokenNew ?? "", tokenHash: p.tokenHash, type: p.actionType },
      ];
    }
    return [{
      to: to2,
      token: p.token || p.tokenNew || "",
      tokenHash: p.tokenHash || p.tokenHashNew || "",
      type: p.actionType,
    }];
  }
  return [{ to: p.email, token: p.token ?? "", tokenHash: p.tokenHash ?? "", type: p.actionType }];
}

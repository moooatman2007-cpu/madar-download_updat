import { SMTPClient } from "https://deno.land/x/denomailer@1.6.0/mod.ts";
import { buildSignupOtpEmail } from "./logic.ts";

type SmtpConfig = {
  host: string; port: number; user: string; pass: string; secure: boolean;
  fromEmail: string; fromName: string; timeoutMs: number;
};

export type EmailDeliveryResult = {
  ok: boolean;
  reason: "SENT" | "SMTP_NOT_CONFIGURED" | "SMTP_TIMEOUT" | "SMTP_SEND_FAILED";
  elapsedMs: number;
};

function readSmtpConfig(): SmtpConfig | null {
  const get = (name: string) => Deno.env.get(name)?.trim() ?? "";
  const host = get("SMTP_HOST");
  const user = get("SMTP_USER");
  const pass = Deno.env.get("SMTP_PASS") ?? "";
  const fromEmail = get("SMTP_FROM_EMAIL");
  const port = Number(get("SMTP_PORT") || "465");
  if (!host || !user || !pass || !fromEmail || !Number.isInteger(port) || port < 1 || port > 65535) {
    return null;
  }
  const timeout = Number(get("SMTP_TIMEOUT_MS") || get("EMAIL_TIMEOUT_MS") || "7000");
  return {
    host, port, user, pass,
    secure: get("SMTP_SECURE") !== "false",
    fromEmail,
    fromName: get("SMTP_FROM_NAME"),
    timeoutMs: Number.isFinite(timeout) ? Math.max(1500, Math.min(timeout, 15000)) : 7000,
  };
}

export function isSmtpConfigured(): boolean {
  return readSmtpConfig() !== null;
}

/** Sends the already-generated Supabase OTP. Never creates another token. */
export async function sendSignupOtpEmail(
  to: string, code: string, fullName: string,
): Promise<EmailDeliveryResult> {
  const startedAt = Date.now();
  const config = readSmtpConfig();
  if (!config) return { ok: false, reason: "SMTP_NOT_CONFIGURED", elapsedMs: Date.now() - startedAt };

  const client = new SMTPClient({
    connection: {
      hostname: config.host,
      port: config.port,
      tls: config.secure,
      auth: { username: config.user, password: config.pass },
    },
  });

  let timeoutId: ReturnType<typeof setTimeout> | undefined;
  try {
    const message = buildSignupOtpEmail(code, fullName);
    const sendPromise = client.send({
      from: config.fromName ? `${config.fromName} <${config.fromEmail}>` : config.fromEmail,
      to,
      subject: message.subject,
      content: "auto",
      html: message.html,
    });
    const timeoutPromise = new Promise<never>((_, reject) => {
      timeoutId = setTimeout(() => reject(new Error("SMTP_TIMEOUT")), config.timeoutMs);
    });
    await Promise.race([sendPromise, timeoutPromise]);
    return { ok: true, reason: "SENT", elapsedMs: Date.now() - startedAt };
  } catch (error) {
    return {
      ok: false,
      reason: error instanceof Error && error.message === "SMTP_TIMEOUT" ? "SMTP_TIMEOUT" : "SMTP_SEND_FAILED",
      elapsedMs: Date.now() - startedAt,
    };
  } finally {
    if (timeoutId !== undefined) clearTimeout(timeoutId);
    try { await client.close(); } catch { /* best effort */ }
  }
}

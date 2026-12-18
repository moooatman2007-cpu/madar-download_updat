// Email transport for the hook. The hook REPLACES Supabase's built-in sender, so this must
// reproduce the project's real provider and templates. Neither could be read with the
// available tools, so sending is fail-closed until EMAIL_TEMPLATES_CONFIRMED=true.
import { SMTPClient } from "https://deno.land/x/denomailer@1.6.0/mod.ts";
import type { EmailJob } from "./logic.ts";

export type EmailEnv = {
  host: string; port: number; user: string; pass: string; secure: boolean;
  fromEmail: string; fromName: string; templatesConfirmed: boolean; timeoutMs: number;
};

export function readEmailEnv(): EmailEnv {
  const g = (k: string) => Deno.env.get(k) ?? "";
  return {
    host: g("SMTP_HOST"), port: Number(g("SMTP_PORT") || "465"),
    user: g("SMTP_USER"), pass: g("SMTP_PASS"),
    secure: (g("SMTP_SECURE") || "true") !== "false",
    fromEmail: g("SMTP_FROM_EMAIL"), fromName: g("SMTP_FROM_NAME"),
    templatesConfirmed: g("EMAIL_TEMPLATES_CONFIRMED") === "true",
    timeoutMs: Number(g("EMAIL_TIMEOUT_MS") || "4000"),
  };
}

export function emailConfigured(e: EmailEnv): boolean {
  return !!(e.host && e.user && e.pass && e.fromEmail && e.templatesConfirmed);
}

// PLACEHOLDER TEMPLATES: replace with the exact subjects/bodies from Dashboard > Auth > Email
// Templates BEFORE setting EMAIL_TEMPLATES_CONFIRMED=true. Kept intentionally generic.
const SUBJECTS: Record<string, string> = {
  signup: "تأكيد حسابك", magiclink: "رمز تسجيل الدخول", email: "رمز تسجيل الدخول",
  recovery: "استعادة كلمة المرور", invite: "دعوة", email_change: "تأكيد تغيير البريد",
  reauthentication: "رمز التأكيد",
};

export function renderEmail(job: EmailJob, siteUrl: string, redirectTo: string, apiUrl: string) {
  const link = `${apiUrl}/auth/v1/verify?token=${encodeURIComponent(job.tokenHash)}&type=${encodeURIComponent(job.type)}&redirect_to=${encodeURIComponent(redirectTo || siteUrl)}`;
  const subject = SUBJECTS[job.type] ?? "إشعار من الحساب";
  const hasToken = !!job.token;
  const html = `<div dir="rtl"><h2>${subject}</h2>${hasToken ? `<p>الرمز: <b>${job.token}</b></p>` : ""}${job.tokenHash ? `<p><a href="${link}">اضغط هنا للمتابعة</a></p>` : ""}</div>`;
  return { subject, html };
}

export async function sendEmails(
  env: EmailEnv, jobs: EmailJob[], siteUrl: string, redirectTo: string, apiUrl: string,
): Promise<void> {
  const client = new SMTPClient({
    connection: { hostname: env.host, port: env.port, tls: env.secure, auth: { username: env.user, password: env.pass } },
  });
  const work = (async () => {
    try {
      for (const job of jobs) {
        const { subject, html } = renderEmail(job, siteUrl, redirectTo, apiUrl);
        await client.send({
          from: env.fromName ? `${env.fromName} <${env.fromEmail}>` : env.fromEmail,
          to: job.to, subject, content: "auto", html,
        });
      }
    } finally {
      try { await client.close(); } catch { /* ignore */ }
    }
  })();
  let timer: number | undefined;
  const timeout = new Promise<never>((_, rej) => { timer = setTimeout(() => rej(new Error("EMAIL_TIMEOUT")), env.timeoutMs); });
  try { await Promise.race([work, timeout]); } finally { clearTimeout(timer); }
}

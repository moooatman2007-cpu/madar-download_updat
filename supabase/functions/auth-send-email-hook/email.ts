// Email transport for the hook. The hook REPLACES Supabase's built-in sender, so this must
// reproduce the project's real provider and templates. Neither could be read with the
// available tools, so sending is fail-closed until EMAIL_TEMPLATES_CONFIRMED=true.
import { SMTPClient } from "https://deno.land/x/denomailer@1.6.0/mod.ts";
import { renderAuthEmail, type EmailJob } from "./logic.ts";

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

export function renderEmail(job: EmailJob, siteUrl: string, redirectTo: string, apiUrl: string) {
  return renderAuthEmail(job, siteUrl, redirectTo, apiUrl);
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
  let timer: ReturnType<typeof setTimeout> | undefined;
  const timeout = new Promise<never>((_, rej) => { timer = setTimeout(() => rej(new Error("EMAIL_TIMEOUT")), env.timeoutMs); });
  try { await Promise.race([work, timeout]); } finally { clearTimeout(timer); }
}

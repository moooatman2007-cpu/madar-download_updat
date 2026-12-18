import { buildWhatsAppText, renderAuthEmail, type EmailJob } from "./logic.ts";

const testJob = (type: string, token = "01234567"): EmailJob => ({
  to: "teacher@example.com",
  token,
  tokenHash: "safe-token-hash",
  type,
});

Deno.test("signup, recovery and invitation emails have distinct branded Arabic templates", () => {
  const cases = [
    { type: "signup", subject: "رمز تأكيد حسابك في مدار", text: "تأكيد الحساب" },
    { type: "recovery", subject: "رمز استعادة كلمة المرور | مدار", text: "نسيت كلمة المرور" },
    { type: "invite", subject: "دعوتك للانضمام إلى مدار", text: "رمز الدعوة" },
  ];
  for (const item of cases) {
    const result = renderAuthEmail(testJob(item.type), "", "midar://auth/callback", "https://example.supabase.co");
    if (result.subject !== item.subject) throw new Error("unexpected subject for " + item.type);
    if (!result.html.includes("01234567")) throw new Error("OTP missing for " + item.type);
    if (!result.html.includes(item.text)) throw new Error("purpose-specific copy missing for " + item.type);
    if (!result.html.includes('dir="rtl"') || !result.html.includes("#0f2347") || !result.html.includes("#a97b1e")) {
      throw new Error("brand or RTL layout missing for " + item.type);
    }
    if (!result.html.includes('dir="ltr"')) throw new Error("OTP direction is not left-to-right");
  }
});

Deno.test("recovery and invitation messages include a valid verification link", () => {
  for (const type of ["recovery", "invite"]) {
    const result = renderAuthEmail(testJob(type), "", "midar://auth/callback?source=mail", "https://example.supabase.co");
    if (!result.html.includes("https://example.supabase.co/auth/v1/verify")) throw new Error("verification link missing");
    if (!result.html.includes("redirect_to=midar%3A%2F%2Fauth%2Fcallback")) throw new Error("redirect URL was not encoded");
  }
});

Deno.test("email template escapes OTP content and never injects raw HTML", () => {
  const result = renderAuthEmail(testJob("recovery", '<img src=x onerror="alert(1)">'), "", "", "https://example.supabase.co");
  if (result.html.includes('<img src=x')) throw new Error("unescaped email content");
  if (!result.html.includes("&lt;img")) throw new Error("escaped content not rendered");
});

Deno.test("WhatsApp login message uses a branded clear layout", () => {
  const message = buildWhatsAppText("01234567");
  if (!message.includes("*مدار | MADAR*") || !message.includes("*01234567*")) {
    throw new Error("WhatsApp message branding or OTP missing");
  }
  if (!message.includes("لا تشارك هذا الرمز")) throw new Error("security warning missing");
});

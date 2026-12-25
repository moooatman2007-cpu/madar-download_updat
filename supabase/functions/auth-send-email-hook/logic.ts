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
  // Copy into a concrete ArrayBuffer. Newer TypeScript DOM declarations
  // distinguish Uint8Array<ArrayBufferLike> from the BufferSource ArrayBuffer type.
  const keyMaterial = new ArrayBuffer(keyBytes.byteLength);
  new Uint8Array(keyMaterial).set(keyBytes);
  const key = await crypto.subtle.importKey(
    "raw",
    keyMaterial,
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
  return [
    "*مدار | MADAR*",
    "*رمز تسجيل الدخول*",
    "",
    "رمز التحقق الخاص بك:",
    "*" + code + "*",
    "",
    "أدخل الرمز في تطبيق مدار لإكمال تسجيل الدخول.",
    "تنبيه أمني: لا تشارك هذا الرمز مع أي شخص.",
  ].join("\n");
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


type AuthEmailCopy = {
  subject: string;
  eyebrow: string;
  title: string;
  intro: string;
  codeLabel: string;
  instruction: string;
  button: string;
  security: string;
};

const AUTH_EMAIL_COPY: Record<string, AuthEmailCopy> = {
  signup: {
    subject: "رمز تأكيد حسابك في مدار",
    eyebrow: "تأكيد الحساب",
    title: "أهلًا بك في مدار",
    intro: "يسعدنا انضمامك. استخدم رمز التحقق التالي لتأكيد بريدك الإلكتروني وإكمال إنشاء حسابك.",
    codeLabel: "رمز تأكيد الحساب",
    instruction: "ارجع إلى تطبيق مدار وأدخل الرمز في شاشة تأكيد الحساب.",
    button: "فتح مدار وتأكيد الحساب",
    security: "إذا لم تطلب إنشاء هذا الحساب، يمكنك تجاهل الرسالة. لا تشارك رمز التحقق مع أي شخص.",
  },
  recovery: {
    subject: "رمز استعادة كلمة المرور | مدار",
    eyebrow: "حماية الحساب",
    title: "استعادة كلمة المرور",
    intro: "تلقينا طلبًا لإعادة تعيين كلمة المرور. استخدم الرمز التالي للتحقق من هويتك ومتابعة الاستعادة.",
    codeLabel: "رمز استعادة كلمة المرور",
    instruction: "أدخل الرمز في شاشة «نسيت كلمة المرور» داخل تطبيق مدار، ثم اختر كلمة مرور جديدة.",
    button: "متابعة استعادة كلمة المرور",
    security: "إذا لم تطلب استعادة كلمة المرور، تجاهل الرسالة. لن تتغير كلمة مرورك دون إكمال خطوات الاستعادة.",
  },
  invite: {
    subject: "دعوتك للانضمام إلى مدار",
    eyebrow: "دعوة جديدة",
    title: "لديك دعوة للانضمام",
    intro: "تمت دعوتك للانضمام إلى مدار. استخدم رمز الدعوة التالي لإكمال الانضمام إلى حسابك.",
    codeLabel: "رمز الدعوة",
    instruction: "أدخل الرمز في شاشة قبول الدعوة داخل التطبيق، أو افتح الدعوة من الزر أدناه.",
    button: "فتح الدعوة في مدار",
    security: "إذا لم تكن تتوقع هذه الدعوة، يمكنك تجاهل الرسالة بأمان. لا تشارك الرمز مع أي شخص.",
  },
  magiclink: {
    subject: "رمز تسجيل الدخول إلى مدار",
    eyebrow: "تسجيل الدخول",
    title: "مرحبًا بعودتك",
    intro: "استخدم رمز التحقق التالي لتسجيل الدخول بأمان إلى حسابك في مدار.",
    codeLabel: "رمز تسجيل الدخول",
    instruction: "أدخل الرمز في شاشة تسجيل الدخول داخل تطبيق مدار.",
    button: "فتح مدار وتسجيل الدخول",
    security: "إذا لم تطلب تسجيل الدخول، تجاهل الرسالة ولا تشارك الرمز مع أي شخص.",
  },
  email: {
    subject: "رمز تسجيل الدخول إلى مدار",
    eyebrow: "تسجيل الدخول",
    title: "مرحبًا بعودتك",
    intro: "استخدم رمز التحقق التالي لتسجيل الدخول بأمان إلى حسابك في مدار.",
    codeLabel: "رمز تسجيل الدخول",
    instruction: "أدخل الرمز في شاشة تسجيل الدخول داخل تطبيق مدار.",
    button: "فتح مدار وتسجيل الدخول",
    security: "إذا لم تطلب تسجيل الدخول، تجاهل الرسالة ولا تشارك الرمز مع أي شخص.",
  },
  email_change: {
    subject: "تأكيد تغيير البريد الإلكتروني | مدار",
    eyebrow: "تحديث بيانات الحساب",
    title: "تأكيد البريد الإلكتروني الجديد",
    intro: "استخدم رمز التحقق التالي لتأكيد تغيير البريد الإلكتروني المرتبط بحسابك.",
    codeLabel: "رمز تأكيد التغيير",
    instruction: "أدخل الرمز في شاشة تأكيد البريد الإلكتروني داخل تطبيق مدار.",
    button: "متابعة تأكيد البريد",
    security: "إذا لم تطلب تغيير البريد الإلكتروني، تجاهل الرسالة ولا تشارك الرمز مع أي شخص.",
  },
  reauthentication: {
    subject: "رمز تأكيد أمان حسابك | مدار",
    eyebrow: "التحقق الأمني",
    title: "تأكيد هويتك",
    intro: "لإكمال العملية المطلوبة، أدخل رمز التحقق التالي لتأكيد هويتك.",
    codeLabel: "رمز التحقق",
    instruction: "ارجع إلى تطبيق مدار وأدخل الرمز في شاشة التحقق.",
    button: "العودة إلى مدار",
    security: "لا تشارك الرمز مع أي شخص. إذا لم تطلب هذه العملية، يمكنك تجاهل الرسالة.",
  },
};

function escapeEmailHtml(value: string): string {
  const entities: Record<string, string> = {
    "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;",
  };
  return value.replace(/[&<>"']/g, (char) => entities[char] ?? char);
}

function buildVerificationUrl(
  job: EmailJob,
  siteUrl: string,
  redirectTo: string,
  apiUrl: string,
): string | null {
  if (!job.tokenHash) return null;
  try {
    const link = new URL("/auth/v1/verify", apiUrl);
    link.searchParams.set("token", job.tokenHash);
    link.searchParams.set("type", job.type);
    const destination = redirectTo.trim() || siteUrl.trim();
    if (destination) link.searchParams.set("redirect_to", destination);
    return link.toString();
  } catch {
    return null;
  }
}

/** Responsive, table-based Arabic RTL templates for Supabase Auth email actions. */
export function renderAuthEmail(
  job: EmailJob,
  siteUrl: string,
  redirectTo: string,
  apiUrl: string,
): { subject: string; html: string } {
  const copy = AUTH_EMAIL_COPY[job.type] ?? {
    subject: "رسالة أمان من مدار",
    eyebrow: "تنبيه أمني",
    title: "رسالة من مدار",
    intro: "توجد عملية مرتبطة بحسابك. استخدم البيانات التالية لإكمالها بأمان.",
    codeLabel: "رمز التحقق",
    instruction: "أدخل الرمز في تطبيق مدار لإكمال العملية.",
    button: "فتح مدار",
    security: "لا تشارك رمز التحقق مع أي شخص.",
  };
  const codeHtml = job.token
    ? [
      '<tr><td align="center" style="padding:8px 26px 4px">',
      '<div style="font-size:13px;line-height:1.8;color:#687386;margin-bottom:10px">',
      escapeEmailHtml(copy.codeLabel),
      "</div>",
      '<div dir="ltr" style="display:inline-block;min-width:230px;box-sizing:border-box;padding:17px 22px;background:#faf7f0;border:1px solid #e7d7b3;border-radius:14px;color:#0f2347;font-family:Arial,Tahoma,sans-serif;font-size:34px;font-weight:700;letter-spacing:8px;line-height:1.4;text-align:center;direction:ltr">',
      escapeEmailHtml(job.token),
      "</div></td></tr>",
    ].join("")
    : "";
  const verificationUrl = buildVerificationUrl(job, siteUrl, redirectTo, apiUrl);
  const buttonHtml = verificationUrl
    ? [
      '<tr><td align="center" style="padding:22px 26px 8px">',
      '<table role="presentation" cellpadding="0" cellspacing="0" border="0"><tr>',
      '<td align="center" bgcolor="#a97b1e" style="border-radius:10px">',
      '<a href="', escapeEmailHtml(verificationUrl),
      '" style="display:inline-block;padding:14px 26px;color:#0f2347;font-family:Arial,Tahoma,sans-serif;font-size:14px;font-weight:700;line-height:1.4;text-decoration:none">',
      escapeEmailHtml(copy.button),
      "</a></td></tr></table></td></tr>",
    ].join("")
    : "";
  const html = [
    '<!doctype html><html lang="ar" dir="rtl"><head>',
    '<meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">',
    '<meta http-equiv="X-UA-Compatible" content="IE=edge"><meta name="color-scheme" content="light">',
    "<title>", escapeEmailHtml(copy.subject), "</title></head>",
    '<body style="margin:0;padding:0;background:#f4f2ec;color:#17243b;font-family:Arial,Tahoma,sans-serif;direction:rtl;text-align:right">',
    '<div style="display:none;max-height:0;overflow:hidden;opacity:0;color:transparent">',
    escapeEmailHtml(copy.intro),
    "</div>",
    '<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" bgcolor="#f4f2ec" style="width:100%;background:#f4f2ec">',
    '<tr><td align="center" style="padding:28px 12px">',
    '<table role="presentation" width="600" cellpadding="0" cellspacing="0" border="0" bgcolor="#ffffff" style="width:100%;max-width:600px;background:#ffffff;border:1px solid #e8e5dc;border-radius:18px;overflow:hidden">',
    '<tr><td bgcolor="#0f2347" style="padding:24px 28px;background:#0f2347">',
    '<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0"><tr>',
    '<td align="right" valign="middle">',
    '<span style="display:inline-block;width:38px;height:38px;margin-left:10px;border-radius:12px;background:#a97b1e;color:#ffffff;font-size:21px;font-weight:700;line-height:38px;text-align:center;vertical-align:middle">م</span>',
    '<span style="display:inline-block;color:#ffffff;font-size:23px;font-weight:700;line-height:1.4;vertical-align:middle">مدار</span>',
    '<div style="padding-top:7px;color:#d9dfeb;font-size:11px;letter-spacing:2px;direction:ltr;text-align:right">MADAR · EDUCATION</div>',
    '</td><td align="left" valign="middle" style="color:#d8bd82;font-size:11px;font-weight:700">رسالة رسمية</td>',
    "</tr></table></td></tr>",
    '<tr><td style="height:4px;background:#a97b1e;font-size:0;line-height:0">&nbsp;</td></tr>',
    '<tr><td style="padding:32px 30px 12px;text-align:right">',
    '<div style="display:inline-block;padding:6px 11px;border:1px solid #eadfc8;border-radius:20px;background:#faf7f0;color:#8a651c;font-size:12px;font-weight:700">',
    escapeEmailHtml(copy.eyebrow),
    "</div>",
    '<h1 style="margin:18px 0 10px;color:#0f2347;font-size:25px;line-height:1.55;font-weight:700">',
    escapeEmailHtml(copy.title),
    "</h1>",
    '<p style="margin:0;color:#5f6877;font-size:15px;line-height:2">',
    escapeEmailHtml(copy.intro),
    "</p></td></tr>",
    codeHtml,
    '<tr><td style="padding:18px 30px 2px;text-align:center">',
    '<p style="margin:0;color:#5f6877;font-size:14px;line-height:2">',
    escapeEmailHtml(copy.instruction),
    "</p></td></tr>",
    buttonHtml,
    '<tr><td style="padding:24px 30px 28px">',
    '<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" bgcolor="#f8f8f6" style="background:#f8f8f6;border-right:3px solid #a97b1e;border-radius:8px">',
    '<tr><td style="padding:13px 15px;color:#687386;font-size:12px;line-height:1.9">',
    escapeEmailHtml(copy.security),
    "</td></tr></table></td></tr>",
    '<tr><td bgcolor="#0f2347" style="padding:17px 24px;background:#0f2347;text-align:center">',
    '<div style="color:#ffffff;font-size:12px;font-weight:700">مدار | MADAR</div>',
    '<div style="padding-top:5px;color:#c5ccda;font-size:11px;line-height:1.7">هذه رسالة آلية لمساعدتك في الوصول الآمن إلى حسابك.</div>',
    "</td></tr></table></td></tr></table></body></html>",
  ].join("");
  return { subject: copy.subject, html };
}

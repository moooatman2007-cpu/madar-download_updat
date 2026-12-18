export function isEightDigitOtp(value: unknown): value is string {
  return typeof value === "string" && /^\d{8}$/.test(value);
}

function escapeHtml(value: string): string {
  const replacements: Record<string, string> = {
    "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;",
  };
  return value.replace(/[&<>"']/g, (char) => replacements[char] ?? char);
}

export function buildWhatsAppOtpText(code: string): string {
  if (!isEightDigitOtp(code)) throw new Error("INVALID_OTP");
  return [
    "*مدار | MADAR*",
    "*تأكيد الحساب*",
    "",
    "مرحبًا بك في مدار.",
    "رمز التحقق الخاص بك:",
    "*" + code + "*",
    "",
    "أدخل الرمز في التطبيق لإكمال إنشاء حسابك.",
    "تنبيه أمني: لا تشارك هذا الرمز مع أي شخص.",
  ].join("\n");
}

export function buildSignupOtpEmail(code: string, fullName: string): { subject: string; html: string } {
  if (!isEightDigitOtp(code)) throw new Error("INVALID_OTP");
  const name = escapeHtml(fullName.trim().slice(0, 120) || "مرحبًا بك");
  const subject = "رمز تأكيد حسابك في مدار";
  const html = [
    '<!doctype html><html lang="ar" dir="rtl"><head>',
    '<meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">',
    '<meta http-equiv="X-UA-Compatible" content="IE=edge"><meta name="color-scheme" content="light">',
    "<title>", subject, "</title></head>",
    '<body style="margin:0;padding:0;background:#f4f2ec;color:#17243b;font-family:Arial,Tahoma,sans-serif;direction:rtl;text-align:right">',
    '<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" bgcolor="#f4f2ec" style="width:100%;background:#f4f2ec">',
    '<tr><td align="center" style="padding:28px 12px">',
    '<table role="presentation" width="600" cellpadding="0" cellspacing="0" border="0" bgcolor="#ffffff" style="width:100%;max-width:600px;background:#ffffff;border:1px solid #e8e5dc;border-radius:18px;overflow:hidden">',
    '<tr><td bgcolor="#0f2347" style="padding:24px 28px;background:#0f2347">',
    '<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0"><tr><td align="right">',
    '<span style="display:inline-block;width:38px;height:38px;margin-left:10px;border-radius:12px;background:#a97b1e;color:#ffffff;font-size:21px;font-weight:700;line-height:38px;text-align:center;vertical-align:middle">م</span>',
    '<span style="display:inline-block;color:#ffffff;font-size:23px;font-weight:700;line-height:1.4;vertical-align:middle">مدار</span>',
    '<div style="padding-top:7px;color:#d9dfeb;font-size:11px;letter-spacing:2px;direction:ltr;text-align:right">MADAR · EDUCATION</div>',
    '</td><td align="left" valign="middle" style="color:#d8bd82;font-size:11px;font-weight:700">تأكيد الحساب</td></tr></table></td></tr>',
    '<tr><td style="height:4px;background:#a97b1e;font-size:0;line-height:0">&nbsp;</td></tr>',
    '<tr><td style="padding:32px 30px 12px;text-align:right">',
    '<div style="display:inline-block;padding:6px 11px;border:1px solid #eadfc8;border-radius:20px;background:#faf7f0;color:#8a651c;font-size:12px;font-weight:700">مرحبًا بك</div>',
    '<h1 style="margin:18px 0 10px;color:#0f2347;font-size:25px;line-height:1.55;font-weight:700">أهلًا بك في مدار</h1>',
    '<p style="margin:0;color:#5f6877;font-size:15px;line-height:2">', name,
    '، يسعدنا انضمامك. استخدم رمز التحقق التالي لتأكيد بريدك الإلكتروني وإكمال إنشاء حسابك.</p></td></tr>',
    '<tr><td align="center" style="padding:8px 26px 4px">',
    '<div style="font-size:13px;line-height:1.8;color:#687386;margin-bottom:10px">رمز تأكيد الحساب</div>',
    '<div dir="ltr" style="display:inline-block;min-width:230px;box-sizing:border-box;padding:17px 22px;background:#faf7f0;border:1px solid #e7d7b3;border-radius:14px;color:#0f2347;font-family:Arial,Tahoma,sans-serif;font-size:34px;font-weight:700;letter-spacing:8px;line-height:1.4;text-align:center;direction:ltr">',
    code, "</div></td></tr>",
    '<tr><td style="padding:18px 30px 24px;text-align:center">',
    '<p style="margin:0;color:#5f6877;font-size:14px;line-height:2">ارجع إلى تطبيق مدار وأدخل الرمز في شاشة تأكيد الحساب.</p></td></tr>',
    '<tr><td style="padding:0 30px 28px">',
    '<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" bgcolor="#f8f8f6" style="background:#f8f8f6;border-right:3px solid #a97b1e;border-radius:8px">',
    '<tr><td style="padding:13px 15px;color:#687386;font-size:12px;line-height:1.9">إذا لم تطلب إنشاء هذا الحساب، يمكنك تجاهل الرسالة. لا تشارك رمز التحقق مع أي شخص.</td></tr></table></td></tr>',
    '<tr><td bgcolor="#0f2347" style="padding:17px 24px;background:#0f2347;text-align:center">',
    '<div style="color:#ffffff;font-size:12px;font-weight:700">مدار | MADAR</div>',
    '<div style="padding-top:5px;color:#c5ccda;font-size:11px;line-height:1.7">هذه رسالة آلية لتأكيد حسابك بأمان.</div>',
    "</td></tr></table></td></tr></table></body></html>",
  ].join("");
  return { subject, html };
}

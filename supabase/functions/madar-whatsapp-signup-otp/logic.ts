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
  return `رمز تأكيد حسابك في مدار: ${code}\nلا تشارك هذا الرمز مع أي شخص.`;
}

export function buildSignupOtpEmail(code: string, fullName: string): { subject: string; html: string } {
  if (!isEightDigitOtp(code)) throw new Error("INVALID_OTP");
  const name = escapeHtml(fullName.trim().slice(0, 120) || "مرحبًا بك");
  const subject = "تأكيد البريد الإلكتروني | مدار";
  const html = `<!doctype html>
<html lang="ar" dir="rtl">
<head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>${subject}</title></head>
<body style="margin:0;padding:32px 12px;background:#f4f5f7;font-family:Arial,Tahoma,sans-serif;color:#17243b;direction:rtl;text-align:right">
<table role="presentation" cellpadding="0" cellspacing="0" width="100%" style="max-width:560px;margin:0 auto;background:#fff;border:1px solid #e5e7eb;border-radius:18px;overflow:hidden">
<tr><td style="padding:28px 24px 12px;text-align:center">
<div style="font-size:13px;font-weight:700;letter-spacing:2px;color:#a97b1e">MADAR · مدار</div>
<h1 style="margin:16px 0 8px;font-size:24px;line-height:1.5;color:#0f2347">تأكيد البريد الإلكتروني</h1>
<p style="margin:0;font-size:15px;line-height:1.9;color:#5b6472">${name}، استخدم رمز التحقق المكوّن من 8 أرقام التالي لتأكيد حسابك في تطبيق مدار.</p>
</td></tr>
<tr><td style="padding:20px 24px 24px;text-align:center">
<div style="display:inline-block;min-width:220px;padding:16px 24px;border:1px solid #dbe3ef;border-radius:14px;background:#f2f6fc;color:#0f2347;font-size:34px;font-weight:700;letter-spacing:10px;direction:ltr;text-align:center">${code}</div>
<p style="margin:18px 0 0;font-size:14px;line-height:1.9;color:#5b6472">ارجع إلى تطبيق مدار واكتب الرمز في شاشة تأكيد البريد. لن تحتاج إلى فتح رابط أو الضغط على زر داخل الرسالة.</p>
</td></tr>
<tr><td style="padding:16px 24px 24px;border-top:1px solid #e5e7eb">
<p style="margin:0;font-size:12px;line-height:1.8;color:#6b7280">إذا لم تطلب إنشاء هذا الحساب، يمكنك تجاهل الرسالة. لا تشارك رمز التحقق مع أي شخص.</p>
</td></tr></table></body></html>`;
  return { subject, html };
}

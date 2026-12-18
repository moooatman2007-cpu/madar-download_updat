import { buildSignupOtpEmail, buildWhatsAppOtpText, isEightDigitOtp } from "./logic.ts";

Deno.test("signup OTP accepts exactly eight numeric digits", () => {
  if (!isEightDigitOtp("01234567")) throw new Error("valid OTP rejected");
  for (const value of ["1234567", "123456789", "12ab5678", "", 12345678, null]) {
    if (isEightDigitOtp(value)) throw new Error("invalid OTP accepted");
  }
});

Deno.test("email and WhatsApp render the same supplied OTP with branded copy", () => {
  const code = "01234567";
  const email = buildSignupOtpEmail(code, "مدرس مدار");
  const whatsapp = buildWhatsAppOtpText(code);
  if (!email.html.includes(code) || !whatsapp.includes(code)) throw new Error("OTP mismatch");
  if (!email.html.includes("MADAR") || !email.html.includes("#0f2347") || !email.html.includes("#a97b1e")) {
    throw new Error("signup email branding missing");
  }
  if (!whatsapp.includes("*مدار | MADAR*") || !whatsapp.includes("*تأكيد الحساب*")) {
    throw new Error("WhatsApp signup branding missing");
  }
});

Deno.test("signup email safely escapes user-provided name", () => {
  const result = buildSignupOtpEmail("01234567", '<img src=x onerror="alert(1)">');
  if (result.html.includes('<img src=x') || !result.html.includes("&lt;img")) {
    throw new Error("email name was not escaped");
  }
});

Deno.test("delivery templates reject malformed OTPs", () => {
  let emailRejected = false;
  let whatsappRejected = false;
  try { buildSignupOtpEmail("1234567", "Teacher"); } catch { emailRejected = true; }
  try { buildWhatsAppOtpText("1234567"); } catch { whatsappRejected = true; }
  if (!emailRejected || !whatsappRejected) throw new Error("malformed OTP accepted");
});

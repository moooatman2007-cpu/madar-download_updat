// MADAR FAMILY — Signup and email authentication gateway.
// Public endpoint: server-owned app_metadata, OTP login, CORS for browser clients.
import { createClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";

type AccountType = "PARENT" | "STUDENT";
type Action = "RESEND_OTP" | "REQUEST_LOGIN_OTP";

interface SignupRequestBody {
  action?: Action;
  accountType?: AccountType;
  email?: string;
  password?: string;
  fullName?: string;
  phone?: string;
  studentInviteCode?: string;
}

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Max-Age": "86400",
  "Vary": "Origin",
};

function jsonResponse(status: number, body: Record<string, unknown>) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      ...corsHeaders,
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
    },
  });
}

function optionsResponse() {
  return new Response(null, { status: 204, headers: corsHeaders });
}

async function sha256Hex(rawCode: string): Promise<string | null> {
  const clean = rawCode.replace(/[^A-Za-z0-9]/g, "").toUpperCase();
  if (clean.length < 8) return null;
  const digest = await crypto.subtle.digest(
    "SHA-256",
    new TextEncoder().encode(clean),
  );
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

// Best-effort per-isolate protection. Database-backed invitation throttling
// remains authoritative for code redemption.
const signupAttempts = new Map<string, { count: number; resetAt: number }>();

function checkSignupRateLimit(key: string): boolean {
  const now = Date.now();
  const entry = signupAttempts.get(key);
  if (!entry || entry.resetAt <= now) {
    signupAttempts.set(key, { count: 1, resetAt: now + 15 * 60 * 1000 });
    return true;
  }
  if (entry.count >= 10) return false;
  entry.count += 1;
  return true;
}

async function ensureParentIdentity(
  adminClient: ReturnType<typeof createClient>,
  user: {
    id: string;
    email?: string | null;
    phone?: string | null;
    user_metadata?: Record<string, unknown> | null;
    app_metadata?: Record<string, unknown> | null;
  },
): Promise<void> {
  const appMetadata = user.app_metadata ?? {};
  if (
    appMetadata.account_origin !== "madar_family" ||
    appMetadata.family_signup_intent !== "PARENT"
  ) {
    throw new Error("PARENT_IDENTITY_METADATA_MISMATCH");
  }

  const userMetadata = user.user_metadata ?? {};
  const metadataName = typeof userMetadata.full_name === "string"
    ? userMetadata.full_name.trim()
    : "";
  const fullName = metadataName || user.email?.trim() || "";
  if (!fullName) throw new Error("PARENT_IDENTITY_NAME_MISSING");

  const { error: profileError } = await adminClient
    .from("parent_profiles")
    .upsert({
      id: user.id,
      full_name: fullName,
      phone: (
        user.phone ??
        (typeof userMetadata.phone === "string" ? userMetadata.phone : "")
      ).trim() || null,
      email: user.email?.trim().toLowerCase() || null,
      status: "active",
    }, { onConflict: "id", ignoreDuplicates: true });
  if (profileError) {
    throw new Error(`PARENT_PROFILE_UPSERT_FAILED: ${profileError.message}`);
  }

  const { error: preferencesError } = await adminClient
    .from("notification_preferences")
    .upsert({ user_id: user.id }, { onConflict: "user_id", ignoreDuplicates: true });
  if (preferencesError) {
    throw new Error(`PARENT_PREFERENCES_UPSERT_FAILED: ${preferencesError.message}`);
  }

  const { error: roleError } = await adminClient
    .from("madar_user_role_state")
    .upsert({ user_id: user.id, active_role: "PARENT" }, {
      onConflict: "user_id",
      ignoreDuplicates: true,
    });
  if (roleError) {
    throw new Error(`PARENT_ROLE_UPSERT_FAILED: ${roleError.message}`);
  }
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return optionsResponse();
  if (req.method !== "POST") {
    return jsonResponse(405, {
      error_code: "METHOD_NOT_ALLOWED",
      message: "POST required",
    });
  }

  const clientIp = (req.headers.get("x-forwarded-for") ?? "unknown")
    .split(",")[0].trim();

  if (!checkSignupRateLimit(clientIp)) {
    return jsonResponse(429, {
      error_code: "RATE_LIMITED",
      message: "Too many requests. Please wait before trying again.",
    });
  }

  const supabaseUrl = Deno.env.get("SUPABASE_URL");
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY");
  if (!supabaseUrl || !serviceRoleKey || !anonKey) {
    return jsonResponse(500, {
      error_code: "TEMPORARY_FAILURE",
      message: "Server configuration missing",
    });
  }

  let body: SignupRequestBody;
  try {
    body = await req.json();
  } catch {
    return jsonResponse(400, {
      error_code: "INVALID_REQUEST",
      message: "Invalid JSON payload",
    });
  }

  const email = (body.email ?? "").trim().toLowerCase();
  if (!email || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
    return jsonResponse(400, {
      error_code: "INVALID_REQUEST",
      message: "A valid email address is required",
    });
  }

  const adminClient = createClient(supabaseUrl, serviceRoleKey, {
    auth: { autoRefreshToken: false, persistSession: false },
  });
  const userClient = createClient(supabaseUrl, anonKey, {
    auth: { autoRefreshToken: false, persistSession: false },
  });

  // Both OTP request actions intentionally use the same public response so
  // callers cannot discover whether an email belongs to an account.
  if (body.action === "RESEND_OTP" || body.action === "REQUEST_LOGIN_OTP") {
    if (body.action === "RESEND_OTP") {
      const { data: parentProfile, error: parentLookupError } = await adminClient
        .from("parent_profiles")
        .select("id")
        .eq("email", email)
        .maybeSingle();

      if (parentLookupError) {
        console.error("Family parent identity lookup failed:", parentLookupError.message);
      } else if (parentProfile?.id) {
        const { data: existingUser, error: userLookupError } =
          await adminClient.auth.admin.getUserById(parentProfile.id);
        if (!userLookupError && existingUser.user) {
          try {
            await ensureParentIdentity(adminClient, existingUser.user);
          } catch (error) {
            console.error("Family parent identity repair failed:", String(error));
            return jsonResponse(503, {
              error_code: "PARENT_PROFILE_SETUP_FAILED",
              message: "تعذر استكمال ملف ولي الأمر حالياً. يرجى المحاولة مرة أخرى.",
            });
          }
        }
      }
    }

    const { error: otpError } = await userClient.auth.signInWithOtp({
      email,
      options: { shouldCreateUser: false },
    });
    if (otpError) {
      console.error("Family email OTP request failed:", otpError.message);
    }

    return jsonResponse(202, {
      otp_delivery_status: otpError ? "UNKNOWN" : "REQUESTED",
      message: "إذا كان البريد مرتبطاً بحساب صالح، فسيصلك رمز تحقق. راجع الوارد والرسائل غير المرغوب فيها.",
    });
  }

  const accountType = body.accountType;
  const password = body.password ?? "";
  const fullName = (body.fullName ?? "").trim();
  const phone = (body.phone ?? "").trim();

  if (accountType !== "PARENT" && accountType !== "STUDENT") {
    return jsonResponse(400, {
      error_code: "INVALID_ROLE",
      message: "accountType must be PARENT or STUDENT",
    });
  }
  if (password.length < 8) {
    return jsonResponse(400, {
      error_code: "WEAK_PASSWORD",
      message: "Password must be at least 8 characters",
    });
  }
  if (accountType === "PARENT" && fullName.length < 2) {
    return jsonResponse(400, {
      error_code: "INVALID_REQUEST",
      message: "Full name is required for parent signup",
    });
  }

  // Validate student invitation before creating an Auth identity.
  if (accountType === "STUDENT") {
    const inviteHash = await sha256Hex(body.studentInviteCode ?? "");
    if (!inviteHash) {
      return jsonResponse(400, {
        error_code: "INVALID_INVITATION",
        message: "Valid student invitation code is required",
      });
    }

    const { data: invitation, error: invitationError } = await adminClient
      .from("student_account_invitations")
      .select("id, family_student_id, status, expires_at")
      .eq("code_hash", inviteHash)
      .maybeSingle();

    if (invitationError || !invitation) {
      return jsonResponse(400, {
        error_code: "INVALID_INVITATION",
        message: "Student invitation code is invalid",
      });
    }
    if (invitation.status !== "active") {
      return jsonResponse(409, {
        error_code: "INVITATION_USED",
        message: "Student invitation is no longer active",
      });
    }
    if (new Date(invitation.expires_at).getTime() <= Date.now()) {
      return jsonResponse(410, {
        error_code: "INVITATION_EXPIRED",
        message: "Student invitation has expired",
      });
    }
  }

  const { data: created, error: createError } =
    await adminClient.auth.admin.createUser({
      email,
      password,
      email_confirm: accountType === "STUDENT",
      user_metadata: {
        full_name: fullName || undefined,
        phone: phone || undefined,
      },
      app_metadata: {
        account_origin: "madar_family",
        family_signup_intent: accountType,
      },
    });

  if (createError || !created.user) {
    const message = (createError?.message ?? "").toLowerCase();
    const duplicate =
      message.includes("already") ||
      message.includes("exists") ||
      message.includes("registered");
    return jsonResponse(duplicate ? 409 : 400, {
      error_code: duplicate ? "DUPLICATE_ACCOUNT" : "SIGNUP_FAILED",
      message: duplicate
        ? "An account with this email already exists. Sign in or request an email code."
        : "Could not create account.",
    });
  }

  if (accountType === "PARENT") {
    try {
      await ensureParentIdentity(adminClient, created.user);
    } catch (error) {
      console.error("Family parent identity provisioning failed:", String(error));
      return jsonResponse(503, {
        error_code: "PARENT_PROFILE_SETUP_FAILED",
        message: "تم إنشاء الحساب، لكن تعذر تجهيز ملف ولي الأمر. استخدم إعادة إرسال رمز التحقق لاستكمال التجهيز.",
      });
    }

    const { error: otpError } = await userClient.auth.signInWithOtp({
      email,
      options: { shouldCreateUser: false },
    });
    if (otpError) {
      console.error("Family signup OTP delivery failed:", otpError.message);
      return jsonResponse(201, {
        user_id: created.user.id,
        account_type: "PARENT",
        requires_email_verification: true,
        otp_delivery_status: "RETRY_REQUIRED",
        message: "تم إنشاء الحساب. تعذر تأكيد إرسال الرمز؛ استخدم إعادة الإرسال.",
      });
    }

    return jsonResponse(201, {
      user_id: created.user.id,
      account_type: "PARENT",
      requires_email_verification: true,
      otp_delivery_status: "REQUESTED",
      message: "تم إنشاء الحساب وإرسال طلب رمز التحقق إلى البريد.",
    });
  }

  // Student accounts are confirmed only after a valid parent invitation was checked.
  const { data: signInData, error: studentSignInError } =
    await userClient.auth.signInWithPassword({ email, password });

  if (studentSignInError || !signInData.session) {
    console.error(
      "Family student session could not be established:",
      studentSignInError?.message ?? "SESSION_MISSING",
    );
    await adminClient.auth.admin.deleteUser(created.user.id);
    return jsonResponse(503, {
      error_code: "STUDENT_SESSION_CREATE_FAILED",
      message: "تعذر إكمال تسجيل حساب الطالب الآن. أعد المحاولة.",
    });
  }

  const { data: redeemData, error: redeemError } = await userClient.rpc(
    "redeem_student_account_invitation",
    { p_code: body.studentInviteCode },
  );

  if (redeemError || !redeemData?.[0]?.success) {
    await adminClient.auth.admin.deleteUser(created.user.id);
    return jsonResponse(400, {
      error_code: redeemData?.[0]?.error_code ?? "INVITATION_FAILED",
      message: redeemData?.[0]?.error_message ?? "Failed to bind student account",
    });
  }

  return jsonResponse(201, {
    user_id: created.user.id,
    account_type: "STUDENT",
    bound_student_id: redeemData[0].family_student_id,
    requires_email_verification: false,
  });
});

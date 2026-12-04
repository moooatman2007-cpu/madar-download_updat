import { createClient } from "https://esm.sh/@supabase/supabase-js@2.39.8";
import { handleSendSubscriptionReceiptRequest } from "./handler.ts";

function readDefaultKeyFromEnvDictionary(name: string): string {
  const raw = (Deno.env.get(name) ?? "").trim();
  if (!raw) return "";
  try {
    const parsed = JSON.parse(raw) as Record<string, unknown>;
    const defaultKey = parsed.default;
    if (typeof defaultKey === "string" && defaultKey.trim()) {
      return defaultKey.trim();
    }
    return "";
  } catch {
    console.error(`[send-subscription-receipt] Invalid JSON format for ${name}.`);
    return "";
  }
}

Deno.serve(async (req: Request) => {
  const supabaseUrl = (Deno.env.get("SUPABASE_URL") ?? "").trim();
  const supabaseAnonKey =
    (Deno.env.get("SUPABASE_ANON_KEY") ?? "").trim() ||
    (Deno.env.get("SUPABASE_PUBLISHABLE_KEY") ?? "").trim() ||
    readDefaultKeyFromEnvDictionary("SUPABASE_PUBLISHABLE_KEYS");
  const supabaseServiceRoleKey =
    (Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "").trim() ||
    (Deno.env.get("SUPABASE_SECRET_KEY") ?? "").trim() ||
    readDefaultKeyFromEnvDictionary("SUPABASE_SECRET_KEYS");
  const wahaBaseUrl = (Deno.env.get("WAHA_BASE_URL") ?? "").trim();
  const wahaApiKey = (Deno.env.get("WAHA_API_KEY") ?? "").trim();

  // WAHA_SESSION is the configured admin receiving session; keep WAHA_MANAGER_SESSION as fallback.
  // An explicitly configured session is authoritative, even if its name starts with "teacher_".
  const wahaManagerSession =
    (Deno.env.get("WAHA_SESSION") ?? "").trim() ||
    (Deno.env.get("WAHA_MANAGER_SESSION") ?? "").trim();
  // The recipient phone is validated by the handler with a specific Arabic error.
  const subscriptionReceiptWhatsapp =
    (Deno.env.get("SUBSCRIPTION_RECEIPT_WHATSAPP") ?? "").trim();

  const requiredEnv = [
    ["SUPABASE_URL", supabaseUrl],
    ["SUPABASE_ANON_KEY or SUPABASE_PUBLISHABLE_KEYS", supabaseAnonKey],
    ["SUPABASE_SERVICE_ROLE_KEY or SUPABASE_SECRET_KEYS", supabaseServiceRoleKey],
    ["WAHA_BASE_URL", wahaBaseUrl],
    ["WAHA_API_KEY", wahaApiKey],
  ] as const;

  const missingEnv = requiredEnv.filter(([, value]) => !value).map(([name]) => name);
  if (missingEnv.length > 0) {
    console.error("[send-subscription-receipt] Missing server configuration:", missingEnv);
    return new Response(
      JSON.stringify({
        success: false,
        error: "SERVER_CONFIGURATION_ERROR",
        message: "خدمة إرسال إيصالات الاشتراك غير مكتملة الإعداد على الخادم. يرجى مراجعة إعدادات الخدمة.",
      }),
      {
        status: 500,
        headers: { "Content-Type": "application/json" },
      }
    );
  }

  const dbClient = createClient(supabaseUrl, supabaseServiceRoleKey, {
    auth: { persistSession: false, autoRefreshToken: false },
  });

  return handleSendSubscriptionReceiptRequest(req, {
    supabaseUrl,
    supabaseAnonKey,
    supabaseServiceRoleKey,
    wahaBaseUrl,
    wahaApiKey,
    wahaManagerSession,
    subscriptionReceiptWhatsapp,
    getUser: async (authHeader: string) => {
      const authClient = createClient(supabaseUrl, supabaseAnonKey, {
        global: { headers: { Authorization: authHeader } },
        auth: { persistSession: false, autoRefreshToken: false },
      });
      const {
        data: { user },
        error,
      } = await authClient.auth.getUser();
      return { user: user ? { id: user.id } : null, error };
    },
    getTeacherById: async (teacherId: string) => {
      const { data, error } = await dbClient
        .from("teachers")
        .select("id, full_name, phone_number, account_status")
        .eq("id", teacherId)
        .maybeSingle();
      return { data: data ?? null, error };
    },
    getPlanById: async (planId: string) => {
      const { data, error } = await dbClient
        .from("subscription_plans")
        .select("id, code, name, monthly_price, is_active")
        .eq("id", planId)
        .maybeSingle();
      return { data: data ?? null, error };
    },
    findExistingRequestByIdempotencyKey: async (teacherId: string, idempotencyKey: string) => {
      const { data, error } = await dbClient
        .from("teacher_subscription_requests")
        .select("id, status, receipt_delivery_status, receipt_delivery_reference")
        .eq("teacher_id", teacherId)
        .eq("idempotency_key", idempotencyKey)
        .maybeSingle();
      return { data: data ?? null, error };
    },
    submitWhatsAppRequest: async (authHeader: string, params) => {
      const userClient = createClient(supabaseUrl, supabaseAnonKey, {
        global: { headers: { Authorization: authHeader } },
        auth: { persistSession: false, autoRefreshToken: false },
      });
      const { data, error } = await userClient.rpc(
        "submit_teacher_subscription_request_whatsapp",
        params,
      );
      return { data: data as Record<string, unknown> | null, error };
    },
    updateReceiptDelivery: async (requestId, deliveryStatus, deliveryReference) => {
      const { error } = await dbClient.rpc("update_whatsapp_receipt_delivery", {
        p_request_id: requestId,
        p_delivery_status: deliveryStatus,
        p_delivery_reference: deliveryReference || null,
      });
      return { error };
    },
    isActiveAdmin: async (userId: string) => {
      const { data, error } = await dbClient
        .from("admin_users")
        .select("user_id")
        .eq("user_id", userId)
        .eq("is_active", true)
        .maybeSingle();
      return !error && Boolean(data?.user_id);
    },
    getActiveAdminSession: async (targetPhone: string) => {
      const { data, error } = await dbClient.rpc("get_active_admin_whatsapp_session", {
        p_target_phone: targetPhone,
      });
      if (error || !Array.isArray(data) || data.length === 0) {
        return {
          sessionName: null,
          connectedPhone: null,
          status: null,
          error: error?.message || "No matching session",
        };
      }
      const row = data[0] as Record<string, unknown>;
      return {
        sessionName: typeof row.session_name === "string" ? row.session_name : null,
        connectedPhone: typeof row.connected_phone === "string" ? row.connected_phone : null,
        status: typeof row.status === "string" ? row.status : null,
      };
    },
  });
});
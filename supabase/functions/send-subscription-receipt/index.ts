import { createClient } from "https://esm.sh/@supabase/supabase-js@2.39.8";
import { handleSendSubscriptionReceiptRequest } from "./handler.ts";

Deno.serve(async (req: Request) => {
  const supabaseUrl = Deno.env.get("SUPABASE_URL") || "";
  const supabaseAnonKey = Deno.env.get("SUPABASE_ANON_KEY") || "";
  const supabaseServiceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") || "";
  const wahaBaseUrl = Deno.env.get("WAHA_BASE_URL") || "";
  const wahaApiKey = Deno.env.get("WAHA_API_KEY") || "";
  const wahaManagerSession = (
    Deno.env.get("WAHA_MANAGER_SESSION") ||
    Deno.env.get("WAHA_ADMIN_SESSION") ||
    Deno.env.get("WAHA_DEFAULT_SESSION") ||
    ""
  ).trim();
  const subscriptionReceiptWhatsapp = (
    Deno.env.get("SUBSCRIPTION_RECEIPT_WHATSAPP") || "01040129414"
  ).trim();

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
      const authClient = createClient(supabaseUrl, supabaseAnonKey || supabaseServiceRoleKey, {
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
      try {
        const { data, error } = await dbClient
          .from("teacher_subscription_requests")
          .select("id, receipt_path, status")
          .eq("teacher_id", teacherId)
          .eq("idempotency_key", idempotencyKey)
          .maybeSingle();
        return { data: data ?? null, error };
      } catch (err) {
        return { data: null, error: err };
      }
    },
  });
});

import { createClient } from "https://esm.sh/@supabase/supabase-js@2.39.8";
import { handleWahaSessionRequest } from "./handler.ts";

Deno.serve(async (req: Request) => {
  const supabaseUrl = Deno.env.get("SUPABASE_URL") || "";
  const supabaseAnonKey = Deno.env.get("SUPABASE_ANON_KEY") || "";
  const supabaseServiceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") || "";
  const wahaBaseUrl = Deno.env.get("WAHA_BASE_URL") || "";
  const wahaApiKey = Deno.env.get("WAHA_API_KEY") || "";
  const wahaWebhookSecret = Deno.env.get("WAHA_WEBHOOK_SECRET") || "";

  const dbClient = createClient(supabaseUrl, supabaseServiceRoleKey, {
    auth: { persistSession: false, autoRefreshToken: false },
  });

  return handleWahaSessionRequest(req, {
    supabaseUrl,
    supabaseAnonKey,
    supabaseServiceRoleKey,
    wahaBaseUrl,
    wahaApiKey,
    wahaWebhookSecret,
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
    upsertSession: async (payload: Record<string, unknown>) => {
      const { error } = await dbClient
        .from("teacher_whatsapp_sessions")
        .upsert(payload, { onConflict: "teacher_id" });
      return { error };
    },
    getDbConnectedPhone: async (teacherId: string) => {
      try {
        const { data } = await dbClient
          .from("teacher_whatsapp_sessions")
          .select("connected_phone")
          .eq("teacher_id", teacherId)
          .maybeSingle();
        return data?.connected_phone || null;
      } catch {
        return null;
      }
    },
    getSessionOwner: async (sessionName: string) => {
      try {
        const { data } = await dbClient
          .from("teacher_whatsapp_sessions")
          .select("teacher_id")
          .eq("session_name", sessionName)
          .maybeSingle();
        return data?.teacher_id || null;
      } catch {
        return null;
      }
    },
  });
});

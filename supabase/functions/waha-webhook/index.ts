import { createClient } from "https://esm.sh/@supabase/supabase-js@2.39.8";
import { handleWahaWebhookRequest } from "./handler.ts";

const supabaseUrl = Deno.env.get("SUPABASE_URL") || "";
const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") || "";
const wahaBaseUrl = (Deno.env.get("WAHA_BASE_URL") || "").replace(/\/+$/, "");
const wahaApiKey = Deno.env.get("WAHA_API_KEY") || "";

if (!supabaseUrl || !serviceRoleKey || !wahaBaseUrl || !wahaApiKey) {
  console.error("Missing required environment variables for waha-webhook");
}

const supabase = createClient(supabaseUrl, serviceRoleKey, {
  auth: {
    persistSession: false,
    autoRefreshToken: false,
  },
});

Deno.serve(async (req: Request) => {
  const wahaWebhookSecret = Deno.env.get("WAHA_WEBHOOK_SECRET") || "";

  return handleWahaWebhookRequest(req, {
    wahaBaseUrl,
    wahaApiKey,
    wahaWebhookSecret,
    findSessionByName: async (sessionName: string) => {
      const { data, error } = await supabase
        .from("teacher_whatsapp_sessions")
        .select("teacher_id, session_name, status, connected_phone")
        .eq("session_name", sessionName)
        .maybeSingle();
      return { data, error };
    },
    upsertSessionStatus: async (payload) => {
      const { error } = await supabase
        .from("teacher_whatsapp_sessions")
        .upsert(payload, { onConflict: "teacher_id" });
      return { error };
    },
    findContact: async (teacherId: string, phoneE164: string) => {
      const { data } = await supabase
        .from("teacher_whatsapp_contacts")
        .select("id")
        .eq("teacher_id", teacherId)
        .eq("phone_e164", phoneE164)
        .maybeSingle();
      return data ?? null;
    },
    updateContact: async (contactId: string, payload: Record<string, unknown>) => {
      const { error } = await supabase
        .from("teacher_whatsapp_contacts")
        .update(payload)
        .eq("id", contactId);
      return { error };
    },
    insertContact: async (payload: Record<string, unknown>) => {
      const { data, error } = await supabase
        .from("teacher_whatsapp_contacts")
        .insert(payload)
        .select("id")
        .maybeSingle();
      return { data: data ?? null, error };
    },
    updateContactByTeacherAndPhone: async (
      teacherId: string,
      phoneE164: string,
      payload: Record<string, unknown>
    ) => {
      const { error } = await supabase
        .from("teacher_whatsapp_contacts")
        .update(payload)
        .eq("teacher_id", teacherId)
        .eq("phone_e164", phoneE164);
      return { error };
    },
    recordMessageAck: async (
      sessionName: string,
      providerMessageId: string,
      ack: number,
      ackName: string | null
    ) => {
      const { data, error } = await supabase.rpc("record_waha_message_ack_v1", {
        p_session_name: sessionName,
        p_provider_message_id: providerMessageId,
        p_ack: ack,
        p_ack_name: ackName,
      });
      return { data: data as Record<string, unknown> | null, error };
    },
  });
});

import { createClient } from "https://esm.sh/@supabase/supabase-js@2.39.8";
import { handleSubscriptionReviewRequest } from "./handler.ts";

Deno.serve(async (req: Request) => {
  const supabaseUrl = Deno.env.get("SUPABASE_URL") || "";
  const supabaseAnonKey = Deno.env.get("SUPABASE_ANON_KEY") || "";
  if (!supabaseUrl || !supabaseAnonKey) {
    return new Response(JSON.stringify({ success: false, error: "Server configuration is incomplete" }), {
      status: 500,
      headers: { "Content-Type": "application/json" },
    });
  }

  return handleSubscriptionReviewRequest(req, {
    getUser: async (authorization: string) => {
      const userClient = createClient(supabaseUrl, supabaseAnonKey, {
        global: { headers: { Authorization: authorization } },
        auth: { persistSession: false, autoRefreshToken: false },
      });
      const { data: { user }, error } = await userClient.auth.getUser();
      return { id: user?.id || null, error };
    },
    reviewSubscriptionPayment: async (params) => {
      const authorization = req.headers.get("Authorization") || "";
      const userClient = createClient(supabaseUrl, supabaseAnonKey, {
        global: { headers: { Authorization: authorization } },
        auth: { persistSession: false, autoRefreshToken: false },
      });
      const { data, error } = await userClient.rpc("admin_review_subscription_payment", params);
      return { data, error };
    },
  });
});

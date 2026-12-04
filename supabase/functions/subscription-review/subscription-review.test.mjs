import { test, describe } from "node:test";
import assert from "node:assert/strict";
import { handleSubscriptionReviewRequest } from "./handler.ts";

const requestId = "550e8400-e29b-41d4-a716-446655440000";
const makeRequest = (body, authorization = "Bearer valid-admin-jwt") =>
  new Request("https://example.supabase.co/functions/v1/subscription-review", {
    method: "POST",
    headers: { Authorization: authorization, "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });

describe("subscription-review transaction wrapper", () => {
  test("rejects unauthenticated requests before calling the review RPC", async () => {
    let rpcCalls = 0;
    const response = await handleSubscriptionReviewRequest(
      makeRequest({ request_id: requestId, decision: "approved" }, ""),
      {
        getUser: async () => ({ id: null, error: new Error("missing") }),
        reviewSubscriptionPayment: async () => {
          rpcCalls++;
          return { data: null };
        },
      },
    );
    assert.equal(response.status, 401);
    assert.equal(rpcCalls, 0);
  });

  test("calls the single transactional RPC with the caller's decision and note", async () => {
    let received = null;
    const response = await handleSubscriptionReviewRequest(
      makeRequest({ request_id: requestId, decision: "approved", review_note: "تم التحقق" }),
      {
        getUser: async () => ({ id: "admin-1" }),
        reviewSubscriptionPayment: async (params) => {
          received = params;
          return { data: { request_id: requestId, status: "approved" }, error: null };
        },
      },
    );
    const body = await response.json();
    assert.equal(response.status, 200);
    assert.equal(body.success, true);
    assert.deepEqual(received, {
      p_request_id: requestId,
      p_decision: "approved",
      p_note: "تم التحقق",
      p_period_days: 30,
    });
  });

  test("does not report approval if the transactional RPC rejects the request", async () => {
    const response = await handleSubscriptionReviewRequest(
      makeRequest({ request_id: requestId, decision: "approved" }),
      {
        getUser: async () => ({ id: "not-an-admin" }),
        reviewSubscriptionPayment: async () => ({
          data: null,
          error: { message: "not authorized" },
        }),
      },
    );
    const body = await response.json();
    assert.equal(response.status, 403);
    assert.equal(body.success, false);
  });

  test("validates ids, decisions and notes before calling the RPC", async () => {
    let rpcCalls = 0;
    const deps = {
      getUser: async () => ({ id: "admin-1" }),
      reviewSubscriptionPayment: async () => {
        rpcCalls++;
        return { data: {}, error: null };
      },
    };
    const invalidId = await handleSubscriptionReviewRequest(
      makeRequest({ request_id: "not-a-uuid", decision: "approved" }), deps,
    );
    assert.equal(invalidId.status, 400);
    const invalidDecision = await handleSubscriptionReviewRequest(
      makeRequest({ request_id: requestId, decision: "maybe" }), deps,
    );
    assert.equal(invalidDecision.status, 400);
    const longNote = await handleSubscriptionReviewRequest(
      makeRequest({ request_id: requestId, decision: "rejected", review_note: "x".repeat(1001) }), deps,
    );
    assert.equal(longNote.status, 400);
    assert.equal(rpcCalls, 0);
  });
});

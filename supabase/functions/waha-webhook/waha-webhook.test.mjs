import { test, describe } from "node:test";
import assert from "node:assert/strict";
import crypto from "node:crypto";
import {
  ALLOWED_DB_SESSION_STATUSES,
  handleWahaWebhookRequest,
  normalizeWebhookDbStatus,
} from "./handler.ts";

const WAHA_BASE_URL = "https://waha.internal.server";
const WAHA_API_KEY = "waha-webhook-test-api-key-999";
const WAHA_WEBHOOK_SECRET = "webhook-hmac-secret-12345";
const teacherAId = "550e8400-e29b-41d4-a716-446655440000";
const teacherBId = "661f9511-f3ac-52e5-b827-557766551111";

function signBody(bodyStr, secret = WAHA_WEBHOOK_SECRET, alg = "sha256") {
  return crypto.createHmac(alg, secret).update(bodyStr, "utf8").digest("hex");
}

function makeWebhookReq(bodyObj, opts = {}) {
  const raw = typeof bodyObj === "string" ? bodyObj : JSON.stringify(bodyObj);
  const headers = { "content-type": "application/json" };
  if (opts.signature !== null) {
    headers["X-Webhook-Hmac"] =
      opts.signature ?? `sha256=${signBody(raw, opts.secret ?? WAHA_WEBHOOK_SECRET, opts.alg ?? "sha256")}`;
  }
  return new Request("https://example.supabase.co/functions/v1/waha-webhook", {
    method: opts.method ?? "POST",
    headers,
    body: raw,
  });
}

function createDeps(initialSession = null, overrides = {}) {
  const upserts = [];
  const logs = [];
  return {
    upserts,
    logs,
    deps: {
      wahaBaseUrl: WAHA_BASE_URL,
      wahaApiKey: WAHA_API_KEY,
      wahaWebhookSecret: WAHA_WEBHOOK_SECRET,
      findSessionByName: async () => ({ data: initialSession, error: null }),
      upsertSessionStatus: async (payload) => {
        assert.equal(
          ALLOWED_DB_SESSION_STATUSES.has(payload.status),
          true,
          `Status '${payload.status}' violates CHECK constraint!`
        );
        upserts.push(payload);
        return { error: null };
      },
      findContact: async () => null,
      updateContact: async () => ({ error: null }),
      insertContact: async () => ({ data: { id: "contact-1" }, error: null }),
      updateContactByTeacherAndPhone: async () => ({ error: null }),
      recordMessageAck: async (_sessionName, _providerMessageId, ack, ackName) => ({
        data: { ok: true, matched_attempts: 1, buffered: false, ack, ack_name: ackName },
        error: null,
      }),
      logInfo: (...args) => logs.push(args.join(" ")),
      logWarn: (...args) => logs.push(args.join(" ")),
      logError: (...args) => logs.push(args.join(" ")),
      ...overrides,
    },
  };
}

describe("waha-webhook Handler Audit Tests (DB CHECK Constraints, States & Redaction)", () => {
  test("1. Rejects missing or invalid HMAC signature with 401", async () => {
    const { deps } = createDeps();
    const resMissing = await handleWahaWebhookRequest(
      makeWebhookReq({ event: "session.status" }, { signature: null }),
      deps
    );
    assert.equal(resMissing.status, 401);

    const resBad = await handleWahaWebhookRequest(
      makeWebhookReq({ event: "session.status" }, { signature: "sha256=deadbeef" }),
      deps
    );
    assert.equal(resBad.status, 401);
  });

  test("2. Accepts valid SHA-512 HMAC signature and saves FAILED cleanly within CHECK constraint", async () => {
    const secretPayload = {
      event: "session.status",
      session: `teacher_${teacherAId}`,
      payload: {
        status: "FAILED",
        reason: `Auth failure with Bearer secret-jwt-token and ${WAHA_API_KEY}`,
        data: {
          qr: "data:image/png;base64,SENSITIVE_QR_BLOB_SHOULD_NOT_LEAK",
          hmac: { key: WAHA_WEBHOOK_SECRET },
        },
      },
    };
    const raw = JSON.stringify(secretPayload);
    const sig512 = `sha512=${signBody(raw, WAHA_WEBHOOK_SECRET, "sha512")}`;
    const { deps, upserts, logs } = createDeps({
      teacher_id: teacherAId,
      session_name: `teacher_${teacherAId}`,
      status: "SCAN_QR_CODE",
    });

    const res = await handleWahaWebhookRequest(
      makeWebhookReq(raw, { signature: sig512 }),
      deps
    );
    const json = await res.json();
    assert.equal(res.status, 200);
    assert.equal(json.db_status, "FAILED");
    assert.equal(upserts.length, 1);
    assert.equal(upserts[0].status, "FAILED");
    const logText = logs.join(" ");
    assert.equal(logText.includes(WAHA_API_KEY), false);
    assert.equal(logText.includes(WAHA_WEBHOOK_SECRET), false);
    assert.equal(logText.includes("secret-jwt-token"), false);
    assert.equal(logText.includes("SENSITIVE_QR_BLOB_SHOULD_NOT_LEAK"), false);
  });

  test("3. Maps all standard WAHA session.status values safely to CHECK-compliant DB statuses", async () => {
    const cases = [
      ["WORKING", "CONNECTED"],
      ["SCAN_QR_CODE", "SCAN_QR_CODE"],
      ["STARTING", "SCAN_QR_CODE"],
      ["STOPPED", "DISCONNECTED"],
      ["NOT_FOUND", "DISCONNECTED"],
      ["PASSKEY_REQUIRED", "SCAN_QR_CODE"],
      ["PASSKEY_CONFIRMATION_REQUIRED", "SCAN_QR_CODE"],
      ["FAILED", "FAILED"],
    ];

    for (const [wahaStatus, expectedDb] of cases) {
      const { deps, upserts } = createDeps({
        teacher_id: teacherAId,
        session_name: `teacher_${teacherAId}`,
        status: "DISCONNECTED",
      });
      const res = await handleWahaWebhookRequest(
        makeWebhookReq({
          event: "session.status",
          session: `teacher_${teacherAId}`,
          payload: { status: wahaStatus },
        }),
        deps
      );
      const json = await res.json();
      assert.equal(res.status, 200);
      assert.equal(json.raw_status, wahaStatus);
      assert.equal(upserts.length, 1);
      assert.equal(upserts[0].status, expectedDb);
    }
  });

  test("4. Unknown future WAHA status -> NEVER converts to CONNECTED or FAILED and preserves existing DB status", async () => {
    const unknownState = "QUANTUM_VERIFICATION_PENDING";
    const mapped = normalizeWebhookDbStatus(unknownState);
    assert.equal(mapped.known, false);
    assert.equal(mapped.dbStatus, null);

    const { deps, upserts, logs } = createDeps({
      teacher_id: teacherAId,
      session_name: `teacher_${teacherAId}`,
      status: "SCAN_QR_CODE",
    });

    const res = await handleWahaWebhookRequest(
      makeWebhookReq({
        event: "session.status",
        session: `teacher_${teacherAId}`,
        payload: { status: unknownState, data: { step: "waiting" } },
      }),
      deps
    );
    const json = await res.json();
    assert.equal(res.status, 200);
    assert.equal(json.raw_status, unknownState);
    assert.equal(json.db_status_preserved, true);
    assert.equal(upserts.length, 0);
    assert.equal(logs.some((l) => l.includes(unknownState)), true);
  });

  test("5. Preserves CONNECTED session when transient STARTING or PASSKEY_REQUIRED arrives", async () => {
    for (const transient of ["STARTING", "PASSKEY_REQUIRED"]) {
      const { deps, upserts } = createDeps({
        teacher_id: teacherAId,
        session_name: `teacher_${teacherAId}`,
        status: "CONNECTED",
      });
      const res = await handleWahaWebhookRequest(
        makeWebhookReq({
          event: "session.status",
          session: `teacher_${teacherAId}`,
          payload: { status: transient },
        }),
        deps
      );
      const json = await res.json();
      assert.equal(json.db_status_preserved, true);
      assert.equal(upserts.length, 0);
    }
  });

  test("6. Persists outgoing message.ack using the exact provider message ID", async () => {
    const calls = [];
    const { deps } = createDeps({
      teacher_id: teacherAId,
      session_name: `teacher_${teacherAId}`,
      status: "CONNECTED",
    }, {
      recordMessageAck: async (...args) => {
        calls.push(args);
        return { data: { ok: true, matched_attempts: 1, buffered: false }, error: null };
      },
    });
    const res = await handleWahaWebhookRequest(makeWebhookReq({
      event: "message.ack",
      session: `teacher_${teacherAId}`,
      payload: {
        id: "true_123@c.us_ABCDEF",
        fromMe: true,
        ack: 2,
        ackName: "DEVICE",
      },
    }), deps);
    const json = await res.json();
    assert.equal(res.status, 200);
    assert.equal(json.processed, true);
    assert.equal(json.matched_attempts, 1);
    assert.deepEqual(calls, [[`teacher_${teacherAId}`, "true_123@c.us_ABCDEF", 2, "DEVICE"]]);
  });

  test("7. Ignores incoming message acknowledgements and rejects cross-teacher sessions", async () => {
    let calls = 0;
    const { deps } = createDeps({
      teacher_id: teacherBId,
      session_name: `teacher_${teacherBId}`,
      status: "CONNECTED",
    }, {
      recordMessageAck: async () => { calls++; return { data: { ok: true }, error: null }; },
    });
    const incoming = await handleWahaWebhookRequest(makeWebhookReq({
      event: "message.ack",
      session: `teacher_${teacherBId}`,
      payload: { id: "msg-in", fromMe: false, ack: 2 },
    }), deps);
    assert.equal((await incoming.json()).ignored, true);
    const cross = await handleWahaWebhookRequest(makeWebhookReq({
      event: "message.ack",
      session: `teacher_${teacherAId}`,
      payload: { id: "msg-cross", fromMe: true, ack: 2 },
    }), deps);
    assert.equal((await cross.json()).ignored, true);
    assert.equal(calls, 0);
  });

  test("6. Rejects cross-teacher session ownership mismatch in webhook payload", async () => {
    const { deps, upserts } = createDeps({
      teacher_id: teacherBId,
      session_name: `teacher_${teacherBId}`,
      status: "CONNECTED",
    });
    const res = await handleWahaWebhookRequest(
      makeWebhookReq({
        event: "session.status",
        session: `teacher_${teacherAId}`,
        payload: { status: "FAILED" },
      }),
      deps
    );
    const json = await res.json();
    assert.equal(res.status, 200);
    assert.equal(json.ignored, true);
    assert.equal(json.reason, "Session ownership mismatch");
    assert.equal(upserts.length, 0);
  });
});

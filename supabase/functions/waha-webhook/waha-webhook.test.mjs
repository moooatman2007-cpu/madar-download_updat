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
  const ackRecords = [];
  return {
    upserts,
    logs,
    ackRecords,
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
      recordMessageAck: async (payload) => {
        ackRecords.push(payload);
        return { data: { matched_attempts: 1, buffered: false }, error: null };
      },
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

  test("message.ack records outbound DEVICE and READ acknowledgements by provider message id", async () => {
    const { deps, ackRecords } = createDeps({
      teacher_id: teacherAId,
      session_name: `teacher_${teacherAId}`,
      status: "CONNECTED",
    });
    const res = await handleWahaWebhookRequest(
      makeWebhookReq({
        event: "message.ack",
        session: `teacher_${teacherAId}`,
        payload: {
          id: "true_201000000000@c.us_ABC123",
          fromMe: true,
          ack: 2,
          ackName: "DEVICE",
        },
      }),
      deps
    );
    const json = await res.json();
    assert.equal(res.status, 200);
    assert.equal(json.processed, true);
    assert.equal(json.ack_name, "DEVICE");
    assert.equal(ackRecords.length, 1);
    assert.equal(ackRecords[0].provider_message_id, "true_201000000000@c.us_ABC123");
    assert.equal(ackRecords[0].ack, 2);
    assert.equal(ackRecords[0].ack_name, "DEVICE");
  });

  test("message.ack ignores inbound messages and rejects persistence failures for WAHA retry", async () => {
    const { deps, ackRecords } = createDeps({
      teacher_id: teacherAId,
      session_name: `teacher_${teacherAId}`,
      status: "CONNECTED",
    });
    const inbound = await handleWahaWebhookRequest(
      makeWebhookReq({
        event: "message.ack",
        session: `teacher_${teacherAId}`,
        payload: { id: "false_201000000000@c.us_ABC123", fromMe: false, ack: 2 },
      }),
      deps
    );
    assert.equal(inbound.status, 200);
    assert.equal((await inbound.json()).ignored, true);
    assert.equal(ackRecords.length, 0);

    const failedDeps = {
      ...deps,
      recordMessageAck: async () => ({ error: { message: "temporary database error" } }),
    };
    const failed = await handleWahaWebhookRequest(
      makeWebhookReq({
        event: "message.ack",
        session: `teacher_${teacherAId}`,
        payload: { id: "true_201000000000@c.us_DEF456", fromMe: true, ack: -1 },
      }),
      failedDeps
    );
    assert.equal(failed.status, 503);
  });

});

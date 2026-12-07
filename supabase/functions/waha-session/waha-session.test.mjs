import { test, describe } from "node:test";
import assert from "node:assert/strict";
import { handleWahaSessionRequest } from "./handler.ts";

const SUPABASE_URL = "https://example.supabase.co";
const SUPABASE_ANON_KEY = "anon-key-12345";
const SUPABASE_SERVICE_ROLE_KEY = "service-role-secret-key-999";
const WAHA_BASE_URL = "https://waha.internal.server";
const WAHA_API_KEY = "waha-secret-key-99999";
const WAHA_WEBHOOK_SECRET = "webhook-secret-xyz";

const teacherA = { id: "550e8400-e29b-41d4-a716-446655440000" };
const teacherB = { id: "661f9511-f3ac-52e5-b827-557766551111" };

function mockGetUser(authHeader) {
  if (authHeader === "Bearer teacher-a-jwt") return { user: teacherA, error: null };
  if (authHeader === "Bearer teacher-b-jwt") return { user: teacherB, error: null };
  return { user: null, error: { message: "Invalid JWT" } };
}

function jsonRes(body, status = 200, headers = { "content-type": "application/json" }) {
  return new Response(typeof body === "string" ? body : JSON.stringify(body), {
    status,
    headers,
  });
}

function makeReq(bodyObj = {}, authHeader = "Bearer teacher-a-jwt", method = "POST") {
  const headers = { "content-type": "application/json" };
  if (authHeader) headers.Authorization = authHeader;
  return new Request(`${SUPABASE_URL}/functions/v1/waha-session`, {
    method,
    headers,
    body: method === "POST" ? JSON.stringify(bodyObj) : undefined,
  });
}

function createDeps(overrides = {}) {
  const logs = [];
  const dbWrites = [];
  const webhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
  const configuredWebhook = {
    url: webhookUrl,
    events: ["message", "message.ack", "session.status"],
    retries: { policy: "constant", delaySeconds: 2, attempts: 15 },
    hmac: { key: WAHA_WEBHOOK_SECRET },
  };
  const rawFetch = overrides.fetchImpl || (async () => jsonRes({ status: "STOPPED" }, 200));
  const fetchImpl = async (url, options) => {
    const response = await rawFetch(url, options);
    const isSessionGet =
      typeof url === "string" &&
      url.includes("/api/sessions/") &&
      !url.endsWith("/api/sessions") &&
      (!options?.method || options.method === "GET");
    if (!isSessionGet || response.status === 404 || !response.ok) return response;

    // Most tests exercise session state rather than webhook migration. Their
    // default session fixture should represent an already-updated WAHA config.
    const body = await response.clone().json().catch(() => null);
    if (!body || typeof body !== "object" || Array.isArray(body) || body.config) return response;
    return new Response(JSON.stringify({ ...body, config: { webhooks: [configuredWebhook] } }), {
      status: response.status,
      headers: response.headers,
    });
  };
  return {
    logs,
    dbWrites,
    deps: {
      supabaseUrl: SUPABASE_URL,
      supabaseAnonKey: SUPABASE_ANON_KEY,
      supabaseServiceRoleKey: SUPABASE_SERVICE_ROLE_KEY,
      wahaBaseUrl: WAHA_BASE_URL,
      wahaApiKey: WAHA_API_KEY,
      wahaWebhookSecret: WAHA_WEBHOOK_SECRET,
      getUser: mockGetUser,
      upsertSession: async (payload) => {
        dbWrites.push({ role: "service_role", payload });
        return { error: null };
      },
      getDbConnectedPhone: async () => null,
      fetchImpl,
      logInfo: (...args) => logs.push(args.join(" ")),
      logWarn: (...args) => logs.push(args.join(" ")),
      logError: (...args) => logs.push(args.join(" ")),
      restartPollBudgetMs: 30,
      restartPollIntervalMs: 5,
      pairingPollBudgetMs: 30,
      pairingPollIntervalMs: 5,
      ...overrides,
      fetchImpl,
    },
  };
}

describe("Real Edge Function waha-session Handler Tests (Security + Phase 1/2/3 Diagnostics & Recovery)", () => {
  test("1. Without Authorization header -> 401", async () => {
    const { deps } = createDeps();
    const res = await handleWahaSessionRequest(makeReq({ action: "START" }, null), deps);
    const json = await res.json();
    assert.equal(res.status, 401);
    assert.match(json.message, /Authorization header missing/i);
  });

  test("2. Invalid JWT token -> 401", async () => {
    const { deps } = createDeps();
    const res = await handleWahaSessionRequest(
      makeReq({ action: "START" }, "Bearer invalid-jwt"),
      deps
    );
    const json = await res.json();
    assert.equal(res.status, 401);
    assert.equal(json.message, "Invalid or expired authorization token");
  });

  test("3. Fake teacher_id in body is completely ignored", async () => {
    const { deps, dbWrites } = createDeps({
      fetchImpl: async (url) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.includes(`/api/sessions/teacher_${teacherA.id}`) && !url.includes("/start")) {
          return jsonRes({}, 404);
        }
        return jsonRes({ ok: true });
      },
    });
    const res = await handleWahaSessionRequest(
      makeReq({ action: "START", teacher_id: "FAKE_TEACHER_ID" }),
      deps
    );
    assert.equal(res.status, 200);
    assert.equal(dbWrites.length > 0, true);
    assert.equal(dbWrites[0].payload.teacher_id, teacherA.id);
    assert.notEqual(dbWrites[0].payload.teacher_id, "FAKE_TEACHER_ID");
  });

  test("4. Fake session_name in body is completely ignored", async () => {
    const calledUrls = [];
    const { deps } = createDeps({
      fetchImpl: async (url) => {
        calledUrls.push(url);
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.includes(`/api/sessions/teacher_${teacherA.id}`) && !url.includes("/start")) {
          return jsonRes({}, 404);
        }
        return jsonRes({ ok: true });
      },
    });
    const res = await handleWahaSessionRequest(
      makeReq({ action: "START", session_name: "FAKE_SESSION_NAME" }),
      deps
    );
    const json = await res.json();
    assert.equal(res.status, 200);
    assert.equal(json.session_name, `teacher_${teacherA.id}`);
    assert.equal(calledUrls.some((u) => u.includes("FAKE_SESSION_NAME")), false);
  });

  test("5. sessionName is ALWAYS derived from JWT user.id (teacher_${user.id})", async () => {
    const { deps } = createDeps({
      fetchImpl: async (url) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) return jsonRes({}, 404);
        return jsonRes({ ok: true });
      },
    });
    const res = await handleWahaSessionRequest(makeReq({ action: "START" }), deps);
    const json = await res.json();
    assert.equal(json.session_name, `teacher_${teacherA.id}`);
  });

  test("6. START does NOT allow controlling another teacher's session", async () => {
    const calledUrls = [];
    const { deps, dbWrites } = createDeps({
      fetchImpl: async (url) => {
        calledUrls.push(url);
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) return jsonRes({}, 404);
        return jsonRes({ ok: true });
      },
    });
    await handleWahaSessionRequest(
      makeReq({ action: "START", teacher_id: teacherB.id }),
      deps
    );
    assert.equal(dbWrites[0].payload.teacher_id, teacherA.id);
    assert.equal(calledUrls.some((u) => u.includes(teacherB.id)), false);
  });

  test("7. LOGOUT and REINIT_AFTER_CONFIRMATION do NOT allow controlling another teacher's session", async () => {
    const logoutUrls = [];
    const { deps } = createDeps({
      fetchImpl: async (url) => {
        if (url.includes("/logout")) logoutUrls.push(url);
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({ status: "STOPPED", config: { webhooks: [{ url: `${SUPABASE_URL}/functions/v1/waha-webhook`, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } }] } });
        }
        return jsonRes({ ok: true });
      },
    });

    await handleWahaSessionRequest(
      makeReq({ action: "LOGOUT", teacher_id: teacherB.id }),
      deps
    );
    await handleWahaSessionRequest(
      makeReq({ action: "REINIT_AFTER_CONFIRMATION", confirm_logout: true, teacher_id: teacherB.id }),
      deps
    );

    assert.equal(logoutUrls.length, 2);
    for (const url of logoutUrls) {
      assert.equal(url.includes(`teacher_${teacherA.id}`), true);
      assert.equal(url.includes(teacherB.id), false);
    }
  });

  test("8. WAHA network failure -> sanitized error message without leaking secrets", async () => {
    const { deps } = createDeps({
      fetchImpl: async (url) => {
        if (url.endsWith("/api/version") || url.endsWith("/api/server/version")) {
          throw new Error("version probe error");
        }
        throw new Error(
          `Fatal network error connecting to WAHA with key ${WAHA_API_KEY} and ${SUPABASE_SERVICE_ROLE_KEY}`
        );
      },
    });
    const res = await handleWahaSessionRequest(makeReq({ action: "START" }), deps);
    const json = await res.json();
    assert.equal(res.status, 502);
    assert.equal(json.message, "تعذر بدء ربط واتساب");
    const jsonStr = JSON.stringify(json);
    assert.equal(jsonStr.includes(WAHA_API_KEY), false);
    assert.equal(jsonStr.includes(SUPABASE_SERVICE_ROLE_KEY), false);
  });

  test("9. Service Role is used ONLY for DB write operations", async () => {
    const { deps, dbWrites } = createDeps({
      fetchImpl: async (url) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) return jsonRes({}, 404);
        return jsonRes({ ok: true });
      },
    });
    await handleWahaSessionRequest(makeReq({ action: "START" }), deps);
    assert.equal(dbWrites[0].role, "service_role");
  });

  test("10. QR data is returned transiently and NOT stored in DB payload", async () => {
    const { deps, dbWrites } = createDeps({
      fetchImpl: async (url) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) return jsonRes({}, 404);
        if (url.includes("/auth/qr")) {
          return jsonRes({ mimetype: "image/png", data: "BASE64_QR_DATA_SAMPLE" });
        }
        return jsonRes({ ok: true });
      },
    });
    const res = await handleWahaSessionRequest(makeReq({ action: "START" }), deps);
    const json = await res.json();
    assert.equal(json.qr.data, "BASE64_QR_DATA_SAMPLE");
    assert.equal(dbWrites[0].payload.qr, undefined);
    assert.equal(dbWrites[0].payload.data, undefined);
    assert.equal(dbWrites[0].payload.status, "SCAN_QR_CODE");
  });

  test("11. QR raw data and secrets are redacted from logs", async () => {
    const sensitiveQr = "data:image/png;base64,SENSITIVE_BASE64_QR_PAYLOAD_123456789";
    const { deps, logs } = createDeps({
      fetchImpl: async (url) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes(
            {
              status: "FAILED",
              error: `Bad key ${WAHA_API_KEY} hmac ${WAHA_WEBHOOK_SECRET}`,
              qr: sensitiveQr,
            },
            200
          );
        }
        if (url.includes("/restart")) {
          return jsonRes(
            {
              message: `Restart failed Bearer my-secret-jwt-token-999`,
              qr: sensitiveQr,
            },
            422
          );
        }
        return jsonRes({ ok: true });
      },
    });
    await handleWahaSessionRequest(makeReq({ action: "START" }), deps);
    const combinedLogs = logs.join(" ");
    assert.equal(combinedLogs.includes("SENSITIVE_BASE64_QR_PAYLOAD_123456789"), false);
    assert.equal(combinedLogs.includes(WAHA_API_KEY), false);
    assert.equal(combinedLogs.includes(WAHA_WEBHOOK_SECRET), false);
    assert.equal(combinedLogs.includes("my-secret-jwt-token-999"), false);
  });

  test("12. WORKING status from WAHA -> returns CONNECTED & DB status CONNECTED cleanly", async () => {
    const correctWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    const { deps, dbWrites } = createDeps({
      fetchImpl: async (url) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({
            status: "WORKING",
            me: { id: "201275422069@c.us" },
            config: {
              webhooks: [
                { url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } },
              ],
            },
          });
        }
        return jsonRes({ ok: true });
      },
    });
    const res = await handleWahaSessionRequest(makeReq({ action: "START" }), deps);
    const json = await res.json();
    assert.equal(res.status, 200);
    assert.equal(json.status, "CONNECTED");
    assert.equal(json.raw_session_status, "WORKING");
    assert.equal(json.waha_version, "2026.2.1");
    assert.equal(json.waha_engine, "NOWEB");
    assert.equal(dbWrites[0].payload.status, "CONNECTED");
  });

  test("13. me.id is parsed to extract clean WhatsApp phone number only", async () => {
    const correctWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    const { deps, dbWrites } = createDeps({
      fetchImpl: async (url) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "WEBJS" });
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({
            status: "WORKING",
            me: { id: "201275422069@c.us" },
            config: {
              webjs: { tagsEventsOn: true },
              webhooks: [
                { url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } },
              ],
            },
          });
        }
        return jsonRes({ ok: true });
      },
    });
    const res = await handleWahaSessionRequest(makeReq({ action: "START" }), deps);
    const json = await res.json();
    assert.equal(json.connected_phone, "201275422069");
    assert.equal(dbWrites[0].payload.connected_phone, "201275422069");
  });

  test("14. LOGOUT action -> DB status DISCONNECTED with null phone", async () => {
    const { deps, dbWrites } = createDeps({
      fetchImpl: async () => jsonRes({ ok: true }),
    });
    const res = await handleWahaSessionRequest(makeReq({ action: "LOGOUT" }), deps);
    const json = await res.json();
    assert.equal(json.status, "DISCONNECTED");
    assert.equal(dbWrites[0].payload.status, "DISCONNECTED");
    assert.equal(dbWrites[0].payload.connected_phone, null);
  });

  test("15. No sensitive keys or secrets leaked in response payload", async () => {
    const { deps } = createDeps({
      fetchImpl: async (url) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) return jsonRes({}, 404);
        return jsonRes({ ok: true });
      },
    });
    const res = await handleWahaSessionRequest(makeReq({ action: "START" }), deps);
    const bodyStr = await res.text();
    assert.equal(bodyStr.includes(SUPABASE_SERVICE_ROLE_KEY), false);
    assert.equal(bodyStr.includes(WAHA_API_KEY), false);
    assert.equal(bodyStr.includes(WAHA_WEBHOOK_SECRET), false);
    assert.equal(bodyStr.includes(SUPABASE_ANON_KEY), false);
  });

  test("16. TEST_WAHA_CONNECTION checks /api/sessions/{sessionName} and /api/version with X-Api-Key", async () => {
    const calledUrls = [];
    let capturedHeaders = null;
    const { deps } = createDeps({
      fetchImpl: async (url, options) => {
        calledUrls.push(url);
        if (url.includes(`/api/sessions/teacher_${teacherA.id}`)) {
          capturedHeaders = options.headers;
          return jsonRes({
            status: "WORKING",
            engine: { engine: "NOWEB" },
            config: {
              webhooks: [
                { url: `${SUPABASE_URL}/functions/v1/waha-webhook`, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } },
              ],
            },
            me: { id: "201012345678@c.us" },
          });
        }
        if (url.endsWith("/api/version")) {
          return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        }
        return jsonRes({}, 404);
      },
    });
    const res = await handleWahaSessionRequest(
      makeReq({ action: "TEST_WAHA_CONNECTION" }),
      deps
    );
    const json = await res.json();
    assert.equal(calledUrls.includes(`${WAHA_BASE_URL}/api/sessions/teacher_${teacherA.id}`), true);
    assert.equal(calledUrls.includes(`${WAHA_BASE_URL}/api/version`), true);
    assert.equal(capturedHeaders["X-Api-Key"], WAHA_API_KEY);
    assert.equal(res.status, 200);
    assert.equal(json.success, true);
    assert.equal(json.reachable, true, JSON.stringify(json));
    assert.equal(json.status, 200);
    assert.equal(json.raw_session_status, "WORKING");
    assert.equal(json.waha_version, "2026.2.1");
    assert.equal(json.waha_engine, "NOWEB");
  });

  test("16b. TEST_WAHA_CONNECTION repairs old WEBJS webhook config and enables message.ack without deleting other webhooks", async () => {
    const managedWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    const otherWebhookUrl = "https://example.com/other-webhook";
    const originalConfig = {
      metadata: { keep: "teacher-metadata" },
      webjs: { tagsEventsOn: false, otherOption: true },
      webhooks: [
        {
          url: managedWebhookUrl,
          events: ["message", "session.status"],
          hmac: { key: WAHA_WEBHOOK_SECRET },
        },
        {
          url: otherWebhookUrl,
          events: ["message.reaction"],
          hmac: { key: "other-hook-secret" },
        },
      ],
    };
    let updatedConfig = null;
    let putCount = 0;
    const { deps } = createDeps({
      fetchImpl: async (url, options) => {
        if (url.endsWith("/api/version")) {
          return jsonRes({ version: "2026.2.1", engine: "WEBJS" });
        }
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`) && options?.method === "PUT") {
          putCount += 1;
          updatedConfig = JSON.parse(options.body).config;
          return jsonRes({ ok: true });
        }
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({
            status: "WORKING",
            engine: { engine: "WEBJS" },
            config: updatedConfig || originalConfig,
            me: { id: "201012345678@c.us" },
          });
        }
        return jsonRes({ ok: true });
      },
    });

    const res = await handleWahaSessionRequest(
      makeReq({ action: "TEST_WAHA_CONNECTION" }),
      deps
    );
    const json = await res.json();
    assert.equal(res.status, 200);
    assert.equal(json.success, true);
    assert.equal(json.webhook_sync_attempted, true, JSON.stringify(json));
    assert.equal(json.webhook_configured, true);
    assert.equal(json.webhook_sync_error, null);
    assert.equal(putCount, 1);

    assert.equal(updatedConfig.metadata.keep, "teacher-metadata");
    assert.equal(updatedConfig.webjs.tagsEventsOn, true);
    assert.equal(updatedConfig.webjs.otherOption, true);
    assert.equal(updatedConfig.webhooks.length, 2);

    const managed = updatedConfig.webhooks.find((hook) => hook.url === managedWebhookUrl);
    assert.ok(managed);
    assert.deepEqual(
      [...managed.events].sort(),
      ["message", "message.ack", "session.status"].sort()
    );
    assert.equal(managed.hmac.key, WAHA_WEBHOOK_SECRET);

    const unrelated = updatedConfig.webhooks.find((hook) => hook.url === otherWebhookUrl);
    assert.ok(unrelated);
    assert.deepEqual(unrelated.events, ["message.reaction"]);
    assert.equal(unrelated.hmac.key, "other-hook-secret");
  });

  test("17. REQUEST_PAIRING_CODE success scenario on SCAN_QR_CODE", async () => {
    const correctWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    let pairingBody = null;
    const { deps } = createDeps({
      fetchImpl: async (url, options) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({
            status: "SCAN_QR_CODE",
            config: {
              webhooks: [
                { url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } },
              ],
            },
          });
        }
        if (url.includes("/auth/request-code")) {
          pairingBody = JSON.parse(options.body);
          return jsonRes({ code: "ABCD-ABCD" });
        }
        return jsonRes({ ok: true });
      },
    });
    const res = await handleWahaSessionRequest(
      makeReq({ action: "REQUEST_PAIRING_CODE", phoneNumber: "01012345678" }),
      deps
    );
    const json = await res.json();
    assert.equal(res.status, 200);
    assert.equal(json.success, true);
    assert.equal(json.code, "ABCD-ABCD");
    assert.equal(pairingBody.phoneNumber, "201012345678");
  });

  test("17b. REQUEST_PAIRING_CODE already WORKING -> returns CONNECTED immediately without request-code", async () => {
    const correctWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    let requestCodeCalled = false;
    const { deps, dbWrites } = createDeps({
      fetchImpl: async (url) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({
            status: "WORKING",
            me: { id: "201099999999@c.us" },
            config: {
              webhooks: [
                { url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } },
              ],
            },
          });
        }
        if (url.includes("/request-code")) {
          requestCodeCalled = true;
        }
        return jsonRes({ ok: true });
      },
    });
    const res = await handleWahaSessionRequest(
      makeReq({ action: "REQUEST_PAIRING_CODE", phoneNumber: "201012345678" }),
      deps
    );
    const json = await res.json();
    assert.equal(res.status, 200);
    assert.equal(json.alreadyConnected, true);
    assert.equal(json.status, "CONNECTED");
    assert.equal(json.connected_phone, "201099999999");
    assert.equal(requestCodeCalled, false);
    assert.equal(dbWrites[0].payload.status, "CONNECTED");
  });

  test("17bb. REQUEST_PAIRING_CODE connected session fails closed when DB state write fails", async () => {
    const correctWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    let requestCodeCalled = false;
    const { deps } = createDeps({
      upsertSession: async () => ({ error: { message: "DB unavailable" } }),
      fetchImpl: async (url) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({
            status: "WORKING",
            me: { id: "201099999999@c.us" },
            config: {
              webhooks: [
                { url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } },
              ],
            },
          });
        }
        if (url.includes("/request-code")) requestCodeCalled = true;
        return jsonRes({ ok: true });
      },
    });
    const res = await handleWahaSessionRequest(
      makeReq({ action: "REQUEST_PAIRING_CODE", phoneNumber: "201012345678" }),
      deps
    );
    const body = await res.json();
    assert.equal(res.status, 500);
    assert.equal(body.success, false);
    assert.match(body.message, /قاعدة البيانات/);
    assert.equal(requestCodeCalled, false);
  });

  test("17c. REQUEST_PAIRING_CODE STOPPED session -> starts session, polls to SCAN_QR_CODE, then requests code", async () => {
    const correctWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    let started = false;
    let requestCodeCalled = false;
    const { deps } = createDeps({
      fetchImpl: async (url) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}/start`)) {
          started = true;
          return jsonRes({ status: "STARTING" });
        }
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({
            status: started ? "SCAN_QR_CODE" : "STOPPED",
            config: {
              webhooks: [
                { url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } },
              ],
            },
          });
        }
        if (url.includes("/auth/request-code")) {
          requestCodeCalled = true;
          return jsonRes({ code: "WXYZ-1234" });
        }
        return jsonRes({ ok: true });
      },
    });
    const res = await handleWahaSessionRequest(
      makeReq({ action: "REQUEST_PAIRING_CODE", phoneNumber: "201012345678" }),
      deps
    );
    const json = await res.json();
    assert.equal(res.status, 200);
    assert.equal(json.success, true);
    assert.equal(json.code, "WXYZ-1234");
    assert.equal(started, true);
    assert.equal(requestCodeCalled, true);
  });

  test("18. REQUEST_PAIRING_CODE missing phoneNumber -> 400", async () => {
    const { deps } = createDeps();
    const res = await handleWahaSessionRequest(
      makeReq({ action: "REQUEST_PAIRING_CODE" }),
      deps
    );
    const json = await res.json();
    assert.equal(res.status, 400);
    assert.equal(json.success, false);
  });

  test("19. REQUEST_PAIRING_CODE WAHA 500 error -> exposes waha_http_status 500 and sanitized body", async () => {
    const correctWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    const { deps } = createDeps({
      fetchImpl: async (url) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({
            status: "SCAN_QR_CODE",
            config: {
              webhooks: [
                { url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } },
              ],
            },
          });
        }
        if (url.includes("/auth/request-code")) {
          return jsonRes({ error: "Internal Server Error" }, 500);
        }
        return jsonRes({ ok: true });
      },
    });
    const res = await handleWahaSessionRequest(
      makeReq({ action: "REQUEST_PAIRING_CODE", phoneNumber: "201012345678" }),
      deps
    );
    const json = await res.json();
    assert.equal(res.status, 502);
    assert.equal(json.waha_http_status, 500);
    assert.equal(json.waha_response.error, "Internal Server Error");
  });

  test("20. Existing session with missing webhook preserves existing non-webhook config during PUT", async () => {
    const correctWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    let putPayload = null;
    let updated = false;
    const { deps } = createDeps({
      fetchImpl: async (url, options) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`) && (!options || options.method === "GET")) {
          return jsonRes({
            status: "WORKING",
            config: updated
              ? {
                  metadata: { teacher_tag: "preserve-me" },
                  webhooks: [
                    { url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } },
                  ],
                }
              : { metadata: { teacher_tag: "preserve-me" } },
            me: { id: "201012345678@c.us" },
          });
        }
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`) && options?.method === "PUT") {
          updated = true;
          putPayload = JSON.parse(options.body);
          return jsonRes({ ok: true });
        }
        return jsonRes({ ok: true });
      },
    });
    const res = await handleWahaSessionRequest(makeReq({ action: "START" }), deps);
    assert.equal(res.status, 200);
    assert.ok(putPayload);
    assert.equal(putPayload.config.metadata.teacher_tag, "preserve-me");
    assert.equal(putPayload.config.webhooks[0].hmac.key, WAHA_WEBHOOK_SECRET);
  });

  test("21. Existing WORKING session with correct webhook -> no unnecessary PUT, no duplicate session", async () => {
    let putCalled = false;
    let createCalled = false;
    const correctWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    const { deps } = createDeps({
      fetchImpl: async (url, options) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.endsWith("/api/sessions") && options?.method === "POST") createCalled = true;
        if (options?.method === "PUT") putCalled = true;
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({
            status: "WORKING",
            config: {
              webhooks: [{ url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } }],
            },
            me: { id: "201012345678@c.us" },
          });
        }
        return jsonRes({ ok: true });
      },
    });
    const res = await handleWahaSessionRequest(makeReq({ action: "START" }), deps);
    assert.equal(res.status, 200);
    assert.equal(putCalled, false);
    assert.equal(createCalled, false);
  });

  test("22. Missing WAHA_WEBHOOK_SECRET -> fails safely (500)", async () => {
    const { deps } = createDeps({ wahaWebhookSecret: "" });
    const res = await handleWahaSessionRequest(makeReq({ action: "START" }), deps);
    const json = await res.json();
    assert.equal(res.status, 500);
    assert.match(json.message, /WAHA_WEBHOOK_SECRET is not configured/);
  });

  test("23. New session (404) -> created once with webhook config (no duplicate POST)", async () => {
    const postPayloads = [];
    const { deps } = createDeps({
      fetchImpl: async (url, options) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`) && (!options || options.method === "GET")) {
          return jsonRes({}, 404);
        }
        if (url.endsWith("/api/sessions") && options?.method === "POST") {
          postPayloads.push(JSON.parse(options.body));
          return jsonRes({ name: `teacher_${teacherA.id}`, status: "STOPPED" }, 201);
        }
        return jsonRes({ ok: true });
      },
    });
    const res = await handleWahaSessionRequest(makeReq({ action: "START" }), deps);
    assert.equal(res.status, 200);
    assert.equal(postPayloads.length, 1);
    assert.equal(postPayloads[0].name, `teacher_${teacherA.id}`);
    assert.equal(postPayloads[0].start, false);
    assert.equal(postPayloads[0].config.webhooks[0].hmac.key, WAHA_WEBHOOK_SECRET);
  });

  test("24. Preserve existing WORKING session: zero LOGOUT, zero DELETE, zero START", async () => {
    let logoutCalled = false;
    let deleteCalled = false;
    let startCalled = false;
    const correctWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    const { deps } = createDeps({
      fetchImpl: async (url, options) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.includes("/logout")) logoutCalled = true;
        if (options?.method === "DELETE") deleteCalled = true;
        if (url.includes("/start")) startCalled = true;
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({
            status: "WORKING",
            config: {
              webhooks: [{ url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } }],
            },
            me: { id: "201012345678@c.us" },
          });
        }
        return jsonRes({ ok: true });
      },
    });
    const res = await handleWahaSessionRequest(makeReq({ action: "START" }), deps);
    const json = await res.json();
    assert.equal(res.status, 200);
    assert.equal(json.connected_phone, "201012345678");
    assert.equal(logoutCalled, false);
    assert.equal(deleteCalled, false);
    assert.equal(startCalled, false);
  });

  // =========================================================================
  // New Phase 1, 2 & 3 Scenarios Requested by User
  // =========================================================================

  test("25. Phase 1: STARTING status is preserved cleanly (neither collapsed to STOPPED nor error)", async () => {
    const correctWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    let startCalled = false;
    let logoutCalled = false;
    const { deps } = createDeps({
      fetchImpl: async (url) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.includes("/start")) startCalled = true;
        if (url.includes("/logout")) logoutCalled = true;
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({
            status: "STARTING",
            engine: { engine: "NOWEB", state: "STARTING" },
            config: {
              webhooks: [{ url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } }],
            },
          });
        }
        return jsonRes({ ok: true });
      },
    });

    const startRes = await handleWahaSessionRequest(makeReq({ action: "START" }), deps);
    const startJson = await startRes.json();
    assert.equal(startRes.status, 200);
    assert.equal(startJson.success, true);
    assert.equal(startJson.status, "STARTING");
    assert.equal(startJson.session_status, "STARTING");
    assert.equal(startJson.raw_session_status, "STARTING");
    assert.equal(startCalled, false);
    assert.equal(logoutCalled, false);

    const testRes = await handleWahaSessionRequest(makeReq({ action: "TEST_WAHA_CONNECTION" }), deps);
    const testJson = await testRes.json();
    assert.equal(testJson.session_status, "STARTING");
    assert.equal(testJson.raw_session_status, "STARTING");
  });

  test("26. Phase 1: Extracts FAILED payload.data, failure_reason, engine (WEBJS), and version cleanly", async () => {
    const { deps, logs } = createDeps({
      fetchImpl: async (url) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.3.0-plus", engine: "WEBJS" });
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({
            status: "FAILED",
            engine: { engine: "WEBJS", state: "CONFLICT" },
            payload: { status: "FAILED", data: { reason: "Stream conflict 440 - device logged out" } },
          });
        }
        return jsonRes({ ok: true });
      },
    });

    const res = await handleWahaSessionRequest(makeReq({ action: "TEST_WAHA_CONNECTION" }), deps);
    const json = await res.json();
    assert.equal(res.status, 200);
    assert.equal(json.session_status, "FAILED");
    assert.equal(json.raw_session_status, "FAILED");
    assert.equal(json.waha_version, "2026.3.0-plus");
    assert.equal(json.waha_engine, "WEBJS");
    assert.equal(json.requires_reauth, true);
    assert.equal(json.next_action, "CONFIRM_LOGOUT_AND_START");
    assert.match(json.diagnostic.failure_reason, /Stream conflict 440/);
    assert.equal(json.diagnostic.payload_data.reason, "Stream conflict 440 - device logged out");
    assert.equal(logs.some((l) => l.includes("WAHA_DIAG") && l.includes("FAILED")), true);
  });

  test("27. Phase 2: FAILED session -> executes ONE /restart -> recovers to WORKING without logout/delete", async () => {
    const correctWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    let restartCount = 0;
    let logoutCalled = false;
    let deleteCalled = false;
    let startCalled = false;
    let restarted = false;

    const { deps, dbWrites } = createDeps({
      fetchImpl: async (url, options) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.includes("/logout")) logoutCalled = true;
        if (options?.method === "DELETE") deleteCalled = true;
        if (url.endsWith("/start")) startCalled = true;
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}/restart`)) {
          restartCount++;
          restarted = true;
          return jsonRes({ status: "WORKING", me: { id: "201055566677@c.us" } });
        }
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({
            status: restarted ? "WORKING" : "FAILED",
            me: restarted ? { id: "201055566677@c.us" } : null,
            config: {
              webhooks: [{ url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } }],
            },
          });
        }
        return jsonRes({ ok: true });
      },
    });

    const res = await handleWahaSessionRequest(makeReq({ action: "START" }), deps);
    const json = await res.json();
    assert.equal(res.status, 200);
    assert.equal(json.success, true);
    assert.equal(json.status, "CONNECTED");
    assert.equal(json.restart_attempted, true);
    assert.equal(json.restart_succeeded, true);
    assert.equal(json.connected_phone, "201055566677");
    assert.equal(restartCount, 1);
    assert.equal(startCalled, false);
    assert.equal(logoutCalled, false);
    assert.equal(deleteCalled, false);
    assert.equal(dbWrites[0].payload.status, "CONNECTED");
  });

  test("28. Phase 2: FAILED session -> /restart transitions to STARTING -> then SCAN_QR_CODE cleanly", async () => {
    const correctWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    let restartCount = 0;
    let pollStage = 0;

    const { deps } = createDeps({
      fetchImpl: async (url) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}/restart`)) {
          restartCount++;
          pollStage = 1;
          return jsonRes({ status: "STARTING" }, 200);
        }
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          if (pollStage === 0) {
            return jsonRes({
              status: "FAILED",
              config: {
                webhooks: [{ url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } }],
              },
            });
          }
          if (pollStage === 1) {
            pollStage = 2;
            return jsonRes({ status: "SCAN_QR_CODE" });
          }
          return jsonRes({ status: "SCAN_QR_CODE" });
        }
        if (url.includes("/auth/qr")) {
          return jsonRes({ mimetype: "image/png", data: "RECOVERED_QR_DATA" });
        }
        return jsonRes({ ok: true });
      },
    });

    const res = await handleWahaSessionRequest(makeReq({ action: "START" }), deps);
    const json = await res.json();
    assert.equal(res.status, 200);
    assert.equal(json.success, true);
    assert.equal(json.status, "SCAN_QR_CODE");
    assert.equal(json.restart_attempted, true);
    assert.equal(json.restart_succeeded, true);
    assert.equal(json.qr.data, "RECOVERED_QR_DATA");
    assert.equal(restartCount, 1);
  });

  test("29. Phase 2: FAILED -> restart stays STARTING -> returns STARTING without treating as error", async () => {
    const correctWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    const { deps } = createDeps({
      fetchImpl: async (url) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}/restart`)) {
          return jsonRes({ status: "STARTING" }, 200);
        }
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({
            status: url.includes("?") ? "STARTING" : "FAILED",
            config: {
              webhooks: [{ url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } }],
            },
          });
        }
        return jsonRes({ ok: true });
      },
    });
    // Use stage counter to return FAILED first, then STARTING on restart poll
    let restarted = false;
    deps.fetchImpl = async (url) => {
      if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
      if (url.endsWith(`/api/sessions/teacher_${teacherA.id}/restart`)) {
        restarted = true;
        return jsonRes({ status: "STARTING" }, 200);
      }
      if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
        return jsonRes({
          status: restarted ? "STARTING" : "FAILED",
          config: {
            webhooks: [{ url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } }],
          },
        });
      }
      return jsonRes({ ok: true });
    };

    const res = await handleWahaSessionRequest(makeReq({ action: "START" }), deps);
    const json = await res.json();
    assert.equal(res.status, 200);
    assert.equal(json.status, "STARTING");
    assert.equal(json.restart_attempted, true);
    assert.equal(json.restart_succeeded, true);
  });

  test("30. Phase 2: FAILED -> restart fails with 422 -> exposes waha_http_status 422, requires_reauth, NO auto-logout/delete", async () => {
    const correctWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    let logoutCalled = false;
    let deleteCalled = false;
    const { deps, logs, dbWrites } = createDeps({
      fetchImpl: async (url, options) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.includes("/logout")) logoutCalled = true;
        if (options?.method === "DELETE") deleteCalled = true;
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}/restart`)) {
          return jsonRes(
            { statusCode: 422, message: "Session cannot restart: bad MAC or logged out" },
            422
          );
        }
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({
            status: "FAILED",
            payload: { status: "FAILED", data: { reason: "logged out on phone" } },
            config: {
              webhooks: [{ url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } }],
            },
          });
        }
        return jsonRes({ ok: true });
      },
    });

    const res = await handleWahaSessionRequest(makeReq({ action: "START" }), deps);
    const json = await res.json();
    assert.equal(res.status, 502);
    assert.equal(json.success, false);
    assert.equal(json.status, "FAILED");
    assert.equal(json.waha_http_status, 422);
    assert.equal(json.restart_attempted, true);
    assert.equal(json.restart_succeeded, false);
    assert.equal(json.requires_reauth, true);
    assert.equal(json.next_action, "CONFIRM_LOGOUT_AND_START");
    assert.equal(json.diagnostic.waha_http_status, 422);
    assert.equal(logoutCalled, false);
    assert.equal(deleteCalled, false);
    assert.equal(dbWrites[0].payload.status, "FAILED");
    assert.equal(logs.some((l) => l.includes('"waha_http_status":422')), true);
  });

  test("31. Phase 2: STOPPED -> START returns 500 -> exposes exact waha_http_status 500 and post-error state", async () => {
    const correctWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    let startErrored = false;
    let logoutCalled = false;
    const { deps, logs } = createDeps({
      fetchImpl: async (url) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "WEBJS" });
        if (url.includes("/logout")) logoutCalled = true;
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}/start`)) {
          startErrored = true;
          return jsonRes({ error: "Chromium crashed on launch" }, 500);
        }
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({
            status: startErrored ? "FAILED" : "STOPPED",
            config: {
              webjs: { tagsEventsOn: true },
              webhooks: [{ url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } }],
            },
          });
        }
        return jsonRes({ ok: true });
      },
    });

    const res = await handleWahaSessionRequest(makeReq({ action: "START" }), deps);
    const json = await res.json();
    assert.equal(res.status, 502);
    assert.equal(json.waha_http_status, 500);
    assert.equal(json.raw_session_status, "FAILED");
    assert.equal(json.waha_engine, "WEBJS");
    assert.equal(json.diagnostic.waha_http_status, 500);
    assert.match(json.diagnostic.failure_reason, /Chromium crashed on launch/);
    assert.equal(logoutCalled, false);
    assert.equal(logs.some((l) => l.includes('"waha_http_status":500')), true);
  });

  test("32. Phase 3: REINIT_AFTER_CONFIRMATION without confirm_logout === true -> rejected 400 with zero logout/delete", async () => {
    let logoutCalled = false;
    let deleteCalled = false;
    const { deps } = createDeps({
      fetchImpl: async (url, options) => {
        if (url.includes("/logout")) logoutCalled = true;
        if (options?.method === "DELETE") deleteCalled = true;
        return jsonRes({ ok: true });
      },
    });

    const res = await handleWahaSessionRequest(
      makeReq({ action: "REINIT_AFTER_CONFIRMATION" }),
      deps
    );
    const json = await res.json();
    assert.equal(res.status, 400);
    assert.equal(json.success, false);
    assert.equal(json.requires_confirmation, true);
    assert.equal(logoutCalled, false);
    assert.equal(deleteCalled, false);
  });

  test("33. Phase 3: REINIT_AFTER_CONFIRMATION with confirm_logout: true -> executes LOGOUT then START preserving config (no DELETE)", async () => {
    const sequence = [];
    let deleteCalled = false;
    const correctWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    const { deps, dbWrites } = createDeps({
      fetchImpl: async (url, options) => {
        if (options?.method === "DELETE") deleteCalled = true;
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}/logout`)) {
          sequence.push("LOGOUT");
          return jsonRes({ status: "STOPPED" });
        }
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}/start`)) {
          sequence.push("START");
          return jsonRes({ status: "SCAN_QR_CODE" });
        }
        if (url.includes("/auth/qr")) {
          sequence.push("GET_QR");
          return jsonRes({ mimetype: "image/png", data: "FRESH_QR_AFTER_REINIT" });
        }
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          sequence.push("GET_SESSION");
          return jsonRes({
            status: sequence.includes("START") ? "SCAN_QR_CODE" : "FAILED",
            config: {
              metadata: { custom_setting: "keep" },
              webhooks: [{ url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } }],
            },
          });
        }
        return jsonRes({ ok: true });
      },
    });

    const res = await handleWahaSessionRequest(
      makeReq({ action: "REINIT_AFTER_CONFIRMATION", confirm_logout: true }),
      deps
    );
    const json = await res.json();
    assert.equal(res.status, 200);
    assert.equal(json.success, true);
    assert.equal(json.reinitialized, true);
    assert.equal(json.status, "SCAN_QR_CODE");
    assert.equal(json.qr.data, "FRESH_QR_AFTER_REINIT");
    assert.equal(deleteCalled, false);
    assert.ok(sequence.indexOf("LOGOUT") < sequence.indexOf("START"));
    assert.ok(sequence.indexOf("START") < sequence.indexOf("GET_QR"));
    assert.equal(dbWrites.some((w) => w.payload.status === "DISCONNECTED"), true);
    assert.equal(dbWrites[dbWrites.length - 1].payload.status, "SCAN_QR_CODE");
  });

  test("34. Phase 2: REQUEST_PAIRING_CODE on FAILED session -> single /restart succeeds to SCAN_QR_CODE -> returns code without auto-logout", async () => {
    const correctWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    let restartCount = 0;
    let logoutCalled = false;
    let deleteCalled = false;
    let restarted = false;

    const { deps } = createDeps({
      fetchImpl: async (url, options) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.includes("/logout")) logoutCalled = true;
        if (options?.method === "DELETE") deleteCalled = true;
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}/restart`)) {
          restartCount++;
          restarted = true;
          return jsonRes({ status: "SCAN_QR_CODE" }, 200);
        }
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({
            status: restarted ? "SCAN_QR_CODE" : "FAILED",
            config: {
              webhooks: [{ url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } }],
            },
          });
        }
        if (url.includes("/auth/request-code")) {
          return jsonRes({ code: "RECOVERED-1234" }, 200);
        }
        return jsonRes({ ok: true });
      },
    });

    const res = await handleWahaSessionRequest(
      makeReq({ action: "REQUEST_PAIRING_CODE", phoneNumber: "01012345678" }),
      deps
    );
    const json = await res.json();
    assert.equal(res.status, 200);
    assert.equal(json.success, true);
    assert.equal(json.code, "RECOVERED-1234");
    assert.equal(json.restart_attempted, true);
    assert.equal(json.restart_succeeded, true);
    assert.equal(restartCount, 1);
    assert.equal(logoutCalled, false);
    assert.equal(deleteCalled, false);
  });

  test("35. Phase 2: REQUEST_PAIRING_CODE on FAILED session -> /restart returns 500 -> returns diagnostics + requires_reauth without auto-logout", async () => {
    const correctWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    let logoutCalled = false;
    let deleteCalled = false;

    const { deps } = createDeps({
      fetchImpl: async (url, options) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.includes("/logout")) logoutCalled = true;
        if (options?.method === "DELETE") deleteCalled = true;
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}/restart`)) {
          return jsonRes({ message: "WAHA internal error during restart" }, 500);
        }
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({
            status: "FAILED",
            config: {
              webhooks: [{ url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } }],
            },
          });
        }
        return jsonRes({ ok: true });
      },
    });

    const res = await handleWahaSessionRequest(
      makeReq({ action: "REQUEST_PAIRING_CODE", phoneNumber: "01012345678" }),
      deps
    );
    const json = await res.json();
    assert.equal(res.status, 502);
    assert.equal(json.success, false);
    assert.equal(json.waha_http_status, 500);
    assert.equal(json.restart_attempted, true);
    assert.equal(json.restart_succeeded, false);
    assert.equal(json.requires_reauth, true);
    assert.equal(json.next_action, "CONFIRM_LOGOUT_AND_START");
    assert.equal(logoutCalled, false);
    assert.equal(deleteCalled, false);
  });

  test("36. PASSKEY_REQUIRED & PASSKEY_CONFIRMATION_REQUIRED -> preserved cleanly without /start, /logout, or DELETE", async () => {
    const correctWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    for (const passkeyState of ["PASSKEY_REQUIRED", "PASSKEY_CONFIRMATION_REQUIRED"]) {
      let startCalled = false;
      let restartCalled = false;
      let logoutCalled = false;
      let deleteCalled = false;
      const { deps, dbWrites } = createDeps({
        fetchImpl: async (url, options) => {
          if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
          if (url.endsWith("/start")) startCalled = true;
          if (url.endsWith("/restart")) restartCalled = true;
          if (url.endsWith("/logout")) logoutCalled = true;
          if (options?.method === "DELETE") deleteCalled = true;
          if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
            return jsonRes({
              name: `teacher_${teacherA.id}`,
              status: passkeyState,
              config: {
                webhooks: [{ url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } }],
              },
            });
          }
          return jsonRes({ ok: true });
        },
      });

      const testRes = await handleWahaSessionRequest(
        makeReq({ action: "TEST_WAHA_CONNECTION" }),
        deps
      );
      const testJson = await testRes.json();
      assert.equal(testRes.status, 200);
      assert.equal(testJson.session_status, passkeyState);
      assert.equal(testJson.raw_session_status, passkeyState);
      assert.equal(testJson.whatsapp_connected, false);
      assert.equal(testJson.requires_reauth, false);
      assert.equal(testJson.next_action, "COMPLETE_PASSKEY_IN_WHATSAPP");

      const startRes = await handleWahaSessionRequest(makeReq({ action: "START" }), deps);
      const startJson = await startRes.json();
      assert.equal(startRes.status, 200);
      assert.equal(startJson.success, true);
      assert.equal(startJson.status, passkeyState);
      assert.equal(startJson.session_status, passkeyState);
      assert.equal(startJson.requires_passkey, true);
      assert.equal(startJson.requires_reauth, false);
      assert.equal(dbWrites[0].payload.status, "SCAN_QR_CODE");

      const pairRes = await handleWahaSessionRequest(
        makeReq({ action: "REQUEST_PAIRING_CODE", phoneNumber: "01012345678" }),
        deps
      );
      const pairJson = await pairRes.json();
      assert.equal(pairRes.status, 200);
      assert.equal(pairJson.session_status, passkeyState);
      assert.equal(pairJson.requires_passkey, true);

      assert.equal(startCalled, false);
      assert.equal(restartCalled, false);
      assert.equal(logoutCalled, false);
      assert.equal(deleteCalled, false);
    }
  });

  test("37. NOT_FOUND state in TEST_WAHA_CONNECTION -> preserved cleanly without converting to CONNECTED or FAILED", async () => {
    const { deps } = createDeps({
      fetchImpl: async (url) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({ message: "Session not found" }, 404);
        }
        return jsonRes({ ok: true });
      },
    });
    const res = await handleWahaSessionRequest(
      makeReq({ action: "TEST_WAHA_CONNECTION" }),
      deps
    );
    const json = await res.json();
    assert.equal(res.status, 200);
    assert.equal(json.session_exists, false);
    assert.equal(json.session_status, "NOT_FOUND");
    assert.equal(json.raw_session_status, "NOT_FOUND");
    assert.equal(json.whatsapp_connected, false);
  });

  test("38. Unknown future WAHA status -> NEVER converted to CONNECTED or FAILED across TEST/START/PAIRING", async () => {
    const futureStatus = "FUTURE_TWO_FACTOR_CHALLENGE";
    const correctWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    let startCalled = false;
    let restartCalled = false;
    let logoutCalled = false;
    let deleteCalled = false;

    const { deps, dbWrites } = createDeps({
      fetchImpl: async (url, options) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.endsWith("/start")) startCalled = true;
        if (url.endsWith("/restart")) restartCalled = true;
        if (url.endsWith("/logout")) logoutCalled = true;
        if (options?.method === "DELETE") deleteCalled = true;
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({
            name: `teacher_${teacherA.id}`,
            status: futureStatus,
            me: { id: "201012345678@c.us" },
            config: {
              webhooks: [{ url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } }],
            },
          });
        }
        return jsonRes({ ok: true });
      },
    });

    const testRes = await handleWahaSessionRequest(makeReq({ action: "TEST_WAHA_CONNECTION" }), deps);
    const testJson = await testRes.json();
    assert.equal(testJson.session_status, futureStatus);
    assert.equal(testJson.raw_session_status, futureStatus);
    assert.equal(testJson.whatsapp_connected, false);
    assert.notEqual(testJson.session_status, "CONNECTED");
    assert.notEqual(testJson.session_status, "FAILED");

    const startRes = await handleWahaSessionRequest(makeReq({ action: "START" }), deps);
    const startJson = await startRes.json();
    assert.equal(startRes.status, 200);
    assert.equal(startJson.success, false);
    assert.equal(startJson.status, futureStatus);
    assert.equal(startJson.session_status, futureStatus);
    assert.equal(startJson.raw_session_status, futureStatus);
    assert.equal(startJson.whatsapp_connected, false);
    assert.equal(startJson.requires_reauth, false);
    assert.equal(dbWrites.length, 0);

    const pairRes = await handleWahaSessionRequest(
      makeReq({ action: "REQUEST_PAIRING_CODE", phoneNumber: "01012345678" }),
      deps
    );
    const pairJson = await pairRes.json();
    assert.equal(pairJson.status, futureStatus);
    assert.equal(pairJson.session_status, futureStatus);
    assert.notEqual(pairJson.status, "CONNECTED");
    assert.notEqual(pairJson.status, "FAILED");

    assert.equal(startCalled, false);
    assert.equal(restartCalled, false);
    assert.equal(logoutCalled, false);
    assert.equal(deleteCalled, false);
  });

  test("39. Ownership mismatch in DB or WAHA payload -> blocked 403 before START/RESTART/LOGOUT", async () => {
    let mutated = false;
    const { deps: dbMismatchDeps } = createDeps({
      getSessionOwner: async () => teacherB.id,
      fetchImpl: async () => {
        mutated = true;
        return jsonRes({ ok: true });
      },
    });
    const res1 = await handleWahaSessionRequest(makeReq({ action: "START" }), dbMismatchDeps);
    assert.equal(res1.status, 403);
    assert.equal(mutated, false);

    const { deps: wahaMismatchDeps } = createDeps({
      fetchImpl: async (url) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({ name: `teacher_${teacherB.id}`, status: "STOPPED" });
        }
        mutated = true;
        return jsonRes({ ok: true });
      },
    });
    const res2 = await handleWahaSessionRequest(makeReq({ action: "START" }), wahaMismatchDeps);
    assert.equal(res2.status, 403);
    assert.equal(mutated, false);
  });

  test("40. Concurrent duplicate RESTART or REINIT_AFTER_CONFIRMATION -> 409 lock for same teacher while isolating other teachers", async () => {
    const correctWebhookUrl = `${SUPABASE_URL}/functions/v1/waha-webhook`;
    const inFlightOperations = new Map();
    let releaseFirst;
    const firstGate = new Promise((resolve) => {
      releaseFirst = resolve;
    });
    let teacherARestarts = 0;
    let teacherBStarts = 0;

    const { deps } = createDeps({
      inFlightOperations,
      fetchImpl: async (url) => {
        if (url.endsWith("/api/version")) return jsonRes({ version: "2026.2.1", engine: "NOWEB" });
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}/restart`)) {
          teacherARestarts++;
          await firstGate;
          return jsonRes({ status: "SCAN_QR_CODE" }, 200);
        }
        if (url.endsWith(`/api/sessions/teacher_${teacherA.id}`)) {
          return jsonRes({
            name: `teacher_${teacherA.id}`,
            status: teacherARestarts > 0 ? "SCAN_QR_CODE" : "FAILED",
            config: {
              webhooks: [{ url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } }],
            },
          });
        }
        if (url.endsWith(`/api/sessions/teacher_${teacherB.id}/start`)) {
          teacherBStarts++;
          return jsonRes({ status: "SCAN_QR_CODE" }, 200);
        }
        if (url.endsWith(`/api/sessions/teacher_${teacherB.id}`)) {
          return jsonRes({
            name: `teacher_${teacherB.id}`,
            status: "STOPPED",
            config: {
              webhooks: [{ url: correctWebhookUrl, events: ["message", "message.ack", "session.status"], hmac: { key: WAHA_WEBHOOK_SECRET } }],
            },
          });
        }
        if (url.includes("/auth/qr")) {
          return jsonRes({ mimetype: "image/png", data: "QR_DATA" });
        }
        return jsonRes({ ok: true });
      },
    });

    // Launch first START (triggers FAILED -> /restart and waits on firstGate)
    const p1 = handleWahaSessionRequest(makeReq({ action: "START" }, "Bearer teacher-a-jwt"), deps);
    await new Promise((r) => setTimeout(r, 15));

    // Concurrent second START AND concurrent REINIT for teacherA must both get 409 without calling restart/logout
    const resDuplicateStart = await handleWahaSessionRequest(
      makeReq({ action: "START" }, "Bearer teacher-a-jwt"),
      deps
    );
    const jsonDupStart = await resDuplicateStart.json();
    assert.equal(resDuplicateStart.status, 409);
    assert.equal(jsonDupStart.operation_in_progress, true);

    const resConcurrentReinit = await handleWahaSessionRequest(
      makeReq({ action: "REINIT_AFTER_CONFIRMATION", confirm_logout: true }, "Bearer teacher-a-jwt"),
      deps
    );
    assert.equal(resConcurrentReinit.status, 409);

    // Concurrent operation for teacherB must NOT be blocked by teacherA's lock!
    const resTeacherB = await handleWahaSessionRequest(
      makeReq({ action: "START" }, "Bearer teacher-b-jwt"),
      deps
    );
    assert.equal(resTeacherB.status, 200);
    assert.equal(teacherBStarts, 1);

    // Release first operation and verify only ONE restart happened and lock is released
    releaseFirst();
    const res1 = await p1;
    assert.equal(res1.status, 200);
    assert.equal(teacherARestarts, 1);
    assert.equal(inFlightOperations.has(`teacher_${teacherA.id}`), false);
  });
});

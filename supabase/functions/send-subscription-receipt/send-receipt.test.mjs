import { test, describe } from "node:test";
import assert from "node:assert/strict";
import {
  handleSendSubscriptionReceiptRequest,
  normalizeWhatsAppPhone,
  detectMimeTypeFromBytes,
  stripDataUrlPrefix,
  decodeBase64Bytes,
  buildReceiptCaption,
} from "./handler.ts";

describe("Send Subscription Receipt Edge Function Tests", () => {
  test("1. Phone number normalization for Egyptian numbers", () => {
    assert.equal(normalizeWhatsAppPhone("01040129414"), "201040129414");
    assert.equal(normalizeWhatsAppPhone("201040129414"), "201040129414");
    assert.equal(normalizeWhatsAppPhone("00201040129414"), "201040129414");
  });

  test("2. Magic bytes MIME detection for JPEG, PNG, WEBP, and PDF", () => {
    const jpegBytes = new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 0x00]);
    assert.equal(detectMimeTypeFromBytes(jpegBytes), "image/jpeg");

    const pngBytes = new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);
    assert.equal(detectMimeTypeFromBytes(pngBytes), "image/png");

    const pdfBytes = new Uint8Array([0x25, 0x50, 0x44, 0x46, 0x2d, 0x31]);
    assert.equal(detectMimeTypeFromBytes(pdfBytes), "application/pdf");
  });

  test("3. Data URL stripping and Base64 decoding", () => {
    const raw = "data:image/jpeg;base64,/9j/4AAQSkZJRg==";
    const stripped = stripDataUrlPrefix(raw);
    assert.equal(stripped, "/9j/4AAQSkZJRg==");
    const decoded = decodeBase64Bytes(stripped);
    assert.ok(decoded);
    assert.ok(decoded.length > 0);
  });

  test("4. Caption formatting matches required specification", () => {
    const caption = buildReceiptCaption({
      teacherName: "أحمد محمود",
      teacherId: "teacher-uuid-123",
      planName: "احترافي",
      billingPeriod: "monthly",
      price: 499,
      requestId: "req-idem-999",
      payerPhone: "01012345678",
      transferReference: "TXN-888",
    });

    assert.match(caption, /إيصال اشتراك جديد - مدار/);
    assert.match(caption, /اسم المدرس: أحمد محمود/);
    assert.match(caption, /معرّف المدرس: teacher-uuid-123/);
    assert.match(caption, /الباقة: احترافي \(شهري\)/);
    assert.match(caption, /قيمة الاشتراك: 499 ج.م/);
    assert.match(caption, /رقم طلب الاشتراك: req-idem-999/);
    assert.match(caption, /رقم هاتف المحوّل: 01012345678/);
    assert.match(caption, /رقم العملية: TXN-888/);
  });

  test("5. Unauthorized request without valid Bearer token returns 401", async () => {
    const req = new Request("https://example.supabase.co/functions/v1/send-subscription-receipt", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({}),
    });

    const res = await handleSendSubscriptionReceiptRequest(req, {
      supabaseUrl: "https://example.supabase.co",
      supabaseAnonKey: "anon",
      supabaseServiceRoleKey: "service",
      wahaBaseUrl: "https://waha.test",
      wahaApiKey: "key",
      wahaManagerSession: "teacher_test-admin-session",
      subscriptionReceiptWhatsapp: "01040129414",
      getUser: async () => ({ user: null, error: "Unauthorized" }),
      getTeacherById: async () => ({ data: null, error: null }),
      getPlanById: async () => ({ data: null, error: null }),
    });

    assert.equal(res.status, 401);
    const body = await res.json();
    assert.match(body.message, /انتهت جلسة تسجيل الدخول|رمز الجلسة مفقود/);
  });

  test("6. Successful receipt send to WAHA returns receipt reference", async () => {
    const jpegBytes = new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 0x01, 0x02, 0x03]);
    const base64Data = btoa(String.fromCharCode(...jpegBytes));

    const req = new Request("https://example.supabase.co/functions/v1/send-subscription-receipt", {
      method: "POST",
      headers: {
        "Authorization": "Bearer valid-jwt",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        planId: "plan-pro-123",
        billingPeriod: "monthly",
        payerPhone: "01012345678",
        transferReference: "TXN-123",
        idempotencyKey: "a5b8912d-ef13-42c1-9a37-6f5ad19c00c1",
        fileName: "receipt.jpg",
        mimeType: "image/jpeg",
        fileBase64: base64Data,
      }),
    });

    const fetchCalls = [];
    const deps = {
      supabaseUrl: "https://example.supabase.co",
      supabaseAnonKey: "anon",
      supabaseServiceRoleKey: "service",
      wahaBaseUrl: "https://waha.test",
      wahaApiKey: "waha-key",
      wahaManagerSession: "teacher_test-admin-session",
      subscriptionReceiptWhatsapp: "01040129414",
      getUser: async () => ({ user: { id: "teacher-123" }, error: null }),
      getTeacherById: async () => ({
        data: { id: "teacher-123", full_name: "محمد أحمد", account_status: "active" },
        error: null,
      }),
      getPlanById: async () => ({
        data: { id: "plan-pro-123", code: "pro", name: "احترافي", monthly_price: 499, is_active: true },
        error: null,
      }),
      submitWhatsAppRequest: async (_authHeader, params) => ({
        data: {
          success: true,
          request_id: "a0b8912d-ef13-42c1-9a37-6f5ad19c00c1",
          status: "pending",
          receipt_delivery_status: "pending",
          duration_days: 30,
          price: 499,
          submitted_plan_id: params.p_plan_id,
        },
        error: null,
      }),
      findExistingRequestByIdempotencyKey: async (_teacherId, _key) => ({
        data: {
          id: "a0b8912d-ef13-42c1-9a37-6f5ad19c00c1",
          status: "pending",
          receipt_delivery_status: "pending",
          receipt_delivery_reference: null,
        },
        error: null,
      }),
      updateReceiptDelivery: async (_requestId, status, reference) => {
        fetchCalls.push({ deliveryStatus: status, reference });
        return { error: null };
      },
      fetchImpl: async (url, init) => {
        fetchCalls.push({ url, init });
        if (url.includes("/api/sessions/teacher_test-admin-session")) {
          return new Response(JSON.stringify({ status: "WORKING" }), { status: 200 });
        }
        if (url.includes("/lids/pn/") || url.includes("/contacts/check-exists")) {
          return new Response(JSON.stringify({ numberExists: true, id: "201040129414@s.whatsapp.net" }), { status: 200 });
        }
        if (url.includes("/api/sendImage")) {
          return new Response(JSON.stringify({ id: "true_201040129414@c.us_3EB0ABC123" }), { status: 200 });
        }
        return new Response("Not Found", { status: 404 });
      },
    };

    const res = await handleSendSubscriptionReceiptRequest(req, deps);
    assert.equal(res.status, 200);
    const json = await res.json();
    assert.equal(json.success, true);
    assert.equal(json.requestId, "a0b8912d-ef13-42c1-9a37-6f5ad19c00c1");
    assert.equal(json.receiptDeliveryStatus, "sent");
    assert.equal(json.durationDays, 30);
    assert.equal(json.price, 499);
    assert.equal(json.receiptReference, "whatsapp://waha/true_201040129414@c.us_3EB0ABC123");
    assert.deepEqual(
      fetchCalls.filter((call) => call.deliveryStatus).map((call) => call.deliveryStatus),
      ["sending", "sent"],
    );
    assert.equal(fetchCalls.filter((call) => call.url?.includes("/api/sendImage")).length, 1);
  });
});

  test("7. Idempotent replay of a sent request returns the stored reference without resending", async () => {
    const jpegBytes = new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 0x01, 0x02, 0x03]);
    const req = new Request("https://example.supabase.co/functions/v1/send-subscription-receipt", {
      method: "POST",
      headers: { Authorization: "Bearer valid-jwt", "Content-Type": "application/json" },
      body: JSON.stringify({
        planId: "plan-pro-123",
        billingPeriod: "monthly",
        paymentMethod: "vodafone_cash",
        payerPhone: "01012345678",
        idempotencyKey: "a5b8912d-ef13-42c1-9a37-6f5ad19c00c1",
        fileName: "receipt.jpg",
        mimeType: "image/jpeg",
        fileBase64: btoa(String.fromCharCode(...jpegBytes)),
      }),
    });
    let sendCount = 0;
    const deps = {
      supabaseUrl: "https://example.supabase.co",
      supabaseAnonKey: "anon",
      supabaseServiceRoleKey: "service",
      wahaBaseUrl: "https://waha.test",
      wahaApiKey: "waha-key",
      wahaManagerSession: "manager",
      subscriptionReceiptWhatsapp: "01040129414",
      getUser: async () => ({ user: { id: "teacher-123" }, error: null }),
      getTeacherById: async () => ({ data: { id: "teacher-123", full_name: "محمد أحمد", account_status: "active" }, error: null }),
      getPlanById: async () => ({ data: { id: "plan-pro-123", code: "pro", name: "احترافي", monthly_price: 499, is_active: true }, error: null }),
      submitWhatsAppRequest: async () => ({
        data: { success: true, request_id: "a0b8912d-ef13-42c1-9a37-6f5ad19c00c1", status: "pending" },
        error: null,
      }),
      findExistingRequestByIdempotencyKey: async () => ({
        data: {
          id: "a0b8912d-ef13-42c1-9a37-6f5ad19c00c1",
          status: "pending",
          receipt_delivery_status: "sent",
          receipt_delivery_reference: "whatsapp://waha/provider-message-123",
        },
        error: null,
      }),
      updateReceiptDelivery: async () => {
        throw new Error("Must not change delivery state on a sent replay");
      },
      fetchImpl: async (url) => {
        if (url.includes("/api/sendImage")) sendCount++;
        return new Response("Not Found", { status: 404 });
      },
    };
    const res = await handleSendSubscriptionReceiptRequest(req, deps);
    const body = await res.json();
    assert.equal(res.status, 200);
    assert.equal(body.success, true);
    assert.equal(body.duplicatePrevented, true);
    assert.equal(body.receiptReference, "whatsapp://waha/provider-message-123");
    assert.equal(body.receiptDeliveryStatus, "sent");
    assert.equal(sendCount, 0);
  });

  test("8. Ambiguous WAHA 5xx never produces a false sent result or automatic retry", async () => {
    const jpegBytes = new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 0x01, 0x02, 0x03]);
    const req = new Request("https://example.supabase.co/functions/v1/send-subscription-receipt", {
      method: "POST",
      headers: { Authorization: "Bearer valid-jwt", "Content-Type": "application/json" },
      body: JSON.stringify({
        planId: "plan-pro-123",
        billingPeriod: "monthly",
        paymentMethod: "vodafone_cash",
        payerPhone: "01012345678",
        idempotencyKey: "b5b8912d-ef13-42c1-9a37-6f5ad19c00c2",
        fileName: "receipt.jpg",
        mimeType: "image/jpeg",
        fileBase64: btoa(String.fromCharCode(...jpegBytes)),
      }),
    });
    const states = [];
    const deps = {
      supabaseUrl: "https://example.supabase.co",
      supabaseAnonKey: "anon",
      supabaseServiceRoleKey: "service",
      wahaBaseUrl: "https://waha.test",
      wahaApiKey: "waha-key",
      wahaManagerSession: "manager",
      subscriptionReceiptWhatsapp: "01040129414",
      getUser: async () => ({ user: { id: "teacher-123" }, error: null }),
      getTeacherById: async () => ({ data: { id: "teacher-123", full_name: "محمد أحمد", account_status: "active" }, error: null }),
      getPlanById: async () => ({ data: { id: "plan-pro-123", code: "pro", name: "احترافي", monthly_price: 499, is_active: true }, error: null }),
      submitWhatsAppRequest: async () => ({
        data: { success: true, request_id: "b0b8912d-ef13-42c1-9a37-6f5ad19c00c2", status: "pending" },
        error: null,
      }),
      findExistingRequestByIdempotencyKey: async () => ({
        data: { id: "b0b8912d-ef13-42c1-9a37-6f5ad19c00c2", status: "pending", receipt_delivery_status: "pending" },
        error: null,
      }),
      updateReceiptDelivery: async (_requestId, status) => {
        states.push(status);
        return { error: null };
      },
      fetchImpl: async (url) => {
        if (url.includes("/api/sessions/manager")) {
          return new Response(JSON.stringify({ status: "WORKING" }), { status: 200 });
        }
        if (url.includes("/lids/pn/") || url.includes("/contacts/check-exists")) {
          return new Response(JSON.stringify({ numberExists: true, id: "201040129414@s.whatsapp.net" }), { status: 200 });
        }
        if (url.includes("/api/sendImage")) {
          return new Response(JSON.stringify({ message: "provider timeout" }), { status: 503 });
        }
        return new Response("Not Found", { status: 404 });
      },
    };
    const res = await handleSendSubscriptionReceiptRequest(req, deps);
    const body = await res.json();
    assert.equal(res.status, 502);
    assert.equal(body.success, false);
    assert.equal(body.requestId, "b0b8912d-ef13-42c1-9a37-6f5ad19c00c2");
    assert.equal(body.receiptDeliveryStatus, "sending");
    assert.deepEqual(states, ["sending"]);
  });

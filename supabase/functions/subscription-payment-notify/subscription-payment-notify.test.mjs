import { test } from "node:test";
import assert from "node:assert/strict";
import { extractProviderMessageId, resolveIndependentReceiptAction } from "./handler.ts";

test("independent WhatsApp receipt already sent returns its persisted reference", () => {
  assert.deepEqual(
    resolveIndependentReceiptAction("sent", "whatsapp://waha/msg-123"),
    { kind: "already_sent", reference: "whatsapp://waha/msg-123" },
  );
});

test("independent WhatsApp receipt in progress is not resent by the legacy Storage endpoint", () => {
  assert.deepEqual(resolveIndependentReceiptAction("sending", null), { kind: "in_progress" });
});

test("pending or failed independent requests must use the direct receipt submit workflow", () => {
  assert.deepEqual(resolveIndependentReceiptAction("pending", null), { kind: "use_direct_submission" });
  assert.deepEqual(resolveIndependentReceiptAction("failed", null), { kind: "use_direct_submission" });
});

test("WAHA message identifiers are extracted without fabricating a fallback ID", () => {
  assert.equal(extractProviderMessageId({ id: "message-1" }), "message-1");
  assert.equal(extractProviderMessageId({ id: { _serialized: "serialized-1" } }), "serialized-1");
  assert.equal(extractProviderMessageId({ messageId: "message-2" }), "message-2");
  assert.equal(extractProviderMessageId({ ok: true }), null);
});

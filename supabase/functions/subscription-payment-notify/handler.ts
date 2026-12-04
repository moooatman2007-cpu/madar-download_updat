export type IndependentReceiptAction =
  | { kind: "already_sent"; reference: string }
  | { kind: "in_progress" }
  | { kind: "use_direct_submission" };

export function resolveIndependentReceiptAction(
  rawStatus: unknown,
  rawReference: unknown,
): IndependentReceiptAction {
  const status = typeof rawStatus === "string" ? rawStatus.trim().toLowerCase() : "";
  const reference = typeof rawReference === "string" ? rawReference.trim() : "";
  if (status === "sent" && reference.length > 0) {
    return { kind: "already_sent", reference };
  }
  if (status === "sending") return { kind: "in_progress" };
  return { kind: "use_direct_submission" };
}

export function extractProviderMessageId(value: unknown): string | null {
  if (!value || typeof value !== "object" || Array.isArray(value)) return null;
  const body = value as Record<string, unknown>;
  if (typeof body.id === "string" && body.id.trim()) return body.id.trim();
  if (body.id && typeof body.id === "object") {
    const id = body.id as Record<string, unknown>;
    if (typeof id._serialized === "string" && id._serialized.trim()) return id._serialized.trim();
    if (typeof id.id === "string" && id.id.trim()) return id.id.trim();
  }
  if (typeof body.messageId === "string" && body.messageId.trim()) return body.messageId.trim();
  if (body.key && typeof body.key === "object") {
    const key = body.key as Record<string, unknown>;
    if (typeof key.id === "string" && key.id.trim()) return key.id.trim();
  }
  if (typeof body._serialized === "string" && body._serialized.trim()) return body._serialized.trim();
  return null;
}

export function receiptFileMetaFromPath(path: string): { mimetype: string; filename: string } {
  const ext = path.split(".").pop()?.toLowerCase() || "jpg";
  const mimetype = ext === "pdf"
    ? "application/pdf"
    : ext === "png"
    ? "image/png"
    : ext === "webp"
    ? "image/webp"
    : "image/jpeg";
  return { mimetype, filename: `payment-receipt.${ext}` };
}

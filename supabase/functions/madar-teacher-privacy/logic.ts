export function normalizeTeacherDeletionAction(value: unknown): "REQUEST_OTP" | "CONFIRM_DELETE_REQUEST" | "CANCEL_DELETE_REQUEST" | null {
  if (value === "REQUEST_OTP" || value === "CONFIRM_DELETE_REQUEST" || value === "CANCEL_DELETE_REQUEST") {
    return value;
  }
  return null;
}

export function normalizeTeacherDeletionEmail(value: unknown): string | null {
  if (typeof value !== "string") return null;
  const email = value.trim().toLowerCase();
  if (email.length > 254 || !/^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$/.test(email)) return null;
  return email;
}

export function isEightDigitDeletionOtp(value: unknown): value is string {
  return typeof value === "string" && /^\\d{8}$/.test(value);
}

export function isDeletableRequestStatus(value: unknown): value is "requested" | "reviewing" {
  return value === "requested" || value === "reviewing";
}

import {
  isDeletableRequestStatus,
  isEightDigitDeletionOtp,
  normalizeTeacherDeletionAction,
  normalizeTeacherDeletionEmail,
} from "./logic.ts";

Deno.test("teacher deletion flow accepts only the documented actions", () => {
  if (normalizeTeacherDeletionAction("REQUEST_OTP") !== "REQUEST_OTP") throw new Error("request action rejected");
  if (normalizeTeacherDeletionAction("CONFIRM_DELETE_REQUEST") !== "CONFIRM_DELETE_REQUEST") throw new Error("confirm action rejected");
  if (normalizeTeacherDeletionAction("CANCEL_DELETE_REQUEST") !== "CANCEL_DELETE_REQUEST") throw new Error("cancel action rejected");
  if (normalizeTeacherDeletionAction("DELETE_USER_NOW") !== null) throw new Error("unknown destructive action accepted");
});

Deno.test("teacher deletion email is normalized and validated", () => {
  if (normalizeTeacherDeletionEmail("  TEACHER@Example.com ") !== "teacher@example.com") throw new Error("email normalization failed");
  if (normalizeTeacherDeletionEmail("not-an-email") !== null) throw new Error("invalid email accepted");
  if (normalizeTeacherDeletionEmail("a@b") !== null) throw new Error("incomplete email accepted");
});

Deno.test("teacher deletion requires exactly eight numeric OTP digits", () => {
  if (!isEightDigitDeletionOtp("01234567")) throw new Error("valid eight digit OTP rejected");
  for (const bad of ["1234567", "123456789", "1234abcd", "", null]) {
    if (isEightDigitDeletionOtp(bad)) throw new Error("invalid OTP accepted");
  }
});

Deno.test("only active deletion requests are treated as open", () => {
  if (!isDeletableRequestStatus("requested") || !isDeletableRequestStatus("reviewing")) throw new Error("active status rejected");
  for (const status of ["completed", "rejected", "cancelled", null]) {
    if (isDeletableRequestStatus(status)) throw new Error("closed status treated as active");
  }
});

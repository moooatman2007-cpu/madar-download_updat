import { createClient } from "https://esm.sh/@supabase/supabase-js@2.39.8";
import { chooseWahaRecipientChatId } from "./notifications.ts";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type, x-worker-secret, x-cron-secret",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Content-Type": "application/json",
};

export interface WorkerConfig {
  supabaseUrl: string;
  serviceRoleKey: string;
  workerSecret: string;
  wahaBaseUrl: string;
  wahaApiKey: string;
}

export interface ProcessEventContext {
  supabase: any;
  wahaBaseUrl: string;
  wahaApiKey: string;
  eventType: "ABSENCE" | "HOMEWORK" | "RECITATION" | "EXAM" | "MONTHLY_REPORT";
  event: any;
  attemptId: string;
  claimToken: string;
  logicalNotificationKey: string;
  providerIdempotencyKey: string;
  scopedTeacherId?: string;
}

export function formatParentPhone(phone: string): string {
  let clean = phone.replace(/[^\d]/g, "");
  if (clean.startsWith("01") && clean.length === 11) {
    clean = "2" + clean;
  } else if (clean.startsWith("0020")) {
    clean = clean.substring(2);
  }
  return clean;
}

export function extractWahaChatIdFromMessageId(messageId: string | null | undefined): string | null {
  if (typeof messageId !== "string" || !messageId.startsWith("true_")) return null;
  const firstSeparator = messageId.indexOf("_");
  const secondSeparator = messageId.indexOf("_", firstSeparator + 1);
  if (firstSeparator < 0 || secondSeparator <= firstSeparator + 1) return null;
  const chatId = messageId.slice(firstSeparator + 1, secondSeparator).trim();
  return /^(?:\d+@c\.us|\d+@lid|\d+-\d+@g\.us)$/i.test(chatId) ? chatId : null;
}

export function extractWahaMessageId(resData: any): string | null {
  if (!resData) return null;
  if (typeof resData.id === "string" && resData.id.trim().length > 0) {
    return resData.id.trim();
  }
  if (resData.id && typeof resData.id === "object") {
    if (typeof resData.id._serialized === "string" && resData.id._serialized.trim().length > 0) {
      return resData.id._serialized.trim();
    }
    if (typeof resData.id.id === "string" && resData.id.id.trim().length > 0) {
      return resData.id.id.trim();
    }
  }
  if (typeof resData.messageId === "string" && resData.messageId.trim().length > 0) {
    return resData.messageId.trim();
  }
  if (resData.key && typeof resData.key === "object" && typeof resData.key.id === "string") {
    return resData.key.id.trim();
  }
  if (typeof resData._serialized === "string" && resData._serialized.trim().length > 0) {
    return resData._serialized.trim();
  }
  return null;
}

export interface NotificationExtraDetails {
  title?: string | null;
  score?: number | string | null;
  maxScore?: number | string | null;
  subject?: string | null;
  examName?: string | null;
  date?: string | null;
  teacherName?: string | null;
  statusText?: string | null;
  notes?: string | null;
  month?: number | null;
  year?: number | null;
  attendanceRate?: number | null;
  attendancePresent?: number | null;
  attendanceTotal?: number | null;
  recitationAverage?: number | null;
  recitationCount?: number | null;
  examAverage?: number | null;
  examCount?: number | null;
  teacherNote?: string | null;
}

export function constructNotificationMessage(
  eventType: "ABSENCE" | "HOMEWORK" | "RECITATION" | "EXAM" | "MONTHLY_REPORT",
  studentName: string,
  extraDetails?: NotificationExtraDetails
): string {
  switch (eventType) {
    case "ABSENCE": {
      const detailsLines: string[] = [];
      if (extraDetails?.subject) {
        detailsLines.push(`📚 المادة: ${extraDetails.subject}`);
      }
      const teacherName = extraDetails?.teacherName?.trim() || "";
      if (teacherName) {
        detailsLines.push(`👨‍🏫 المعلم: ${teacherName}`);
      } else {
        detailsLines.push(`👨‍🏫 المعلم`);
      }
      const detailsBlock = detailsLines.length > 0 ? `\n${detailsLines.join("\n")}` : "";

      return `إشعار غياب ⚠️\n\nالسلام عليكم ورحمة الله وبركاته 🌷\n\nنود إحاطة سيادتكم بأن الطالب/ة: *${studentName}*\nتم تسجيل غيابه عن حصة اليوم.${detailsBlock}\n\nنرجو متابعة انتظام الطالب في الحضور حرصاً على مستواه التعليمي.\n\nشكرًا لحسن تعاونكم ❤️`;
    }
    case "HOMEWORK": {
      const detailsLines: string[] = [];
      if (extraDetails?.title) {
        detailsLines.push(`📚 عنوان الواجب: ${extraDetails.title}`);
      }
      if (extraDetails?.statusText) {
        detailsLines.push(`📌 الحالة: *${extraDetails.statusText}*`);
      }
      if (extraDetails?.notes) {
        detailsLines.push(`📝 ملاحظة: ${extraDetails.notes}`);
      }
      const teacherName = extraDetails?.teacherName?.trim() || "";
      if (teacherName) {
        detailsLines.push(`👨‍🏫 المعلم: ${teacherName}`);
      } else {
        detailsLines.push(`👨‍🏫 المعلم`);
      }
      const detailsBlock = detailsLines.length > 0 ? `\n${detailsLines.join("\n")}\n` : "\nتم تسجيل ومتابعة حالة الواجب في حصة اليوم.\n";

      return `مدار | متابعة الواجب ✍️\n\nالسلام عليكم ورحمة الله وبركاته 🌷\n\nنود إعلامكم بخصوص الواجب المدرسي للطالب/ة: *${studentName}*${detailsBlock}\nمع تمنياتنا بالتفوق المستمر 🌟\nمدار — منصة إدارة ومتابعة الطلاب`;
    }
    case "RECITATION": {
      let recitationInfo = "";
      if (extraDetails?.title && extraDetails?.score != null) {
        recitationInfo = `\n📖 التسميع: *${extraDetails.title}*\n🎯 الدرجة: *${extraDetails.score}* من *${extraDetails.maxScore ?? 10}*\n`;
      } else if (extraDetails?.title) {
        recitationInfo = `\n📖 التسميع: *${extraDetails.title}*\n`;
      } else if (extraDetails?.score != null) {
        recitationInfo = `\n🎯 الدرجة: *${extraDetails.score}* من *${extraDetails.maxScore ?? 10}*\n`;
      }
      if (extraDetails?.notes) {
        recitationInfo += `📝 ملاحظة المعلم: ${extraDetails.notes}\n`;
      }
      const teacherName = extraDetails?.teacherName?.trim() || "";
      const teacherLine = teacherName ? `👨‍🏫 المعلم: ${teacherName}\n` : "👨‍🏫 المعلم\n";

      return `مدار | تقييم التسميع 📖\n\nالسلام عليكم ورحمة الله وبركاته 🌷\n\nنود إعلامكم بنتيجة تسميع القرآن الكريم للطالب/ة: *${studentName}*${recitationInfo ? `\n${recitationInfo}` : "\nتم رصد وتوثيق التسميع في سجل المتابعة بنجاح.\n"}${teacherLine}\nبارك الله فيه ووفقه دائماً 🌟\nمدار — منصة إدارة ومتابعة الطلاب`;
    }
    case "EXAM": {
      let examInfo = "";
      const examNameStr = extraDetails?.examName || extraDetails?.title;
      if (examNameStr && extraDetails?.score != null) {
        examInfo = `\n📝 الاختبار: *${examNameStr}*${extraDetails.subject ? ` (${extraDetails.subject})` : ""}\n🎯 النتيجة: *${extraDetails.score}* من *${extraDetails.maxScore ?? 100}*\n`;
      } else if (examNameStr) {
        examInfo = `\n📝 الاختبار: *${examNameStr}*${extraDetails.subject ? ` (${extraDetails.subject})` : ""}\n`;
      } else if (extraDetails?.score != null) {
        examInfo = `\n🎯 النتيجة: *${extraDetails.score}* من *${extraDetails.maxScore ?? 100}*\n`;
      }
      if (extraDetails?.notes) {
        examInfo += `📝 الملاحظات: ${extraDetails.notes}\n`;
      }
      const teacherName = extraDetails?.teacherName?.trim() || "";
      const teacherLine = teacherName ? `👨‍🏫 المعلم: ${teacherName}\n` : "👨‍🏫 المعلم\n";

      return `مدار | نتيجة الاختبار 📝\n\nالسلام عليكم ورحمة الله وبركاته 🌷\n\nنود إعلامكم بنتيجة الاختبار للطالب/ة: *${studentName}*${examInfo ? `\n${examInfo}` : "\nتم رصد نتيجة الاختبار في سجل أداء الطالب.\n"}${teacherLine}\nمع تمنياتنا بمزيد من النجاح والتميز 🎯\nمدار — منصة إدارة ومتابعة الطلاب`;
    }
    case "MONTHLY_REPORT": {
      const month = extraDetails?.month;
      const year = extraDetails?.year;
      const monthYearLine = (month != null && year != null) ? `🗓 عن شهر: *${month} / ${year}*\n` : "";

      let attendanceLine = "";
      if (extraDetails?.attendanceTotal != null && extraDetails.attendanceTotal > 0) {
        const rate = (extraDetails.attendanceRate ?? 0).toFixed(1);
        attendanceLine = `🟢 نسبة الحضور: *${rate}%* (${extraDetails.attendancePresent ?? 0} من ${extraDetails.attendanceTotal} يوم)\n`;
      } else if (extraDetails?.attendanceTotal === 0) {
        attendanceLine = `🟢 نسبة الحضور: *0.0%* (لم تُسجل أيام حضور هذا الشهر)\n`;
      } else if (extraDetails?.attendanceRate != null) {
        attendanceLine = `🟢 نسبة الحضور: *${extraDetails.attendanceRate.toFixed(1)}%*\n`;
      }

      let recitationLine = "";
      if (extraDetails?.recitationCount != null && extraDetails.recitationCount > 0) {
        const recRate = (extraDetails.recitationAverage ?? 0).toFixed(1);
        recitationLine = `📖 معدل التسميع: *${recRate}%* (${extraDetails.recitationCount} تسميع)\n`;
      } else if (extraDetails?.recitationCount === 0) {
        recitationLine = `📖 معدل التسميع: لا يوجد تسميع مسجل هذا الشهر\n`;
      }

      let examLine = "";
      if (extraDetails?.examCount != null && extraDetails.examCount > 0) {
        const examRate = (extraDetails.examAverage ?? 0).toFixed(1);
        examLine = `📝 متوسط الامتحانات: *${examRate}%* (${extraDetails.examCount} اختبار)\n`;
      } else if (extraDetails?.examCount === 0) {
        examLine = `📝 متوسط الامتحانات: لا توجد اختبارات مسجلة هذا الشهر\n`;
      }

      const noteText = extraDetails?.teacherNote?.trim();
      const noteSection = noteText ? `\n💬 تقييم وملاحظات المعلم:\n${noteText}\n` : "";
      const teacherName = extraDetails?.teacherName?.trim() || "";
      const teacherLine = teacherName ? `👨‍🏫 المعلم: ${teacherName}\n` : "👨‍🏫 المعلم\n";

      return `مدار | التقرير الشهري 📊\n\nالسلام عليكم ورحمة الله وبركاته 🌷\n\nإليكم ملخص الأداء الشهري للطالب/ة: *${studentName}*\n${monthYearLine}${attendanceLine}${recitationLine}${examLine}${noteSection}${teacherLine}\nشاكرين حسن تعاونكم الدائم معنا ❤️\nمدار — منصة إدارة ومتابعة الطلاب`;
    }
  }
}

export interface ResolveRecipientResult {
  chatId: string | null;
  error?: string;
  lid?: string | null;
  pn?: string | null;
}

export async function resolveWahaRecipient(
  wahaBaseUrl: string,
  wahaApiKey: string,
  sessionName: string,
  rawPhone: string,
  connectedPhone?: string | null,
): Promise<ResolveRecipientResult> {
  const formattedPhone = formatParentPhone(rawPhone);
  if (!formattedPhone || formattedPhone.length < 8) {
    return { chatId: null, error: `Invalid parent phone number: "${rawPhone}"` };
  }

  const sessionEncoded = encodeURIComponent(sessionName);
  const phoneEncoded = encodeURIComponent(formattedPhone);
  const headers: Record<string, string> = { Accept: "application/json" };
  if (wahaApiKey) headers["X-Api-Key"] = wahaApiKey;

  // A matching connected-account phone means this is a self-recipient.
  // WEBJS requires its @lid for self chats; never fall back to @c.us.
  let isOwnPhone = Boolean(
    connectedPhone && formatParentPhone(connectedPhone) === formattedPhone
  );

  try {
    const meRes = await fetch(
      `${wahaBaseUrl}/api/sessions/${sessionEncoded}/me`,
      { method: "GET", headers },
    );
    if (meRes.ok) {
      const me = await meRes.json();
      const serializedId = typeof me?.id === "string"
        ? me.id.trim()
        : typeof me?.id?._serialized === "string"
          ? me.id._serialized.trim()
          : typeof me?.wid?._serialized === "string"
            ? me.wid._serialized.trim()
            : "";
      const ownIdentity = String(me?.pn || me?.phone || serializedId || "");
      if (formatParentPhone(ownIdentity) === formattedPhone) {
        isOwnPhone = true;
        const ownLid = chooseWahaRecipientChatId(
          me?.lid || me?.wid?.lid || serializedId,
          true,
        );
        if (ownLid) {
          return {
            chatId: ownLid,
            lid: ownLid,
            pn: `${formattedPhone}@c.us`,
          };
        }
      }
    }
  } catch (_err) {
    // Continue with the regular contact/LID resolution paths.
  }

  // Prefer WAHA's phone-to-LID lookup before considering check-exists.
  try {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 6000);
    try {
      const lidRes = await fetch(
        `${wahaBaseUrl}/api/${sessionEncoded}/lids/pn/${phoneEncoded}`,
        { method: "GET", headers, signal: controller.signal },
      );
      if (lidRes.ok) {
        const lidData = await lidRes.json();
        const lid = chooseWahaRecipientChatId(lidData?.lid, true);
        if (lid) {
          return {
            chatId: lid,
            lid,
            pn: typeof lidData.pn === "string" && lidData.pn.trim()
              ? lidData.pn.trim()
              : `${formattedPhone}@c.us`,
          };
        }
      }
    } finally {
      clearTimeout(timer);
    }
  } catch (_err) {
    // Continue with check-exists and session LID list.
  }

  try {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 6000);
    try {
      const checkRes = await fetch(
        `${wahaBaseUrl}/api/contacts/check-exists?phone=${phoneEncoded}&session=${sessionEncoded}`,
        { method: "GET", headers, signal: controller.signal },
      );
      if (checkRes.ok) {
        const checkData = await checkRes.json();
        const candidates = [checkData?.chatId, checkData?.id, checkData?.lid];
        for (const candidate of candidates) {
          const chatId = chooseWahaRecipientChatId(candidate, isOwnPhone);
          if (checkData?.numberExists === true && chatId) {
            return {
              chatId,
              lid: chatId.endsWith("@lid") ? chatId : null,
              pn: typeof checkData.pn === "string" && checkData.pn.trim()
                ? checkData.pn.trim()
                : `${formattedPhone}@c.us`,
            };
          }
        }
      }
    } finally {
      clearTimeout(timer);
    }
  } catch (_err) {
    // Continue to the session LID list.
  }

  // WEBJS may expose the current account LID only in the session LID list.
  try {
    const lidsRes = await fetch(
      `${wahaBaseUrl}/api/${sessionEncoded}/lids`,
      { method: "GET", headers },
    );
    if (lidsRes.ok) {
      const lidsData = await lidsRes.json();
      const candidates = Array.isArray(lidsData)
        ? lidsData
        : Array.isArray(lidsData?.lids)
          ? lidsData.lids
          : Array.isArray(lidsData?.data)
            ? lidsData.data
            : [];
      for (const candidate of candidates) {
        const candidatePn = String(
          candidate?.pn || candidate?.phone || candidate?.number || "",
        );
        const candidateLid = chooseWahaRecipientChatId(
          candidate?.lid || candidate?.id,
          true,
        );
        if (
          candidateLid &&
          formatParentPhone(candidatePn) === formattedPhone
        ) {
          return {
            chatId: candidateLid,
            lid: candidateLid,
            pn: `${formattedPhone}@c.us`,
          };
        }
      }
    }
  } catch (_err) {
    // Continue to a safe, explicit failure.
  }

  const reason = isOwnPhone
    ? "WAHA matched this phone to the connected account but did not expose its @lid; refusing an unsafe @c.us fallback."
    : "WAHA did not return a valid recipient chatId.";
  return {
    chatId: null,
    error: `WAHA recipient resolution failed for ${formattedPhone} in session ${sessionName}: ${reason} No message was sent.`,
  };
}

export async function recordDeliveryAttempt(
  supabase: any,
  params: {
    attemptId: string;
    claimToken: string;
    providerStatus: "SENDING" | "SENT" | "FAILED" | "UNKNOWN";
    providerMessageId?: string | null;
    providerResponse?: any;
    providerError?: string | null;
  }
): Promise<{ data: any; error?: string }> {
  const { data, error } = await supabase.rpc(
    "record_notification_delivery_attempt_v2",
    {
      p_attempt_id: params.attemptId,
      p_claim_token: params.claimToken,
      p_provider_status: params.providerStatus,
      p_provider_message_id: params.providerMessageId || null,
      p_provider_response: params.providerResponse || null,
      p_provider_error: params.providerError || null,
    },
  );

  return { data, error: error?.message };
}

export async function reconcileDeliveryAttempt(
  supabase: any,
  params: {
    attemptId: string;
    claimToken: string;
    resolution: "CONFIRMED_SENT" | "CONFIRMED_NOT_SENT";
    providerMessageId?: string | null;
    providerResponse?: any;
    providerError?: string | null;
  },
): Promise<{ data: any; error?: string }> {
  const { data, error } = await supabase.rpc(
    "reconcile_notification_delivery_attempt_v2",
    {
      p_attempt_id: params.attemptId,
      p_claim_token: params.claimToken,
      p_resolution: params.resolution,
      p_provider_message_id: params.providerMessageId || null,
      p_provider_response: params.providerResponse || null,
      p_provider_error: params.providerError || null,
    },
  );

  return { data, error: error?.message };
}

export async function checkWahaRecentMessageSent(
  wahaBaseUrl: string,
  wahaApiKey: string,
  sessionName: string,
  chatId: string,
  exactMessageText: string,
  minTimestampSec: number,
  maxTimestampSec: number
): Promise<{
  status: "FOUND" | "NOT_FOUND" | "CHECK_FAILED";
  wahaMessageId: string | null;
  error?: string;
}> {
  try {
    const url = `${wahaBaseUrl}/api/${encodeURIComponent(sessionName)}/chats/${encodeURIComponent(chatId)}/messages?limit=20`;
    const res = await fetch(url, {
      method: "GET",
      headers: {
        "X-Api-Key": wahaApiKey,
        "Accept": "application/json",
      },
    });

    if (!res.ok) {
      const errText = await res.text().catch(() => "");
      return { status: "CHECK_FAILED", wahaMessageId: null, error: `HTTP ${res.status}: ${errText}` };
    }

    let messages: any;
    try {
      messages = await res.json();
    } catch (parseErr: any) {
      return { status: "CHECK_FAILED", wahaMessageId: null, error: `JSON parse error: ${parseErr?.message || String(parseErr)}` };
    }

    if (!Array.isArray(messages)) {
      return { status: "CHECK_FAILED", wahaMessageId: null, error: "Response is not an array of messages" };
    }

    const normalizedTarget = exactMessageText.trim();

    for (const msg of messages) {
      if (msg.fromMe !== true) continue;

      if (typeof msg.timestamp !== "number" || !Number.isFinite(msg.timestamp)) {
        continue;
      }
      if (msg.timestamp < minTimestampSec || msg.timestamp > maxTimestampSec) {
        continue;
      }

      const body = typeof msg.body === "string" ? msg.body.trim() : "";
      if (body === normalizedTarget) {
        const id = extractWahaMessageId(msg);
        if (id) {
          return { status: "FOUND", wahaMessageId: id };
        }
      }
    }

    return { status: "NOT_FOUND", wahaMessageId: null };
  } catch (err: any) {
    return { status: "CHECK_FAILED", wahaMessageId: null, error: err?.message || String(err) };
  }
}

export async function finalizeNotificationSentV2(
  supabase: any,
  params: {
    attemptId: string;
    claimToken: string;
    eventId: string;
    eventType: string;
    teacherId: string;
    studentId: string;
    sourceId: string;
    channel?: string;
    wahaMessageId?: string | null;
  }
): Promise<{ success: boolean; error?: string }> {
  const channel = params.channel || "WHATSAPP";
  const { error } = await supabase.rpc("finalize_notification_sent_v2", {
    p_attempt_id: params.attemptId,
    p_claim_token: params.claimToken,
    p_event_id: params.eventId,
    p_event_type: params.eventType,
    p_teacher_id: params.teacherId,
    p_student_id: params.studentId,
    p_source_id: params.sourceId,
    p_channel: channel,
    p_waha_message_id: params.wahaMessageId || null,
  });

  return error
    ? { success: false, error: error.message }
    : { success: true };
}


export async function finalizeNotificationFailedV2(
  supabase: any,
  params: {
    attemptId: string;
    claimToken: string;
    eventId: string;
    eventType: string;
    providerError?: string | null;
  },
): Promise<{ success: boolean; error?: string }> {
  const { error } = await supabase.rpc("finalize_notification_failed_v2", {
    p_attempt_id: params.attemptId,
    p_claim_token: params.claimToken,
    p_event_id: params.eventId,
    p_event_type: params.eventType,
    p_provider_error: params.providerError || null,
  });

  return error
    ? { success: false, error: error.message }
    : { success: true };
}

export function hasManualNotificationAuthorization(event: any): boolean {
  return Boolean(
    event &&
    event.status !== "FAILED" &&
    event.manual_send_requested_at &&
    event.manual_send_requested_by &&
    event.manual_send_request_key
  );
}

export async function processNotificationEvent(ctx: ProcessEventContext): Promise<{
  success: boolean;
  reconciled: boolean;
  duplicatePrevented: boolean;
  wahaMessageId?: string | null;
  wahaSent?: boolean;
  error?: string;
}> {
  const {
    supabase,
    wahaBaseUrl,
    wahaApiKey,
    eventType,
    event,
    attemptId,
    claimToken,
  } = ctx;
  const teacherId = event.teacher_id;
  const studentId = event.student_id;

  if (!hasManualNotificationAuthorization(event)) {
    return { success: false, reconciled: false, duplicatePrevented: false, error: "Event is not an authorized manual Reports request" };
  }

  let sourceId = "";

  switch (eventType) {
    case "ABSENCE":
      sourceId = event.attendance_id;
      break;
    case "HOMEWORK":
      sourceId = event.homework_id;
      break;
    case "RECITATION":
      sourceId = event.recitation_id;
      break;
    case "EXAM":
      sourceId = event.exam_id;
      break;
    case "MONTHLY_REPORT":
      sourceId = event.monthly_report_id;
      break;
  }

  const recordFailed = async (errorMsg: string) => {
    const recorded = await recordDeliveryAttempt(supabase, {
      attemptId,
      claimToken,
      providerStatus: "FAILED",
      providerError: errorMsg,
    });
    if (recorded.error) {
      console.error(`Failed to persist confirmed-not-sent attempt ${attemptId}: ${recorded.error}`);
      return { success: false, error: recorded.error };
    }

    const finalized = await finalizeNotificationFailedV2(supabase, {
      attemptId,
      claimToken,
      eventId: event.id,
      eventType,
      providerError: errorMsg,
    });
    if (!finalized.success) {
      console.error(`Failed to finalize confirmed-not-sent event ${event.id}: ${finalized.error}`);
    }
    return finalized;
  };

  const finalizeConfirmedSend = async (
    wahaMessageId: string,
  ): Promise<{ success: boolean; error?: string }> => {
    return finalizeNotificationSentV2(supabase, {
      attemptId,
      claimToken,
      eventId: event.id,
      eventType,
      teacherId,
      studentId,
      sourceId,
      channel: "WHATSAPP",
      wahaMessageId,
    });
  };

  // 0. Boundary Verification: ensure event belongs to authorized caller if scoped
  if (ctx.scopedTeacherId && teacherId !== ctx.scopedTeacherId) {
    await recordFailed("Tenant boundary violation: event does not belong to authorized teacher");
    return {
      success: false,
      reconciled: false,
      duplicatePrevented: false,
      error: "Tenant boundary violation: unauthorized teacher access",
    };
  }

  // 0b. Eligibility Verification: teacher must be active with a currently valid subscription.
  // Checked BEFORE any further lookup or WAHA call — a non-eligible teacher gets no message.
  const { data: eligibility, error: eligibilityErr } = await supabase
    .from("teachers")
    .select("account_status, subscription_end_date")
    .eq("id", teacherId)
    .maybeSingle();

  const isEligible =
    !eligibilityErr &&
    !!eligibility &&
    eligibility.account_status === "active" &&
    eligibility.subscription_end_date != null &&
    new Date(eligibility.subscription_end_date).getTime() >= Date.now();

  if (!isEligible) {
    await recordFailed(
      `Teacher not eligible for notifications (account_status=${eligibility?.account_status ?? "unknown"}, subscription_end_date=${eligibility?.subscription_end_date ?? "null"})`,
    );
    return {
      success: false,
      reconciled: false,
      duplicatePrevented: false,
      error: "Teacher not eligible: account inactive or subscription expired/missing",
    };
  }

  // 1. Strict Tenant Isolation Check: verify student belongs to teacher
  const { data: student, error: studentErr } = await supabase
    .from("students")
    .select("id, full_name, parent_phone, has_whatsapp, teacher_id, deleted_at")
    .eq("id", studentId)
    .eq("teacher_id", teacherId)
    .maybeSingle();

  if (studentErr || !student || student.deleted_at != null) {
    await recordFailed("Student not found, deleted, or tenant mismatch");
    return { success: false, reconciled: false, duplicatePrevented: false, error: "Tenant mismatch or student not found" };
  }

  if (!student.has_whatsapp || !student.parent_phone) {
    await recordFailed("Student has WhatsApp disabled or no parent phone");
    return { success: false, reconciled: false, duplicatePrevented: false, error: "WhatsApp disabled" };
  }

  // 2. Check Teacher WhatsApp Session
  const { data: sessionData } = await supabase
    .from("teacher_whatsapp_sessions")
    .select("session_name, status, connected_phone")
    .eq("teacher_id", teacherId)
    .maybeSingle();

  const sessionName = sessionData?.session_name;
  const sessionStatus = sessionData?.status;
  if (!sessionName || (sessionStatus !== "WORKING" && sessionStatus !== "CONNECTED")) {
    await recordFailed(
      `WhatsApp session unavailable or not WORKING/CONNECTED (session: ${sessionName || "NONE"}, status: ${sessionStatus || "NONE"})`,
    );
    return { success: false, reconciled: false, duplicatePrevented: false, error: "WhatsApp session not active" };
  }

  const rawPhone = formatParentPhone(student.parent_phone);
  if (rawPhone.length < 8) {
    await recordFailed(`Invalid parent phone number: ${student.parent_phone}`);
    return { success: false, reconciled: false, duplicatePrevented: false, error: "Invalid phone number" };
  }

  let chatId: string | null = null;
  try {
    const { data: contactData, error: contactError } = await supabase
      .from("teacher_whatsapp_contacts")
      .select("chat_id")
      .eq("teacher_id", teacherId)
      .eq("phone_e164", rawPhone)
      .maybeSingle();

    if (contactError) {
      console.warn(
        `Notice: teacher_whatsapp_contacts lookup failed for teacher ${teacherId}: ${contactError.message}`
      );
    } else if (
      contactData &&
      typeof contactData.chat_id === "string" &&
      contactData.chat_id.trim().length > 0
    ) {
      chatId = contactData.chat_id.trim();
    }
  } catch (err) {
    console.warn(
      `Notice: Exception during teacher_whatsapp_contacts lookup for teacher ${teacherId}:`,
      err instanceof Error ? err.message : String(err)
    );
  }

  if (!chatId) {
    const recipientResolution = await resolveWahaRecipient(
      wahaBaseUrl,
      wahaApiKey,
      sessionName,
      student.parent_phone,
      sessionData?.connected_phone,
    );

    if (!recipientResolution.chatId) {
      const resolutionError =
        recipientResolution.error ||
        `WAHA recipient resolution failed for ${student.parent_phone}`;
      await recordFailed(resolutionError);
      return {
        success: false,
        reconciled: false,
        duplicatePrevented: false,
        error: resolutionError,
      };
    }

    chatId = recipientResolution.chatId;
  }

  let teacherName: string | null = null;
  let absenceSubject: string | undefined = undefined;
  try {
    const { data: teacherRow } = await supabase
      .from("teachers")
      .select("full_name, subject, educational_stage")
      .eq("id", teacherId)
      .maybeSingle();
    if (teacherRow && typeof teacherRow.full_name === "string" && teacherRow.full_name.trim().length > 0) {
      teacherName = teacherRow.full_name.trim();
    }
    const teacherStage = typeof teacherRow?.educational_stage === "string" ? teacherRow.educational_stage.trim() : "";
    const teacherSubject = typeof teacherRow?.subject === "string" ? teacherRow.subject.trim() : "";
    const isPrimary = teacherStage.includes("ابتدائي");
    const isPrepOrSec = teacherStage.includes("إعدادي") || teacherStage.includes("اعدادي") || teacherStage.includes("ثانوي");

    if (!isPrimary && isPrepOrSec && teacherSubject.length > 0) {
      absenceSubject = teacherSubject;
    }
  } catch (_tErr) {
  }

  let extraDetails: NotificationExtraDetails | undefined = {
    teacherName,
    subject: eventType === "ABSENCE" ? absenceSubject : undefined,
  };

  if (eventType === "RECITATION" && sourceId) {
    try {
      const { data: recData } = await supabase
        .from("recitations")
        .select("title, score, max_score")
        .eq("id", sourceId)
        .eq("teacher_id", teacherId)
        .maybeSingle();
      if (recData) {
        extraDetails = {
          teacherName,
          title: recData.title,
          score: recData.score,
          maxScore: recData.max_score,
        };
      }
    } catch (_err) {
    }
  } else if (eventType === "EXAM" && sourceId) {
    try {
      const { data: exData } = await supabase
        .from("exams")
        .select("exam_name, subject, score, max_score")
        .eq("id", sourceId)
        .eq("teacher_id", teacherId)
        .maybeSingle();
      if (exData) {
        extraDetails = {
          teacherName,
          title: exData.exam_name,
          examName: exData.exam_name,
          subject: exData.subject,
          score: exData.score,
          maxScore: exData.max_score,
        };
      }
    } catch (_err) {
    }
  } else if (eventType === "MONTHLY_REPORT") {
    if (!sourceId) {
      await recordFailed("Monthly report ID missing on event");
      return { success: false, reconciled: false, duplicatePrevented: false, error: "Monthly report ID missing" };
    }

    try {
      const { data: report, error: reportErr } = await supabase
        .from("monthly_reports")
        .select("id, teacher_id, student_id, month, year, teacher_note")
        .eq("id", sourceId)
        .eq("teacher_id", teacherId)
        .eq("student_id", studentId)
        .maybeSingle();

      if (reportErr || !report) {
        const errMsg = reportErr ? `Database error fetching monthly report: ${reportErr.message}` : "Monthly report not found or tenant mismatch";
        await recordFailed(errMsg);
        return { success: false, reconciled: false, duplicatePrevented: false, error: errMsg };
      }

      const repYear = Number(report.year);
      const repMonth = Number(report.month);
      if (!repYear || !repMonth || repMonth < 1 || repMonth > 12 || repYear < 2020) {
        const errMsg = `Invalid monthly report period: month=${report.month}, year=${report.year}`;
        await recordFailed(errMsg);
        return { success: false, reconciled: false, duplicatePrevented: false, error: errMsg };
      }

      const startDate = `${repYear}-${String(repMonth).padStart(2, "0")}-01`;
      const nextYear = repMonth === 12 ? repYear + 1 : repYear;
      const nextMonth = repMonth === 12 ? 1 : repMonth + 1;
      const endDate = `${nextYear}-${String(nextMonth).padStart(2, "0")}-01`;

      const [attRes, recRes, examRes] = await Promise.all([
        supabase
          .from("attendance")
          .select("status")
          .eq("teacher_id", teacherId)
          .eq("student_id", studentId)
          .gte("date", startDate)
          .lt("date", endDate)
          .limit(500),
        supabase
          .from("recitations")
          .select("score, max_score")
          .eq("teacher_id", teacherId)
          .eq("student_id", studentId)
          .gte("date", startDate)
          .lt("date", endDate)
          .limit(500),
        supabase
          .from("exams")
          .select("score, max_score")
          .eq("teacher_id", teacherId)
          .eq("student_id", studentId)
          .gte("date", startDate)
          .lt("date", endDate)
          .limit(500),
      ]);

      if (attRes.error || recRes.error || examRes.error) {
        const errMsg = `Failed to fetch monthly metrics: ${attRes.error?.message || recRes.error?.message || examRes.error?.message}`;
        await recordFailed(errMsg);
        return { success: false, reconciled: false, duplicatePrevented: false, error: errMsg };
      }

      const attendanceRecords = attRes.data ?? [];
      const totalDays = attendanceRecords.length;
      const presentCount = attendanceRecords.filter((a: any) => a.status === "PRESENT").length;
      const attendanceRate = totalDays > 0 ? (presentCount / totalDays) * 100 : 0;

      const recitationRecords = (recRes.data ?? []).filter((r: any) => Number(r.max_score) > 0 && r.score != null);
      const recCount = recitationRecords.length;
      const recAvg = recCount > 0
        ? recitationRecords.reduce((acc: number, r: any) => acc + (Number(r.score) / Number(r.max_score)) * 100, 0) / recCount
        : null;

      const examRecords = (examRes.data ?? []).filter((e: any) => Number(e.max_score) > 0 && e.score != null);
      const exCount = examRecords.length;
      const exAvg = exCount > 0
        ? examRecords.reduce((acc: number, e: any) => acc + (Number(e.score) / Number(e.max_score)) * 100, 0) / exCount
        : null;

      extraDetails = {
        teacherName,
        month: repMonth,
        year: repYear,
        attendanceRate,
        attendancePresent: presentCount,
        attendanceTotal: totalDays,
        recitationAverage: recAvg,
        recitationCount: recCount,
        examAverage: exAvg,
        examCount: exCount,
        teacherNote: report.teacher_note,
      };
    } catch (err) {
      const errMsg = `Unexpected error preparing monthly report: ${err instanceof Error ? err.message : String(err)}`;
      await recordFailed(errMsg);
      return { success: false, reconciled: false, duplicatePrevented: false, error: errMsg };
    }
  }

  const messageText = constructNotificationMessage(eventType, student.full_name, extraDetails);

  const sending = await recordDeliveryAttempt(supabase, {
    attemptId,
    claimToken,
    providerStatus: "SENDING",
    providerResponse: {
      event_type: eventType,
      logical_notification_key: ctx.logicalNotificationKey,
      provider_idempotency_key: ctx.providerIdempotencyKey,
    },
  });

  if (sending.error) {
    return {
      success: false,
      reconciled: false,
      duplicatePrevented: false,
      error: `Attempt transition failed: ${sending.error}`,
    };
  }

  const wahaUrl = `${wahaBaseUrl}/api/sendText`;
  let sendError = "";
  let extractedWahaId: string | null = null;
  let providerResponse: any = null;
  let providerStatus: "SENT" | "FAILED" | "UNKNOWN" = "UNKNOWN";

  try {
    const wahaRes = await fetch(wahaUrl, {
      method: "POST",
      headers: {
        "X-Api-Key": wahaApiKey,
        "Content-Type": "application/json",
        "Accept": "application/json",
      },
      body: JSON.stringify({
        session: sessionName,
        chatId,
        text: messageText,
      }),
    });

    if (wahaRes.ok) {
      try {
        providerResponse = await wahaRes.json();
        extractedWahaId = extractWahaMessageId(providerResponse);
      } catch (err: any) {
        providerResponse = { parse_error: err?.message || String(err) };
      }

      providerStatus = extractedWahaId ? "SENT" : "UNKNOWN";
    } else {
      const errText = await wahaRes.text();
      sendError = `WAHA send failed (${wahaRes.status}): ${errText}`;
      providerStatus = "UNKNOWN";
    }
  } catch (err: any) {
    sendError = `WAHA network failure: ${err.message || String(err)}`;
    providerStatus = "UNKNOWN";
  }

  const recorded = await recordDeliveryAttempt(supabase, {
    attemptId,
    claimToken,
    providerStatus,
    providerMessageId: extractedWahaId,
    providerResponse,
    providerError: sendError || null,
  });

  if (recorded.error) {
    return {
      success: false,
      reconciled: false,
      duplicatePrevented: false,
      wahaSent: providerStatus !== "FAILED",
      wahaMessageId: extractedWahaId,
      error: recorded.error,
    };
  }

  if (providerStatus === "FAILED") {
    const finalized = await finalizeNotificationFailedV2(supabase, {
      attemptId,
      claimToken,
      eventId: event.id,
      eventType,
      providerError: sendError || "WAHA send failed",
    });
    return {
      success: false,
      reconciled: false,
      duplicatePrevented: false,
      error: finalized.success
        ? (sendError || "WAHA send failed")
        : `${sendError || "WAHA send failed"}; event finalization failed: ${finalized.error}`,
    };
  }

  if (providerStatus === "UNKNOWN") {
    const nowSec = Math.floor(Date.now() / 1000);
    const recon = await checkWahaRecentMessageSent(
      wahaBaseUrl,
      wahaApiKey,
      sessionName,
      chatId,
      messageText,
      nowSec - 120,
      nowSec + 60,
    );

    if (recon.status === "FOUND" && recon.wahaMessageId) {
      const reconciled = await reconcileDeliveryAttempt(supabase, {
        attemptId,
        claimToken,
        resolution: "CONFIRMED_SENT",
        providerMessageId: recon.wahaMessageId,
        providerResponse,
      });

      if (!reconciled.error) {
        const finalized = await finalizeConfirmedSend(recon.wahaMessageId);
        return {
          success: finalized.success,
          reconciled: finalized.success,
          duplicatePrevented: finalized.success,
          wahaSent: true,
          wahaMessageId: recon.wahaMessageId,
          error: finalized.error,
        };
      }
    } else if (recon.status === "CHECK_FAILED") {
      return {
        success: false,
        reconciled: false,
        duplicatePrevented: false,
        wahaSent: true,
        error: `WAHA check failed (${recon.error || "network/HTTP error"}); attempt remains uncertain for later reconciliation.`,
      };
    } else {
      return {
        success: false,
        reconciled: false,
        duplicatePrevented: false,
        wahaSent: true,
        error: sendError || "WAHA result is uncertain; message not found in recent probe, reconciliation required",
      };
    }
  }

  const reconciled = await reconcileDeliveryAttempt(supabase, {
    attemptId,
    claimToken,
    resolution: "CONFIRMED_SENT",
    providerMessageId: extractedWahaId,
    providerResponse,
  });

  if (reconciled.error || !extractedWahaId) {
    return {
      success: false,
      wahaSent: true,
      reconciled: false,
      duplicatePrevented: false,
      wahaMessageId: extractedWahaId,
      error: reconciled.error || "Provider message ID is missing",
    };
  }

  const finalizeRes = await finalizeConfirmedSend(extractedWahaId);

  return {
    success: finalizeRes.success,
    reconciled: finalizeRes.success,
    duplicatePrevented: false,
    wahaSent: true,
    wahaMessageId: extractedWahaId,
    error: finalizeRes.error,
  };
}

export const EVENT_TABLE_BY_TYPE = {
  ABSENCE: "notification_events",
  HOMEWORK: "homework_notification_events",
  RECITATION: "recitation_notification_events",
  EXAM: "exam_notification_events",
  MONTHLY_REPORT: "monthly_report_notification_events",
} as const;

export const SOURCE_COLUMN_BY_TYPE = {
  ABSENCE: "attendance_id",
  HOMEWORK: "homework_id",
  RECITATION: "recitation_id",
  EXAM: "exam_id",
  MONTHLY_REPORT: "monthly_report_id",
} as const;

async function finalizeConfirmedSentReconciliations(
  supabase: any,
  scopedTeacherId?: string,
): Promise<{ finalized: number; errors: string[] }> {
  const { data: candidates, error: candidatesError } = await supabase.rpc(
    "list_notification_sent_reconciliation_candidates_v1",
    {
      p_teacher_id: scopedTeacherId || null,
      p_limit: 50,
    },
  );

  if (candidatesError) {
    return { finalized: 0, errors: [candidatesError.message] };
  }

  let finalized = 0;
  const errors: string[] = [];

  for (const candidate of candidates || []) {
    const eventType = candidate.event_type as keyof typeof EVENT_TABLE_BY_TYPE;
    if (
      !EVENT_TABLE_BY_TYPE[eventType] ||
      !candidate.attempt_id ||
      !candidate.claim_token ||
      !candidate.event_id ||
      !candidate.teacher_id ||
      !candidate.student_id ||
      !candidate.source_id ||
      !candidate.provider_message_id
    ) {
      errors.push(`Invalid confirmed-send reconciliation candidate: ${candidate.attempt_id || "UNKNOWN"}`);
      continue;
    }

    if (scopedTeacherId && candidate.teacher_id !== scopedTeacherId) {
      errors.push(`${candidate.attempt_id}: tenant boundary mismatch`);
      continue;
    }

    const result = await finalizeNotificationSentV2(supabase, {
      attemptId: candidate.attempt_id,
      claimToken: candidate.claim_token,
      eventId: candidate.event_id,
      eventType,
      teacherId: candidate.teacher_id,
      studentId: candidate.student_id,
      sourceId: candidate.source_id,
      channel: "WHATSAPP",
      wahaMessageId: candidate.provider_message_id,
    });

    if (result.success) {
      finalized += 1;
    } else if (result.error) {
      errors.push(`${candidate.attempt_id}: ${result.error}`);
    }
  }

  return { finalized, errors };
}

export function constantTimeCompare(a: string, b: string): boolean {
  if (typeof a !== "string" || typeof b !== "string" || a.length === 0 || b.length === 0) {
    return false;
  }
  const aBytes = new TextEncoder().encode(a);
  const bBytes = new TextEncoder().encode(b);
  if (aBytes.length !== bBytes.length) {
    return false;
  }
  let mismatch = 0;
  for (let i = 0; i < aBytes.length; i++) {
    mismatch |= aBytes[i] ^ bBytes[i];
  }
  return mismatch === 0;
}

export interface AuthResult {
  isAuthorized: boolean;
  mode?: "GLOBAL_WORKER" | "SCOPED_TEACHER";
  teacherId?: string;
  statusCode?: number;
  error?: string;
}

export async function evaluateRequestAuth(
  req: Request,
  env: {
    cronSecret: string;
    workerSecret: string;
    supabaseUrl: string;
    supabaseAnonKey: string;
    serviceRoleKey: string;
  },
  adminSupabase: any,
): Promise<AuthResult> {
  const authHeader = req.headers.get("authorization") || "";
  const apiKeyHeader = req.headers.get("apikey") || "";
  const headerWorkerSecret = req.headers.get("x-worker-secret") || "";
  const headerCronSecret = req.headers.get("x-cron-secret") || "";

  const bearerToken = authHeader.toLowerCase().startsWith("bearer ")
    ? authHeader.slice(7).trim()
    : "";

  const configuredSecrets = [env.cronSecret, env.workerSecret].filter(
    (s) => s.trim().length > 0,
  );

  if (configuredSecrets.length > 0) {
    const incomingTokens = [
      bearerToken,
      headerWorkerSecret,
      headerCronSecret,
      apiKeyHeader,
    ].filter((t) => t.trim().length > 0);

    const isGlobalAuthorized = configuredSecrets.some((secret) =>
      incomingTokens.some((token) => constantTimeCompare(secret, token)),
    );

    if (isGlobalAuthorized) {
      return {
        isAuthorized: true,
        mode: "GLOBAL_WORKER",
      };
    }
  }

  if (bearerToken.length > 0) {
    try {
      const userClient = createClient(env.supabaseUrl, env.supabaseAnonKey || env.serviceRoleKey, {
        global: { headers: { Authorization: `Bearer ${bearerToken}` } },
      });
      const {
        data: { user },
        error: userError,
      } = await userClient.auth.getUser();

      if (userError || !user || !user.id) {
        return {
          isAuthorized: false,
          statusCode: 401,
          error: "Invalid or expired user session token",
        };
      }

      const { data: teacher, error: teacherError } = await adminSupabase
        .from("teachers")
        .select("id")
        .eq("id", user.id)
        .maybeSingle();

      if (teacherError) {
        console.error(`Teacher lookup error for user ${user.id}: ${teacherError.message}`);
        return {
          isAuthorized: false,
          statusCode: 500,
          error: "Failed to verify teacher authorization",
        };
      }

      if (!teacher || !teacher.id) {
        return {
          isAuthorized: false,
          statusCode: 403,
          error: "Forbidden: authenticated user is not registered as a teacher",
        };
      }

      return {
        isAuthorized: true,
        mode: "SCOPED_TEACHER",
        teacherId: teacher.id,
      };
    } catch (err: any) {
      return {
        isAuthorized: false,
        statusCode: 401,
        error: `Authentication failed: ${err.message || String(err)}`,
      };
    }
  }

  return {
    isAuthorized: false,
    statusCode: 401,
    error: "Unauthorized: Missing authentication credentials",
  };
}

export interface WorkerCycleOptions {
  eventId?: string | null;
  eventType?: "ABSENCE" | "HOMEWORK" | "RECITATION" | "EXAM" | "MONTHLY_REPORT" | null;
  dryRun?: boolean;
  includeQueueCounts?: boolean;
}

async function reconcileLatestWahaMessageAcks(
  supabase: any,
  config: WorkerConfig,
  scopedTeacherId?: string
): Promise<{ claimed: number; checked: number; updated: number; errors: number; skipped: number }> {
  if (!config.wahaBaseUrl || !config.wahaApiKey) {
    return { claimed: 0, checked: 0, updated: 0, errors: 0, skipped: 0 };
  }

  const { data: candidates, error: claimError } = await supabase.rpc(
    "claim_notification_ack_reconciliation_candidates_v1",
    {
      p_teacher_id: scopedTeacherId || null,
      p_limit: 10,
    }
  );

  if (claimError) {
    console.error("[notification-worker] WAHA ack reconciliation claim failed:", claimError.message);
    return { claimed: 0, checked: 0, updated: 0, errors: 1, skipped: 0 };
  }

  const rows = Array.isArray(candidates) ? candidates : [];
  const outcomes = await Promise.all(rows.map(async (candidate: any) => {
    const sessionName = typeof candidate?.session_name === "string" ? candidate.session_name : "";
    const messageId = typeof candidate?.provider_message_id === "string"
      ? candidate.provider_message_id
      : "";
    const chatId = extractWahaChatIdFromMessageId(messageId);

    if (!sessionName || !messageId || !chatId) {
      return { checked: 0, updated: 0, errors: 0, skipped: 1 };
    }

    const url =
      `${config.wahaBaseUrl}/api/${encodeURIComponent(sessionName)}/chats/${encodeURIComponent(chatId)}/messages/${encodeURIComponent(messageId)}?downloadMedia=false`;
    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 5000);

    try {
      const response = await fetch(url, {
        method: "GET",
        headers: {
          "X-Api-Key": config.wahaApiKey,
          Accept: "application/json",
        },
        signal: controller.signal,
      });

      if (!response.ok) {
        return { checked: 1, updated: 0, errors: 0, skipped: 0 };
      }

      const message = await response.json();
      const ack = Number(message?.ack);
      if (!Number.isInteger(ack) || ack < -1 || ack > 4) {
        return { checked: 1, updated: 0, errors: 0, skipped: 0 };
      }

      const { error: persistError } = await supabase.rpc("record_waha_message_ack_v1", {
        p_session_name: sessionName,
        p_provider_message_id: messageId,
        p_ack: ack,
        p_ack_name: typeof message?.ackName === "string" ? message.ackName : null,
      });

      if (persistError) {
        console.error("[notification-worker] WAHA ack persistence failed:", persistError.message);
        return { checked: 1, updated: 0, errors: 1, skipped: 0 };
      }

      return { checked: 1, updated: 1, errors: 0, skipped: 0 };
    } catch (error) {
      // A lookup failure is not evidence that WhatsApp failed to deliver the message.
      // Keep the attempt non-retriable and let the throttled reconciler check it later.
      return { checked: 1, updated: 0, errors: 1, skipped: 0 };
    } finally {
      clearTimeout(timeout);
    }
  }));

  const summary = outcomes.reduce(
    (acc, item) => ({
      checked: acc.checked + item.checked,
      updated: acc.updated + item.updated,
      errors: acc.errors + item.errors,
      skipped: acc.skipped + item.skipped,
    }),
    { checked: 0, updated: 0, errors: 0, skipped: 0 }
  );

  if (summary.updated > 0 || summary.errors > 0) {
    console.log("[notification-worker] WAHA ack reconciliation:", {
      claimed: rows.length,
      ...summary,
    });
  }

  return { claimed: rows.length, ...summary };
}

export async function runWorkerCycle(
  config: WorkerConfig,
  scopedTeacherId?: string,
  options?: WorkerCycleOptions
) {
  const supabase = createClient(config.supabaseUrl, config.serviceRoleKey, {
    auth: { persistSession: false },
  });

  const isDryRun = options?.dryRun === true;
  const targetEventId = options?.eventId?.trim() || null;
  const targetEventType = options?.eventType || null;
  // The scheduled global worker does not need dashboard queue counts.
  // Keep counts for targeted or teacher-scoped invocations only.
  const includeQueueCounts = options?.includeQueueCounts ??
    Boolean(targetEventId || targetEventType || scopedTeacherId);

  const allEventTypes = ["ABSENCE", "HOMEWORK", "RECITATION", "EXAM", "MONTHLY_REPORT"] as const;
  const eventTypesToProcess = targetEventType ? [targetEventType] : allEventTypes;

  const results: Record<string, any> = {};

  if (isDryRun) {
    if (targetEventId) {
      const inspectType = targetEventType || "ABSENCE";
      const tableName = EVENT_TABLE_BY_TYPE[inspectType];

      const { data: event, error: eventErr } = await supabase
        .from(tableName)
        .select("*")
        .eq("id", targetEventId)
        .maybeSingle();

      if (eventErr || !event) {
        return {
          dry_run: true,
          success: false,
          error: `Target event ${targetEventId} not found in ${tableName}: ${eventErr?.message || "Record not found"}`,
        };
      }

      if (scopedTeacherId && event.teacher_id !== scopedTeacherId) {
        return {
          dry_run: true,
          success: false,
          error: "Tenant boundary violation: event does not belong to authorized teacher",
        };
      }

      if (event.status !== "PENDING") {
        return {
          dry_run: true,
          success: false,
          error: `Target event is in ${event.status} status, expected PENDING`,
          event_status: event.status,
        };
      }

      if (event.attempts >= 3) {
        return {
          dry_run: true,
          success: false,
          error: `Target event attempts exhausted (${event.attempts})`,
          attempts: event.attempts,
        };
      }

      const { data: student, error: studentErr } = await supabase
        .from("students")
        .select("id, full_name, parent_phone, has_whatsapp, teacher_id, deleted_at")
        .eq("id", event.student_id)
        .eq("teacher_id", event.teacher_id)
        .maybeSingle();

      if (studentErr || !student || student.deleted_at != null) {
        return {
          dry_run: true,
          success: false,
          error: "Student not found, deleted, or tenant mismatch",
        };
      }

      if (!student.has_whatsapp || !student.parent_phone) {
        return {
          dry_run: true,
          success: false,
          error: "Student has WhatsApp disabled or missing parent phone",
        };
      }

      const rawPhone = formatParentPhone(student.parent_phone);
      if (rawPhone.length < 8) {
        return {
          dry_run: true,
          success: false,
          error: `Invalid parent phone format: ${student.parent_phone}`,
        };
      }

      const { data: sessionData } = await supabase
        .from("teacher_whatsapp_sessions")
        .select("session_name, status, connected_phone")
        .eq("teacher_id", event.teacher_id)
        .maybeSingle();

      const sessionName = sessionData?.session_name;
      const sessionStatus = sessionData?.status;
      if (!sessionName || (sessionStatus !== "WORKING" && sessionStatus !== "CONNECTED")) {
        return {
          dry_run: true,
          success: false,
          error: `WhatsApp session unavailable or not active (session: ${sessionName || "NONE"}, status: ${sessionStatus || "NONE"})`,
        };
      }

      let teacherName: string | null = null;
      let absenceSubject: string | undefined = undefined;
      try {
        const { data: teacherRow } = await supabase
          .from("teachers")
          .select("full_name, subject, educational_stage")
          .eq("id", event.teacher_id)
          .maybeSingle();
        if (teacherRow && typeof teacherRow.full_name === "string" && teacherRow.full_name.trim().length > 0) {
          teacherName = teacherRow.full_name.trim();
        }
        const teacherStage = typeof teacherRow?.educational_stage === "string" ? teacherRow.educational_stage.trim() : "";
        const teacherSubject = typeof teacherRow?.subject === "string" ? teacherRow.subject.trim() : "";
        const isPrimary = teacherStage.includes("ابتدائي");
        const isPrepOrSec = teacherStage.includes("إعدادي") || teacherStage.includes("اعدادي") || teacherStage.includes("ثانوي");

        if (!isPrimary && isPrepOrSec && teacherSubject.length > 0) {
          absenceSubject = teacherSubject;
        }
      } catch (_tErr) {}

      let extraDetails: NotificationExtraDetails | undefined = {
        teacherName,
        subject: inspectType === "ABSENCE" ? absenceSubject : undefined,
      };
      let sourceId = "";
      if (inspectType === "RECITATION") sourceId = event.recitation_id;
      if (inspectType === "EXAM") sourceId = event.exam_id;
      if (inspectType === "RECITATION" && sourceId) {
        try {
          const { data: recData } = await supabase
            .from("recitations")
            .select("title, score, max_score")
            .eq("id", sourceId)
            .eq("teacher_id", event.teacher_id)
            .maybeSingle();
          if (recData) {
            extraDetails = { teacherName, title: recData.title, score: recData.score, maxScore: recData.max_score };
          }
        } catch (_err) {}
      } else if (inspectType === "EXAM" && sourceId) {
        try {
          const { data: exData } = await supabase
            .from("exams")
            .select("exam_name, subject, score, max_score")
            .eq("id", sourceId)
            .eq("teacher_id", event.teacher_id)
            .maybeSingle();
          if (exData) {
            extraDetails = { teacherName, title: exData.exam_name, examName: exData.exam_name, subject: exData.subject, score: exData.score, maxScore: exData.max_score };
          }
        } catch (_err) {}
      }

      const messagePreview = constructNotificationMessage(inspectType, student.full_name, extraDetails);

      return {
        dry_run: true,
        simulation_passed: true,
        event_id: targetEventId,
        event_type: inspectType,
        status: "READY",
        teacher_id: event.teacher_id,
        student: {
          id: student.id,
          full_name: student.full_name,
          parent_phone_masked: student.parent_phone ? `***-${student.parent_phone.slice(-4)}` : null,
          formatted_phone_masked: rawPhone ? `***-${rawPhone.slice(-4)}` : null,
          has_whatsapp: student.has_whatsapp,
        },
        session: {
          session_name: sessionName,
          status: sessionStatus,
          connected_phone_masked: sessionData?.connected_phone ? `***-${sessionData.connected_phone.slice(-4)}` : null,
        },
        message_preview: messagePreview,
        checks: {
          event_exists: true,
          tenant_match: true,
          status_pending: true,
          attempts_valid: true,
          student_valid: true,
          whatsapp_enabled: true,
          session_active: true,
          phone_valid: true,
        },
        rpc_mutations_executed: false,
        waha_called: false,
      };
    } else {
      const dryRunSummary: Record<string, any> = {};
      for (const type of eventTypesToProcess) {
        const tableName = EVENT_TABLE_BY_TYPE[type];
        let query = supabase
          .from(tableName)
          .select("id, status, attempts, created_at, teacher_id")
          .eq("status", "PENDING")
          .lt("attempts", 3);
        if (scopedTeacherId) {
          query = query.eq("teacher_id", scopedTeacherId);
        }
        const { data: pendingItems, error: pErr } = await query.limit(5);
        dryRunSummary[type] = {
          pending_count_preview: pendingItems?.length || 0,
          pending_ids: pendingItems?.map((it: any) => it.id) || [],
          error: pErr?.message || null,
        };
      }
      return {
        dry_run: true,
        simulation_passed: true,
        types_evaluated: eventTypesToProcess,
        summary: dryRunSummary,
        rpc_mutations_executed: false,
        waha_called: false,
      };
    }
  }

  if (!targetEventId) {
    const confirmedReconciliations = await finalizeConfirmedSentReconciliations(supabase, scopedTeacherId);
    results.confirmedReconciliations = confirmedReconciliations;
  }

  results.ackReconciliation = await reconcileLatestWahaMessageAcks(
    supabase,
    config,
    scopedTeacherId
  );

  // Automatic recovery is intentionally disabled. A failed send must be
  // re-requested from Reports through the manual RPC; this prevents Cron from
  // turning FAILED/PROCESSING rows into a new send without teacher action.
  results.recovery = {
    skipped: true,
    reason: "Automatic recovery disabled; manual Reports retry is required",
  };

  const MAX_ITEMS_PER_TYPE_PER_CYCLE = targetEventId ? 1 : 25;

  const rawMaxDuration = parseInt(
    Deno.env.get("WORKER_MAX_CYCLE_DURATION_MS") || Deno.env.get("MAX_CYCLE_DURATION_MS") || "120000",
    10
  );
  const MAX_CYCLE_DURATION_MS = !isNaN(rawMaxDuration) && rawMaxDuration > 0
    ? Math.min(rawMaxDuration, 140000)
    : 120000;

  const cycleStartTime = Date.now();

  for (const type of eventTypesToProcess) {
    const claimRpcByType = {
      ABSENCE: "claim_notification_event_v2",
      HOMEWORK: "claim_homework_notification_event_v2",
      RECITATION: "claim_recitation_notification_event_v2",
      EXAM: "claim_exam_notification_event_v2",
      MONTHLY_REPORT: "claim_monthly_report_notification_event_v2",
    } as const;

    results[type] = {
      claimedCount: 0,
      successCount: 0,
      failedCount: 0,
      processed: [] as Array<{ id: string; outcome: any }>,
      capacityLimitReached: false,
      remainingPendingCount: 0,
      hasMorePending: false,
      completed: false,
    };

    if (targetEventId) {
      const tableName = EVENT_TABLE_BY_TYPE[type];
      const { data: targetEvent, error: targetErr } = await supabase
        .from(tableName)
        .select("id, status, attempts, created_at, teacher_id, manual_send_requested_at, manual_send_requested_by, manual_send_request_key")
        .eq("id", targetEventId)
        .maybeSingle();

      if (targetErr || !targetEvent) {
        results[type].error = `Target event ${targetEventId} not found in ${tableName}`;
        break;
      }

      if (scopedTeacherId && targetEvent.teacher_id !== scopedTeacherId) {
        results[type].error = "Tenant boundary violation: event does not belong to authorized teacher";
        break;
      }

      if (targetEvent.status !== "PENDING") {
        results[type].error = `Target event is in ${targetEvent.status} status, cannot claim`;
        break;
      }

      if (targetEvent.attempts >= 3) {
        results[type].error = `Target event attempts exhausted (${targetEvent.attempts})`;
        break;
      }

      if (!hasManualNotificationAuthorization(targetEvent)) {
        results[type].error = "Target event has no complete manual Reports authorization";
        break;
      }

      let oldestQuery = supabase
        .from(tableName)
        .select("id")
        .eq("status", "PENDING")
        .lt("attempts", 3);
      if (scopedTeacherId) {
        oldestQuery = oldestQuery.eq("teacher_id", scopedTeacherId);
      }
      const { data: oldestPending } = await oldestQuery
        .order("created_at", { ascending: true })
        .order("id", { ascending: true })
        .limit(1)
        .maybeSingle();

      if (!oldestPending || oldestPending.id !== targetEventId) {
        results[type].error = `Targeted claim aborted safely: next eligible queue item is ${oldestPending?.id || "NONE"}, not ${targetEventId}. Cannot claim target without claiming older items first.`;
        break;
      }
    }

    let itemsProcessedForType = 0;

    while (itemsProcessedForType < MAX_ITEMS_PER_TYPE_PER_CYCLE) {
      const elapsed = Date.now() - cycleStartTime;
      if (elapsed >= MAX_CYCLE_DURATION_MS) {
        console.warn(
          `Worker cycle time budget reached (${elapsed}ms elapsed >= ${MAX_CYCLE_DURATION_MS}ms budget); yielding cycle safely.`
        );
        results[type].capacityLimitReached = true;
        break;
      }

      try {
        let rpcName: string = claimRpcByType[type];
        let rpcParams: Record<string, any> = {};

        if (scopedTeacherId) {
          rpcName = "claim_notification_event_v2_core";
          rpcParams = {
            p_event_type: type,
            p_teacher_id: scopedTeacherId,
          };
        }

        let { data, error } = await supabase.rpc(rpcName, rpcParams);

        if (error && scopedTeacherId && error.message.includes("p_teacher_id")) {
          const wrapperRes = await supabase.rpc(claimRpcByType[type], { p_teacher_id: scopedTeacherId });
          data = wrapperRes.data;
          error = wrapperRes.error;
        }

        if (error) {
          results[type].error = `Claim error: ${error.message}`;
          break;
        }

        if (!data) {
          break;
        }

        const claimedEvent = data.event;
        if (!hasManualNotificationAuthorization(claimedEvent)) {
          results[type].error = "Claim RPC returned an event without complete manual Reports authorization";
          break;
        }
        if (
          !claimedEvent ||
          !data.attempt_id ||
          !data.claim_token ||
          !data.logical_notification_key ||
          !data.provider_idempotency_key
        ) {
          results[type].error = "Claim response missing durable lease data";
          break;
        }

        if (scopedTeacherId && claimedEvent.teacher_id !== scopedTeacherId) {
          console.error(
            `SECURITY ALERT: Claimed event ${claimedEvent.id} belonging to teacher ${claimedEvent.teacher_id} while scoped to teacher ${scopedTeacherId}. Rejecting processing!`
          );
          results[type].error = "Tenant isolation violation: claimed event does not match authorized teacher";
          break;
        }

        if (targetEventId && claimedEvent.id !== targetEventId) {
          console.error(`SECURITY ALERT: Claimed event ${claimedEvent.id} does not match target ${targetEventId}!`);
          results[type].error = "Claimed event does not match requested targetEventId";
          break;
        }

        const outcome = await processNotificationEvent({
          supabase,
          wahaBaseUrl: config.wahaBaseUrl,
          wahaApiKey: config.wahaApiKey,
          eventType: type,
          event: claimedEvent,
          attemptId: data.attempt_id,
          claimToken: data.claim_token,
          logicalNotificationKey: data.logical_notification_key,
          providerIdempotencyKey: data.provider_idempotency_key,
          scopedTeacherId,
        });

        results[type].claimedCount += 1;
        results[type].processed.push({ id: claimedEvent.id, outcome });
        if (outcome.success) {
          results[type].successCount += 1;
        } else {
          results[type].failedCount += 1;
        }
        itemsProcessedForType += 1;

        if (targetEventId) {
          break;
        }

        const rawDelay = parseInt(Deno.env.get("WHATSAPP_SEND_DELAY_MS") || "10000", 10);
        const whatsappSendDelayMs = !isNaN(rawDelay) && rawDelay >= 0 ? rawDelay : 10000;

        let hasMorePending = false;
        try {
          let pendingCheckQuery = supabase
            .from(EVENT_TABLE_BY_TYPE[type])
            .select("id", { count: "exact", head: true })
            .eq("status", "PENDING")
            .not("manual_send_requested_at", "is", null)
            .not("manual_send_requested_by", "is", null)
            .not("manual_send_request_key", "is", null)
            .lt("attempts", 3);
          if (scopedTeacherId) {
            pendingCheckQuery = pendingCheckQuery.eq("teacher_id", scopedTeacherId);
          }
          const { count } = await pendingCheckQuery;
          if (count && count > 0) {
            hasMorePending = true;
          }
        } catch (_err) {
          hasMorePending = false;
        }

        if (hasMorePending && whatsappSendDelayMs > 0) {
          const elapsed = Date.now() - cycleStartTime;
          const remainingBudget = MAX_CYCLE_DURATION_MS - elapsed;
          if (remainingBudget <= whatsappSendDelayMs) {
            console.warn(
              `Insufficient time budget remaining (${remainingBudget}ms) for inter-message delay (${whatsappSendDelayMs}ms); yielding cycle safely.`
            );
            results[type].capacityLimitReached = true;
            break;
          }
          await new Promise((resolve) => setTimeout(resolve, whatsappSendDelayMs));
        }
      } catch (e: any) {
        results[type].error = `Claim error: ${e.message}`;
        break;
      }
    }

    if (includeQueueCounts) {
      try {
        let pendingCountQuery = supabase
          .from(EVENT_TABLE_BY_TYPE[type])
          .select("id", { count: "exact", head: true })
          .eq("status", "PENDING")
          .not("manual_send_requested_at", "is", null)
          .not("manual_send_requested_by", "is", null)
          .not("manual_send_request_key", "is", null)
          .lt("attempts", 3);
        if (scopedTeacherId) {
          pendingCountQuery = pendingCountQuery.eq("teacher_id", scopedTeacherId);
        }
        const { count } = await pendingCountQuery;
        results[type].remainingPendingCount = count ?? 0;
        results[type].hasMorePending = (count ?? 0) > 0;
        results[type].completed = (count ?? 0) === 0 && results[type].failedCount === 0;
      } catch (_err) {
      }
    }
  }

  let totalSuccess = 0;
  let totalFailed = 0;
  let totalRemaining = 0;
  let anyCapacityLimit = false;

  for (const type of eventTypesToProcess) {
    if (results[type]) {
      totalSuccess += results[type].successCount || 0;
      totalFailed += results[type].failedCount || 0;
      totalRemaining += results[type].remainingPendingCount || 0;
      if (results[type].capacityLimitReached) anyCapacityLimit = true;
    }
  }

  results.cycleMetadata = {
    durationMs: Date.now() - cycleStartTime,
    maxBudgetMs: MAX_CYCLE_DURATION_MS,
    whatsappSendDelayMs: parseInt(Deno.env.get("WHATSAPP_SEND_DELAY_MS") || "10000", 10),
    totalSuccess,
    totalFailed,
    totalRemaining,
    capacityLimitReached: anyCapacityLimit,
    queueCountsIncluded: includeQueueCounts,
    allCompleted: includeQueueCounts
      ? totalRemaining === 0 && totalFailed === 0
      : null,
  };

  return results;
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { status: 200, headers: corsHeaders });
  }

  if ((Deno.env.get("NOTIFICATION_WORKER_DISABLED") || "").toLowerCase() === "true") {
    return new Response(
      JSON.stringify({
        ok: false,
        disabled: true,
        reason: "notification worker temporarily disabled",
      }),
      {
        status: 503,
        headers: corsHeaders,
      },
    );
  }

  const cronSecret = Deno.env.get("CRON_SECRET") || "";
  const workerSecret = Deno.env.get("WORKER_SECRET") || "";
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") || "";
  const supabaseUrl = Deno.env.get("SUPABASE_URL") || "";
  const supabaseAnonKey = Deno.env.get("SUPABASE_ANON_KEY") || "";

  const adminSupabase = createClient(supabaseUrl, serviceRoleKey, {
    auth: { persistSession: false },
  });

  const authResult = await evaluateRequestAuth(
    req,
    {
      cronSecret,
      workerSecret,
      supabaseUrl,
      supabaseAnonKey,
      serviceRoleKey,
    },
    adminSupabase,
  );

  if (!authResult.isAuthorized) {
    return new Response(
      JSON.stringify({ ok: false, error: authResult.error || "Unauthorized" }),
      {
        status: authResult.statusCode || 401,
        headers: corsHeaders,
      },
    );
  }

  let requestOptions: WorkerCycleOptions = {};
  if (req.method === "POST") {
    try {
      const rawText = await req.text();
      if (rawText && rawText.trim().length > 0) {
        const body = JSON.parse(rawText);
        if (body && typeof body === "object") {
          if (body.dry_run !== undefined) {
            if (typeof body.dry_run !== "boolean") {
              return new Response(
                JSON.stringify({ ok: false, error: "Invalid dry_run parameter: must be a boolean" }),
                { status: 400, headers: corsHeaders }
              );
            }
            requestOptions.dryRun = body.dry_run;
          }

          if (body.event_type !== undefined && body.event_type !== null) {
            const validTypes = ["ABSENCE", "HOMEWORK", "RECITATION", "EXAM", "MONTHLY_REPORT"];
            if (typeof body.event_type !== "string" || !validTypes.includes(body.event_type)) {
              return new Response(
                JSON.stringify({
                  ok: false,
                  error: `Invalid event_type parameter: must be one of ${validTypes.join(", ")}`,
                }),
                { status: 400, headers: corsHeaders }
              );
            }
            requestOptions.eventType = body.event_type as any;
          }

          if (body.event_id !== undefined && body.event_id !== null) {
            const uuidRegex = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
            if (typeof body.event_id !== "string" || !uuidRegex.test(body.event_id.trim())) {
              return new Response(
                JSON.stringify({ ok: false, error: "Invalid event_id parameter: must be a valid UUID" }),
                { status: 400, headers: corsHeaders }
              );
            }
            requestOptions.eventId = body.event_id.trim();

            if (authResult.mode !== "SCOPED_TEACHER" || !authResult.teacherId) {
              return new Response(
                JSON.stringify({
                  ok: false,
                  error: "Targeted event execution requires an authenticated teacher session",
                }),
                { status: 403, headers: corsHeaders }
              );
            }
          }
        }
      }
    } catch (parseErr: any) {
      return new Response(
        JSON.stringify({ ok: false, error: `Invalid JSON payload: ${parseErr?.message || String(parseErr)}` }),
        { status: 400, headers: corsHeaders }
      );
    }
  }

  const config: WorkerConfig = {
    supabaseUrl,
    serviceRoleKey,
    workerSecret: workerSecret || cronSecret,
    wahaBaseUrl: (Deno.env.get("WAHA_BASE_URL") || "").replace(/\/+$/, ""),
    wahaApiKey: Deno.env.get("WAHA_API_KEY") || "",
  };

  try {
    const summary = await runWorkerCycle(config, authResult.teacherId, requestOptions);
    return new Response(
      JSON.stringify({
        ok: true,
        mode: authResult.mode,
        teacherId: authResult.teacherId || null,
        dry_run: requestOptions.dryRun || false,
        summary,
      }),
      {
        status: 200,
        headers: corsHeaders,
      },
    );
  } catch (err: any) {
    return new Response(
      JSON.stringify({ ok: false, error: err.message || String(err) }),
      {
        status: 500,
        headers: corsHeaders,
      },
    );
  }
});



import { createClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";
import {
  isDeletableRequestStatus,
  isEightDigitDeletionOtp,
  normalizeTeacherDeletionAction,
  normalizeTeacherDeletionEmail,
} from "./logic.ts";

const projectUrl = Deno.env.get("SUPABASE_URL") ?? "";
const anonKey = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "content-type, apikey, x-client-info",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Cache-Control": "no-store",
};
const json = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), { status, headers: { ...cors, "Content-Type": "application/json" } });

const privacyPage = `<!doctype html>
<html lang="ar" dir="rtl"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="robots" content="noindex"><title>الخصوصية وطلب حذف الحساب | مدار للمدرس</title>
<style>
:root{color-scheme:light}*{box-sizing:border-box}body{margin:0;padding:24px;background:#f4f2ec;color:#17243b;font-family:Tahoma,Arial,sans-serif;line-height:1.9}
main{max-width:860px;margin:auto;background:#fff;border:1px solid #e7e2d6;border-radius:22px;padding:clamp(20px,4vw,38px)}
h1,h2{color:#0f2347;line-height:1.45}h1{font-size:28px}h2{font-size:19px;margin-top:30px}
p,li{color:#4b5565}.meta{font-size:13px;color:#7b8492}.warning{background:#fff7e5;border-right:4px solid #a97b1e;border-radius:10px;padding:14px;color:#72551c}
section{margin-top:24px;padding-top:10px;border-top:1px solid #ece8df}
label{display:block;font-weight:700;margin:12px 0 6px}input,select{width:100%;border:1px solid #cbd2dc;border-radius:10px;padding:13px;font:inherit;background:white}
button{border:0;border-radius:10px;padding:13px 18px;background:#0f2347;color:white;font:inherit;font-weight:700;cursor:pointer;margin-top:12px}
button.secondary{background:#f3f4f6;color:#17243b;border:1px solid #d8dde5}
#status{padding:12px;border-radius:10px;background:#f4f6f9;white-space:pre-wrap;margin-top:14px;min-height:46px}
code{direction:ltr;display:inline-block}
</style></head><body><main>
<h1>سياسة الخصوصية وطلب حذف الحساب — مدار للمدرس</h1>
<p class="meta">نسخة تشغيلية أولية — آخر تحديث: 25 ديسمبر 2026</p>
<div class="warning"><strong>تنبيه قبل النشر العام:</strong> يجب على مالك المنتج استكمال الاسم القانوني للجهة المطوّرة، وبريد دعم وخصوصية فعّال، ومدد الاحتفاظ الدقيقة بالبيانات والنسخ الاحتياطية. لا تستخدم هذه الصفحة كإفصاح نهائي في Google Play قبل استكمال هذه البيانات والتحقق من إعدادات كل SDK.</div>

<section><h2>1. الجهة المسؤولة والتواصل</h2>
<p>التطبيق: مدار للمدرس. الجهة المسؤولة عن معالجة البيانات: [يُستكمل بالاسم القانوني/التجاري المسجل لمالك التطبيق]. بريد الخصوصية والدعم: [يُستكمل ببريد فعّال تتم مراقبته].</p></section>

<section><h2>2. البيانات التي يعالجها التطبيق</h2>
<ul>
<li>الحساب: الاسم والبريد ورقم الهاتف والمرحلة التعليمية والمواد وصورة الحساب وبيانات المصادقة والجلسة.</li>
<li>الطلاب والعلاقات: أسماء الطلاب وأكوادهم وصفوفهم ومجموعاتهم وبيانات التواصل التي يضيفها المدرس وروابط الطلاب بأولياء الأمور والمدرسين.</li>
<li>التعليم: الحضور والغياب والتأخير والتسميع والدرجات والاختبارات والواجبات والتسليمات والجداول والتقارير وسجل التقدم.</li>
<li>المدفوعات: الرسوم والمستحقات والتحصيلات الجزئية والإيصالات وسجل المعاملات.</li>
<li>التواصل: الرسائل والمشاركون وحالات القراءة والمرفقات التي يختار المستخدم إرسالها.</li>
<li>التشغيل: رموز FCM وإعدادات الإشعارات وسجلات المزامنة ومحاولات التسليم والتشخيص والأخطاء الفنية.</li>
</ul></section>

<section><h2>3. أغراض الاستخدام</h2>
<p>تُستخدم البيانات لإنشاء حساب المدرس والتحقق منه، وإدارة العملية التعليمية، وربط الطالب بولي الأمر، وتسجيل الحضور والتقييمات والمدفوعات، وتشغيل الرسائل والإشعارات والمزامنة، وتأمين الخدمة ومنع إساءة الاستخدام ومعالجة الأعطال.</p></section>

<section><h2>4. مزودو الخدمات ومشاركة البيانات</h2>
<ul>
<li>Supabase: المصادقة وقاعدة البيانات وRealtime والتخزين والوظائف الخلفية (المشروع مستضاف في منطقة eu-west-2).</li>
<li>Firebase Cloud Messaging: إرسال إشعارات Android.</li>
<li>WAHA على AWS وWhatsApp/Meta: تمرير رسائل WhatsApp التي يختار المدرس إرسالها أو تفعيلها.</li>
<li>تُشارك السجلات التعليمية فقط مع الأطراف المرتبطين بها وبحسب أذوناتهم، ولا يعني ذلك بيع البيانات.</li>
</ul></section>

<section><h2>5. التخزين والأمان والعمل دون إنترنت</h2>
<p>يستخدم التطبيق قاعدة Room محلية مشفرة عبر SQLCipher ومفتاح محمي بواسطة Android Keystore في الإصدارات التي تتضمن ترحيل التشفير. تُحفظ بعض العمليات محليًا للعمل دون اتصال ثم تُزامن عند عودة الاتصال. تظل المصادقة وتغيير الصلاحيات والعمليات الخادمية الحساسة خاضعة للتحقق من الخادم. لا تُعد روابط المرفقات الخاصة ملفات عامة.</p></section>

<section><h2>6. مدة الاحتفاظ</h2>
<p>تُحدد مدة الاحتفاظ لكل فئة وفق الالتزامات القانونية والتشغيلية وحقوق الطلاب وأولياء الأمور والمدرسين. مدد الاحتفاظ الدقيقة للنسخ الاحتياطية والسجلات المالية والرسائل والسجلات التقنية: [يجب اعتمادها ونشرها من مالك المنتج قبل النشر العام]. عند طلب حذف حساب المدرس، تُراجع السجلات المرتبطة قبل الإزالة؛ وقد تُحفظ أو تُجهّل بعض السجلات التعليمية أو المالية التي تخص أطرافًا أخرى أو يلزم الاحتفاظ بها، مع توثيق سبب ذلك.</p></section>

<section><h2>7. طلب حذف حساب المدرس</h2>
<p>يمكن لصاحب الحساب تقديم طلب حذف مستقل من هذه الصفحة حتى بعد إزالة التطبيق. نرسل رمز تحقق من 8 أرقام إلى البريد الإلكتروني المرتبط بالحساب. بعد التحقق، يُسجّل الطلب ويُعلّق حساب المدرس لحين مراجعة السجلات التعليمية والعائلية والمالية والمرفقات. لا تنفّذ هذه الصفحة حذفًا أعمى للسجلات المرتبطة بطلاب أو أولياء أمور آخرين. سيُراجع الطلب وتُوثق البيانات التي حُذفت أو جرى إخفاء هويتها أو الاحتفاظ بها وسبب الاحتفاظ.</p>
<p>يمكن إلغاء الطلب من الصفحة نفسها باستخدام رمز تحقق جديد ما دام لم يُعتمد نهائيًا.</p>
<form id="deletionForm">
<label for="email">البريد الإلكتروني المسجل بحساب المدرس</label><input id="email" type="email" maxlength="254" autocomplete="email" required>
<label for="otp">رمز التحقق المكوّن من 8 أرقام</label><input id="otp" inputmode="numeric" pattern="[0-9]{8}" maxlength="8" autocomplete="one-time-code" placeholder="••••••••" required>
<label for="action">الإجراء</label><select id="action"><option value="CONFIRM_DELETE_REQUEST">تأكيد طلب حذف الحساب</option><option value="CANCEL_DELETE_REQUEST">إلغاء طلب حذف سابق</option></select>
<button type="button" id="sendOtp">إرسال رمز التحقق</button>
<button type="submit" id="submitRequest" class="secondary">تأكيد</button>
</form><div id="status" role="status" aria-live="polite">أدخل بريد الحساب ثم اطلب رمز التحقق.</div>
</section>

<section><h2>8. حقوق المستخدم والتحديثات</h2>
<p>يمكن لصاحب الحساب طلب الاطلاع على بياناته أو تصحيحها أو حذفها، مع مراعاة الحقوق والالتزامات المتعلقة بأطراف أخرى. ستُنشر أي تغييرات جوهرية في هذه الصفحة مع تاريخ تحديث جديد.</p></section>

<script>
(function(){
 const status=document.getElementById("status"),send=document.getElementById("sendOtp"),form=document.getElementById("deletionForm"),submit=document.getElementById("submitRequest");
 let otpSent=false;
 function message(text){status.textContent=text;}
 async function post(body){
  const response=await fetch(location.href,{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify(body)});
  const data=await response.json().catch(()=>({}));
  if(!response.ok||data.success!==true)throw new Error(data.message||"تعذر إكمال الطلب. حاول مرة أخرى.");
  return data;
 }
 send.addEventListener("click",async function(){
  const email=document.getElementById("email").value.trim().toLowerCase();
  send.disabled=true;message("جارٍ إرسال رمز التحقق...");
  try{await post({action:"REQUEST_OTP",email});otpSent=true;message("إن كان البريد مرتبطًا بحساب مدرس في مدار، فستصلك رسالة تحتوي رمز تحقق. أدخل الرمز ثم أكد الإجراء.");}
  catch(error){message(error.message||"تعذر إرسال الرمز.");}
  finally{send.disabled=false;}
 });
 form.addEventListener("submit",async function(event){
  event.preventDefault();
  const email=document.getElementById("email").value.trim().toLowerCase(),token=document.getElementById("otp").value.trim(),action=document.getElementById("action").value;
  if(!otpSent){message("اطلب رمز التحقق أولًا.");return;}
  submit.disabled=true;message("جارٍ التحقق من الرمز...");
  try{const result=await post({action,email,token});message(result.message||"تم إتمام الطلب.");form.reset();otpSent=false;}
  catch(error){message(error.message||"تعذر إتمام الطلب.");}
  finally{submit.disabled=false;}
 });
})();
</script></main></body></html>`;

async function handlePost(req: Request): Promise<Response> {
  if (!projectUrl || !anonKey || !serviceRoleKey) {
    console.error("Teacher privacy endpoint configuration missing");
    return json(503, { success: false, message: "خدمة الخصوصية غير متاحة مؤقتًا." });
  }

  let body: Record<string, unknown>;
  try {
    const raw = await req.text();
    if (!raw || raw.length > 8192) return json(400, { success: false, message: "الطلب غير صالح." });
    body = JSON.parse(raw);
  } catch {
    return json(400, { success: false, message: "بيانات الطلب غير صالحة." });
  }

  const action = normalizeTeacherDeletionAction(body.action);
  const email = normalizeTeacherDeletionEmail(body.email);
  if (!action || !email) return json(400, { success: false, message: "تحقق من البريد والإجراء المطلوب." });

  const authClient = createClient(projectUrl, anonKey, {
    auth: { autoRefreshToken: false, persistSession: false },
  });

  if (action === "REQUEST_OTP") {
    const { error } = await authClient.auth.signInWithOtp({
      email,
      options: { shouldCreateUser: false },
    });
    if (error) console.warn("Teacher privacy OTP request did not complete:", error.name);
    // Always return the same response to avoid account enumeration.
    return json(202, {
      success: true,
      message: "إن كان البريد مرتبطًا بحساب مدرس في مدار، فستصلك رسالة تحقق.",
    });
  }

  const token = typeof body.token === "string" ? body.token.trim() : "";
  if (!isEightDigitDeletionOtp(token)) {
    return json(400, { success: false, message: "أدخل رمز التحقق المكوّن من 8 أرقام." });
  }

  const { data: verified, error: verifyError } = await authClient.auth.verifyOtp({
    email,
    token,
    type: "email",
  });
  const user = verified?.user;
  if (verifyError || !user || user.email?.trim().toLowerCase() !== email) {
    return json(401, { success: false, message: "رمز التحقق غير صحيح أو انتهت صلاحيته." });
  }

  const admin = createClient(projectUrl, serviceRoleKey, {
    auth: { autoRefreshToken: false, persistSession: false },
  });

  const { data: teacher, error: teacherError } = await admin
    .from("teachers")
    .select("id,email,account_status")
    .eq("id", user.id)
    .maybeSingle();

  if (teacherError || !teacher || String(teacher.email ?? "").trim().toLowerCase() !== email) {
    console.warn("Teacher deletion request rejected: teacher profile not matched");
    return json(403, { success: false, message: "هذا البريد لا يرتبط بحساب مدرس صالح في مدار." });
  }

  const { data: currentRequests, error: currentError } = await admin
    .from("teacher_account_deletion_requests")
    .select("id,status")
    .eq("teacher_id", user.id)
    .in("status", ["requested", "reviewing"])
    .limit(1);

  if (currentError) {
    console.error("Teacher deletion request lookup failed:", currentError.message);
    return json(503, { success: false, message: "تعذر التحقق من حالة الطلب. حاول لاحقًا." });
  }

  const current = currentRequests?.[0];
  if (action === "CONFIRM_DELETE_REQUEST") {
    if (current && isDeletableRequestStatus(current.status)) {
      const { error: ensureSuspendedError } = await admin
        .from("teachers")
        .update({ account_status: "suspended", updated_at: new Date().toISOString() })
        .eq("id", user.id);
      if (ensureSuspendedError) {
        console.error("Teacher deletion request could not re-suspend account:", ensureSuspendedError.message);
        return json(503, { success: false, message: "يوجد طلب حذف مفتوح لكن تعذر تأمين حالة الحساب. حاول لاحقًا." });
      }
      await authClient.auth.signOut({ scope: "global" }).catch(() => ({ error: new Error("sign_out_failed") }));
      return json(200, {
        success: true,
        message: "يوجد طلب حذف مفتوح بالفعل. تم تأكيد ملكية البريد وتظل بياناتك قيد المراجعة الآمنة.",
      });
    }

    const previousStatus = String(teacher.account_status ?? "active");
    const { data: inserted, error: insertError } = await admin
      .from("teacher_account_deletion_requests")
      .insert({
        teacher_id: user.id,
        teacher_id_snapshot: user.id,
        email_snapshot: email,
        previous_account_status: previousStatus,
        status: "requested",
        request_source: "privacy_web",
      })
      .select("id")
      .single();

    if (insertError || !inserted?.id) {
      console.error("Teacher deletion request insert failed:", insertError?.message ?? "unknown");
      return json(503, { success: false, message: "تعذر تسجيل الطلب. حاول مرة أخرى." });
    }

    const { error: suspendError } = await admin
      .from("teachers")
      .update({ account_status: "suspended", updated_at: new Date().toISOString() })
      .eq("id", user.id);

    if (suspendError) {
      await admin.from("teacher_account_deletion_requests").delete().eq("id", inserted.id);
      console.error("Teacher deletion request account suspension failed:", suspendError.message);
      return json(503, { success: false, message: "تعذر تعليق الحساب بعد تسجيل الطلب. لم يكتمل الإجراء." });
    }

    const { error: revokeError } = await authClient.auth.signOut({ scope: "global" });
    if (revokeError) console.warn("Teacher deletion request could not revoke all refresh sessions:", revokeError.message);

    return json(200, {
      success: true,
      message: "تم تسجيل طلب حذف حسابك وتعليق الحساب لحماية البيانات. ستُراجع السجلات التعليمية والعائلية والمالية أولًا، ولن تُحذف بيانات تخص طلابًا أو أطرافًا أخرى تلقائيًا. يمكنك إلغاء الطلب من الصفحة نفسها قبل اعتماده.",
    });
  }

  if (!current || !isDeletableRequestStatus(current.status)) {
    return json(404, { success: false, message: "لا يوجد طلب حذف مفتوح لهذا الحساب." });
  }

  const previousRequest = await admin
    .from("teacher_account_deletion_requests")
    .select("previous_account_status")
    .eq("id", current.id)
    .maybeSingle();
  const previous = String(previousRequest.data?.previous_account_status ?? "active");
  const safeRestoreStatus = ["active", "pending", "rejected", "suspended"].includes(previous)
    ? previous
    : "suspended";

  const { error: restoreError } = await admin
    .from("teachers")
    .update({ account_status: safeRestoreStatus, updated_at: new Date().toISOString() })
    .eq("id", user.id);

  if (restoreError) {
    console.error("Teacher deletion request account restore failed:", restoreError.message);
    return json(503, { success: false, message: "تعذر إعادة حالة الحساب السابقة؛ يظل طلب الحذف مفتوحًا. تواصل مع الدعم." });
  }

  const { error: cancelError } = await admin
    .from("teacher_account_deletion_requests")
    .update({ status: "cancelled", updated_at: new Date().toISOString() })
    .eq("id", current.id);

  if (cancelError) {
    await admin.from("teachers").update({ account_status: "suspended", updated_at: new Date().toISOString() }).eq("id", user.id);
    console.error("Teacher deletion request cancellation failed:", cancelError.message);
    return json(503, { success: false, message: "تعذر إلغاء الطلب. أُعيد تعليق الحساب لحين إعادة المحاولة." });
  }

  const { error: signOutError } = await authClient.auth.signOut({ scope: "global" });
  if (signOutError) console.warn("Teacher cancellation could not revoke all refresh sessions:", signOutError.message);
  return json(200, {
    success: true,
    message: "تم إلغاء طلب الحذف. سجّل الدخول مرة أخرى للتحقق من حالة حسابك.",
  });
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response(null, { status: 204, headers: cors });
  if (req.method === "GET") {
    return new Response(privacyPage, {
      status: 200,
      headers: {
        ...cors,
        "Content-Type": "text/html; charset=utf-8",
        "X-Content-Type-Options": "nosniff",
        "Referrer-Policy": "no-referrer",
        "Content-Security-Policy": "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; form-action 'none'; base-uri 'none'; frame-ancestors 'none'",
      },
    });
  }
  if (req.method !== "POST") return json(405, { success: false, message: "POST غير مدعوم." });
  return await handlePost(req);
});

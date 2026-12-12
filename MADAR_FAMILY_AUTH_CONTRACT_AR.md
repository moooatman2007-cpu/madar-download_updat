# عقد تكامل مدار فاملي — تسجيل الدخول وربط الأبناء

## عنوان خدمة التسجيل والدخول

`POST {SUPABASE_URL}/functions/v1/madar-family-auth-signup`

استخدم مفتاح Supabase Publishable/Anon من إعدادات التطبيق فقط. لا تضع `service_role` أو أي Secret Key داخل تطبيق الويب أو أندرويد.

الدالة تدعم CORS وطلبات `OPTIONS` للمتصفح.

## دخول ولي الأمر أو الطالب برمز البريد

أرسل طلب رمز دخول لحساب موجود فقط:

```json
{
  "action": "REQUEST_LOGIN_OTP",
  "email": "user@example.com"
}
```

الاستجابة `202` عامة لحماية خصوصية الحسابات. بعد وصول الرمز، تحقق منه من عميل Supabase:

```ts
const { data, error } = await supabase.auth.verifyOtp({
  email,
  token: otpCode,
  type: "email"
});

if (error) throw error;
```

لا تستخدم `signInWithPassword` لحساب لم يتم تعيين كلمة مرور له. الحساب الأبوي الموجود في إنتاج مدار فاملي مؤكد بالبريد، لكن Auth لا يحتوي له على كلمة مرور بعد. بعد نجاح OTP، يستطيع المستخدم اختيار كلمة مرور من داخل التطبيق:

```ts
const { error } = await supabase.auth.updateUser({
  password: newPassword
});
if (error) throw error;
```

هذا يضيف كلمة مرور للحساب الحالي دون إنشاء حساب جديد أو حذف بياناته.

لإعادة إرسال رمز التحقق إلى حساب ولي أمر:

```json
{
  "action": "RESEND_OTP",
  "email": "user@example.com"
}
```

## تسجيل ولي أمر جديد

```json
{
  "accountType": "PARENT",
  "email": "parent@example.com",
  "password": "at-least-8-characters",
  "fullName": "اسم ولي الأمر",
  "phone": "رقم الهاتف"
}
```

الدالة تنشئ هوية Auth ببيانات دور خادمية، وتجهيز `parent_profiles` و`notification_preferences` و`madar_user_role_state`، ثم تطلب رمز تأكيد البريد. لا تنشئ أي سجل مدرس.

## دورة ربط الطالب بالمدرس

1. من جلسة المدرس الموثقة، ينشئ التطبيق دعوة باستخدام RPC:
   `create_student_link_invitation`
   بالمعاملات `p_teacher_student_id` و`p_ttl_hours`.
2. يعرض التطبيق رمز الدعوة لولي الأمر عبر QR أو مشاركة آمنة.
3. بعد تسجيل دخول ولي الأمر، يسترد الرمز عبر RPC:
   `redeem_student_link_code`
   بالمعاملات `p_code` و`p_target_family_student_id = null` و`p_student_display_name` و`p_relationship`.
4. بعد نجاح الاسترداد، اقرأ:
   `get_parent_account_context`, `get_parent_children`, `get_parent_teachers`.

تم اختبار إنشاء دعوة المدرس واسترداد ولي الأمر في معاملة إنتاجية تجريبية تم التراجع عنها؛ لم تُحفظ أي بيانات تجريبية.

## ربط حساب دخول مستقل للطالب

هذا مسار منفصل عن ربط الطالب بالمدرس:
- ولي الأمر ينشئ دعوة حساب الطالب عبر `create_student_account_invitation`.
- الطالب يسجل عبر `madar-family-auth-signup` مع `accountType = "STUDENT"` و`studentInviteCode`.
- الدالة تسترد الدعوة عبر `redeem_student_account_invitation`.

## بعد تسجيل الدخول

حدد نوع الحساب من:
- `get_parent_account_context` لحساب ولي الأمر.
- `get_student_account_context` لحساب الطالب.

لا تعرض واجهة ولي الأمر أو الطالب قبل التحقق من الدور والحالة، ولا تعتمد على `user_metadata` لتحديد صلاحيات الحساب؛ بيانات الدور الموثوقة محفوظة في `app_metadata` وقاعدة البيانات.

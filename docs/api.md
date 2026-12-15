# عقد الـ API — للويب والموبايل

- Base URL: `http://localhost:4000/api`
- كل الطلبات ما عدا `auth` تحتاج الترويسة `Authorization: Bearer <token>`.
- **المبالغ بالقروش** (أعداد صحيحة). التواريخ `YYYY-MM-DD`، والأوقات ISO مع المنطقة الزمنية، مثل `2026-12-15T14:30:00+02:00`.
- شكل الخطأ دائمًا: `{ "error": { "code": "...", "message": "رسالة عربية للعرض", "details"?: ... } }`

| كود HTTP | المعنى في الواجهة |
|---|---|
| 400 `validation_error` | اعرض `details` بجانب الحقول |
| 401 | ارجع لشاشة الدخول |
| 404 | العنصر غير موجود أو يخص مستخدم آخر |
| 409 | تعارض، مثل بريد مسجل أو استحقاق مدفوع |
| 503 `analytics_unavailable` | اعرض "التحليل غير متاح مؤقتًا" مع زر إعادة المحاولة. باقي التطبيق يشتغل عادي |

## الحساب والمستخدم
| Method | Path | الجسم / الملاحظات |
|---|---|---|
| POST | `/auth/register` | `{email, password(8+), full_name, timezone?}` → `{token, user}`. ينشئ الفئات الافتراضية وحساب "النقدية" |
| POST | `/auth/login` | `{email, password}` → `{token, user}` |
| GET | `/me` | بيانات المستخدم والإعدادات |
| PATCH | `/me` | `{full_name?, timezone?, sms_import_enabled?, settings?: {alerts:{budget_limit,due_soon,monthly_summary,daily_summary}, due_soon_days, budget_warn_pct}}` |
| POST | `/me/change-password` | `{current_password, new_password}` |

## الحسابات المالية والفئات والدخل
| Method | Path | ملاحظات |
|---|---|---|
| GET | `/accounts` | كل حساب ومعه `recorded_balance` (رصيد تقديري حسب التسجيل) |
| POST | `/accounts` | `{name, type: bank\|wallet\|cash\|card\|savings, opening_balance?}` |
| PATCH/DELETE | `/accounts/:id` | الحذف مرفوض لو الحساب عليه معاملات، ويُستخدم `is_archived` بدلًا منه |
| GET/POST | `/categories` | `{name, transaction_type: expense\|income}`. الفئات الافتراضية ليها `code` |
| PATCH/DELETE | `/categories/:id` | الفئات الافتراضية لا تُحذف |
| GET | `/income-plans` | |
| PUT | `/income-plans/primary` | `{expected_amount, pay_day(1-31), name?}`. المرتب المتوقع **لا يُحتسب دخلًا** |

## المعاملات
| Method | Path | ملاحظات |
|---|---|---|
| GET | `/transactions` | فلاتر: `from,to,type,status,category_id,account_id,uncategorized=true,q,limit,offset` → `{total, items}` |
| GET | `/transactions/review` | قائمة المراجعة (`pending_review`) |
| GET | `/transactions/:id` | |
| POST | `/transactions` | يدوي: `{type: expense\|income, amount, occurred_at, account_id, category_id?, merchant?, description?}`. بدون فئة يقترحها المصنّف |
| PATCH | `/transactions/:id` | تعديل أو تصحيح الفئة (يصبح `category_source: user`) |
| DELETE | `/transactions/:id` | حذف ناعم. التحويل يتحذف بطرفيه، والاستحقاق المرتبط يرجع غير مدفوع |
| POST | `/transactions/:id/confirm` | `{category_id?, not_duplicate?=true}` |
| POST | `/transactions/:id/reject` | رفض معاملة مستوردة |
| POST | `/transactions/transfers` | `{from_account_id, to_account_id, amount, occurred_at}`. السحب النقدي تحويل إلى حساب النقدية |
| POST | `/transactions/:id/refunds` | `{amount, occurred_at}` على مصروف. لا يتعدى قيمة المصروف |
| POST | `/transactions/:id/link-refund` | `{refund_of}`: تحويل دخل وصل برسالة إلى استرداد لمصروف |

حقول المعاملة المهمة: `status` (`confirmed`/`pending_review`)، و`source` (`manual`/`sms`/`receipt`)، و`category_source` (`user`/`rule`/`model`/`none`)، و`category_confidence`، و`possible_duplicate_of`.

## الاستيراد (الموبايل)
`POST /imports` — حتى 100 عنصر في الطلب:
```json
{ "items": [{
  "fingerprint": "sha256(sender|amount|time|ref)", "sender": "CIB", "source_ref": "REF123",
  "parser_version": "cib-1", "parser_confident": true,
  "type": "expense", "amount": 25000, "occurred_at": "2026-12-15T10:00:00+02:00",
  "merchant": "TALABAT EGYPT", "account_id": "اختياري"
}]}
```
الرد: `{results: [{fingerprint, result: created|duplicate|linked, transaction_id, status, possible_duplicate_of}], classifier_available}`
- `duplicate`: نفس البصمة وصلت قبل كده. آمن إن الموبايل يعيد الإرسال بعد انقطاع الاتصال.
- `linked`: نفس `source_ref` جه من مصدر تاني، فبيتربط بنفس المعاملة من غير ما تتكرر.
- يرجع 403 `import_disabled` لو المستخدم موقف الاستيراد.

## الالتزامات
| Method | Path | ملاحظات |
|---|---|---|
| GET | `/obligations` | ومعاه `next_due_date` و`paid_count` |
| POST | `/obligations` | `{name, kind: rent\|bill\|subscription\|installment\|other, amount, recurrence: once\|weekly\|monthly\|yearly, start_date, end_date?, occurrences_count?, category_id?}` |
| PATCH/DELETE | `/obligations/:id` | تغيير المبلغ يسري على غير المدفوع فقط |
| GET | `/obligations/occurrences` | `from,to,status` |
| POST | `/obligations/occurrences/:id/pay` | `{transaction_id}` لربط معاملة موجودة، أو `{account_id, occurred_at, amount?}` لإنشاء معاملة دفع |
| POST | `/obligations/occurrences/:id/skip` | |

## الميزانية والأهداف
| Method | Path | ملاحظات |
|---|---|---|
| GET | `/budgets/current` | تتعمل تلقائيًا للدورة الحالية → `{period_start, period_end, opening_allocation, savings_allocation, limits[], next_income_date}` |
| PATCH | `/budgets/current` | `{opening_allocation?, savings_allocation?}` |
| PUT | `/budgets/current/limits` | `{limits: [{category_id, amount_limit}]}` (استبدال كامل) |
| GET/POST | `/goals` | `{name, target_amount, target_date, initial_saved?}`. كل هدف معاه `saved` |
| POST | `/goals/:id/contributions` | `{amount}` (السالب يعني سحب) |
| GET | `/goals/:id/progress?extra_per_cycle=` | المطلوب لكل دورة، والفجوة عن الخطة، وسيناريو الخفض |

## التحليلات (من خدمة Python)
| Method | Path | ملاحظات |
|---|---|---|
| GET | `/analytics/cycle` | **الداشبورد الرئيسية**، والمثال تحت |
| GET | `/analytics/report?from&to` | `series.daily/weekly/monthly`، و`top_categories`، و`high_spend_days`، و`comparison` |
| GET | `/analytics/monthly-summary?month=YYYY-MM` | `summary_lines[]` جاهزة للعرض |
| POST | `/analytics/scenarios/purchase` | `{mode: cash\|installment, price, down_payment?, installment_amount?, installments_count?, first_due_date?, fees?}` → `before/after/current_cycle_impact/future_commitments`. **لا يسجل معاملة** |

مثال `/analytics/cycle`:
```json
{ "currency": "EGP", "available_to_spend": 500000, "daily_available": 25000, "days_remaining": 20,
  "shortfall": 0, "income_received": 1500000, "net_expenses": 500000, "upcoming_obligations": 300000,
  "savings_allocation": 200000, "pending_review_count": 2,
  "forecast": { "status": "ok", "avg_daily_spend": 50000, "projected_spend": 1000000, "projected_shortfall": 500000 },
  "category_usage": [{ "name": "البقالة", "limit": 250000, "spent": 300000, "used_pct": 120.0, "status": "exceeded" }],
  "warnings": ["pending_transactions_excluded"], "calculation_version": "1.0" }
```
قيم `warnings` اللي محتاجة رسالة في الواجهة:
- `next_income_date_missing`: "حدد موعد دخلك لحساب المتاح اليومي"
- `pending_transactions_excluded`: "يوجد X معاملات بانتظار المراجعة وغير محتسبة"
- `income_date_reached`: "النهارده يوم الدخل"

## التنبيهات والبيانات
| Method | Path | ملاحظات |
|---|---|---|
| GET | `/alerts?unread=true` | `kind`: `budget_warning`، `budget_exceeded`، `due_soon`، `shortfall`، `monthly_summary` |
| POST | `/alerts/:id/read` ، `/alerts/read-all` | |
| GET | `/data/status` | آخر مزامنة، وعدد المعاملات المعلقة وغير المصنفة والمكررات المحتملة |
| GET | `/data/export?format=json\|csv` | |
| DELETE | `/data/account` | `{password}`. حذف نهائي لكل البيانات |

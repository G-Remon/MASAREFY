# مصاريفي — Masarefy

نظام إدارة المصروفات الشخصية والتحليلات المالية: تطبيق أندرويد + لوحة ويب + باك إند + خدمة تحليل Python.

## هيكل المشروع

| المجلد | المسؤول | التقنية | الحالة |
|---|---|---|---|
| `backend/` | أعضاء الباك إند 1 و2 و3 | Node.js + TypeScript + Express + PostgreSQL | ✅ المرحلة 1–3 |
| `analytics/` | محلل البيانات + عضو AI | Python + FastAPI + Pandas + scikit-learn | ✅ الحسابات + المصنّف |
| `web/` | مطور الويب | React + TypeScript | ⏳ القادم |
| `mobile/` | مطور الموبايل | Kotlin + Jetpack Compose | ✅ التطبيق كامل + 38 اختبار |
| `docs/` | الكل | — | قرارات التصميم + عقد الـ API |
| `brand/` | الكل | SVG + tokens.json | اللوجو والألوان والخطوط |

## التشغيل السريع (Docker)

```bash
docker compose up --build
# الباك إند:  http://localhost:4000/api/health
```

## التشغيل بدون Docker (للتطوير)

```bash
# 1) PostgreSQL 16 شغال وفيه قاعدة اسمها masarefy

# 2) خدمة التحليل
cd analytics
pip install -r requirements.txt
python -m app.classifier.model        # تدريب المصنّف وكتابة تقرير التقييم
uvicorn app.main:app --port 8000

# 3) الباك إند
cd backend
cp .env.example .env                  # عدّل القيم
npm install
npm run migrate
npm run dev                           # http://localhost:4000
```

## الاختبارات

```bash
cd analytics && python -m pytest -q   # 23 اختبار للحسابات والعقد
cd backend && npm test                # 16 اختبار قبول كامل (يحتاج PostgreSQL: TEST_DATABASE_URL)
```

اختبارات الباك إند تشغّل خدمة Python الحقيقية تلقائيًا، وتغطي كل اختبارات القبول في صفحة 12 من المقترح:
مثال صفحة 4، منع الخصم المزدوج، الاستيراد المكرر، العجز، الشهر الفارغ، موعد دخل غير محدد، توقف خدمة Python، عزل المستخدمين، التصدير والحذف.

## قواعد مهمة لكل الفريق

- **كل المبالغ بالقروش** (عدد صحيح). `150000` = 1,500 جنيه. الواجهات هي اللي تقسم على 100 للعرض.
- **القيمة `null` معناها "غير متاحة"** ولا تُعرض كصفر (مثلاً `daily_available: null` لما موعد الدخل مش محدد).
- **الحسابات المالية في Python فقط.** الواجهات تعرض وتنسق، ولا تعيد حساب أي رقم.
- **الرسالة تتحلل على الموبايل.** الباك إند يستقبل الحقول فقط (المبلغ، التاجر، الوقت، البصمة)، والنص الخام لا يخرج من الهاتف.

التفاصيل في [`docs/decisions.md`](docs/decisions.md) و[`docs/api.md`](docs/api.md).

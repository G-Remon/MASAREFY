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

## التشغيل لأول مرة (أسهل طريقة)

**محتاج على جهازك:** [Git](https://git-scm.com) و [Docker Desktop](https://www.docker.com/products/docker-desktop/). ولتطبيق الموبايل: [Android Studio](https://developer.android.com/studio).

### 1. السيرفر (قاعدة البيانات + الباك إند + خدمة التحليل)
```bash
git clone https://github.com/G-Remon/MASAREFY.git
cd MASAREFY
docker compose up --build
```
- أول مرة بتاخد كام دقيقة علشان تنزل كل حاجة.
- لما يظهر `Masarefy API on :4000` يبقى السيرفر شغال. افتح http://localhost:4000/api/health ولازم تلاقي `{"status":"ok"}`.
- الجداول بتتعمل لوحدها، ومش محتاج تعمل أي حاجة في قاعدة البيانات.
- للإيقاف اضغط `Ctrl+C`. ولو عايز تمسح كل البيانات وتبدأ من الأول: `docker compose down -v`.

> لو ظهر خطأ إن المنفذ `5432` أو `4000` مستخدم، يبقى عندك PostgreSQL أو برنامج تاني شغال عليه. اقفله، أو غيّر الرقم الأول في `ports` جوه `docker-compose.yml`.

### 2. تطبيق الموبايل
**الطريقة الأولى: تثبيت مباشر**
- افتح فولدر `mobile/` في Android Studio، واستنى الـ Gradle Sync يخلص.
- شغّل التطبيق على المحاكي أو على موبايل متوصل بالكابل.

**الطريقة التانية: APK من غير Android Studio**
```bash
cd mobile
./gradlew assembleDebug        # على Windows: gradlew.bat assembleDebug
```
الملف بيطلع في `mobile/app/build/outputs/apk/debug/app-debug.apk`، انقله للموبايل وثبّته.

**توصيل التطبيق بالسيرفر:**
- **المحاكي:** بيوصل تلقائي.
- **موبايل حقيقي:** لازم يكون على نفس الواي فاي بتاع اللابتوب. في شاشة الدخول اضغط **"إعدادات السيرفر"** واكتب IP اللابتوب ومعاه `:4000`، مثلًا `192.168.1.5:4000`.
  - تعرف الـ IP على Windows بالأمر `ipconfig`، وعلى Mac أو Linux بالأمر `ifconfig`.
  - لو ما وصلش، اسمح لـ Docker في الـ Firewall بتاع Windows.

### 3. جرّب
اعمل حساب جديد من التطبيق، وحدد المرتب وميعاده، وسجّل كام مصروف. الشاشة الرئيسية هتوريك المتاح للصرف.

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
cd analytics && python -m pytest -q   # 27 اختبار للحسابات والعقد وأداة التنقيح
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

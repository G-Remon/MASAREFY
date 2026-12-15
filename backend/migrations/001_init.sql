-- =====================================================================
-- 001_init.sql — المخطط الأساسي لقاعدة البيانات
-- كل المبالغ مخزنة بالقروش (BIGINT) لتجنب أخطاء الكسور العشرية.
-- 1 جنيه = 100 قرش.
-- الملكية مفروضة على مستوى القاعدة بمفاتيح مركبة (user_id, id)
-- بحيث لا يمكن ربط معاملة مستخدم بحساب أو فئة مستخدم آخر.
-- =====================================================================

CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- ---------------------------------------------------------------- User
CREATE TABLE users (
  user_id        UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  email          TEXT NOT NULL UNIQUE,
  password_hash  TEXT NOT NULL,
  full_name      TEXT NOT NULL,
  timezone       TEXT NOT NULL DEFAULT 'Africa/Cairo',
  currency       CHAR(3) NOT NULL DEFAULT 'EGP',
  sms_import_enabled BOOLEAN NOT NULL DEFAULT TRUE,
  settings       JSONB NOT NULL DEFAULT '{"alerts":{"budget_limit":true,"due_soon":true,"monthly_summary":true,"daily_summary":false},"due_soon_days":3,"budget_warn_pct":80}'::jsonb,
  last_sync_at   TIMESTAMPTZ,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ------------------------------------------------------ FinancialAccount
CREATE TABLE financial_accounts (
  account_id      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id         UUID NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
  name            TEXT NOT NULL,
  type            TEXT NOT NULL CHECK (type IN ('bank','wallet','cash','card','savings')),
  opening_balance BIGINT NOT NULL DEFAULT 0,
  is_archived     BOOLEAN NOT NULL DEFAULT FALSE,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (user_id, account_id),
  UNIQUE (user_id, name)
);

-- ---------------------------------------------------------- IncomePlan
-- الدخل المتوقع فقط — لا يُعامل كدخل مستلم أبدًا.
CREATE TABLE income_plans (
  income_plan_id  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id         UUID NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
  name            TEXT NOT NULL DEFAULT 'المرتب',
  expected_amount BIGINT NOT NULL CHECK (expected_amount >= 0),
  pay_day         SMALLINT NOT NULL CHECK (pay_day BETWEEN 1 AND 31),
  is_primary      BOOLEAN NOT NULL DEFAULT TRUE,
  is_active       BOOLEAN NOT NULL DEFAULT TRUE,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX one_primary_income_per_user
  ON income_plans(user_id) WHERE is_primary AND is_active;

-- ------------------------------------------------------------ Category
CREATE TABLE categories (
  category_id      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id          UUID NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
  name             TEXT NOT NULL,
  code             TEXT,               -- رمز ثابت للفئات الافتراضية يستخدمه المصنّف (food, transport...)
  transaction_type TEXT NOT NULL CHECK (transaction_type IN ('expense','income')),
  is_default       BOOLEAN NOT NULL DEFAULT FALSE,
  UNIQUE (user_id, category_id),
  UNIQUE (user_id, name, transaction_type)
);

-- --------------------------------------------------------- Transaction
-- type:
--   expense      مصروف
--   income       دخل مستلم فعلاً
--   transfer_out / transfer_in  نقل بين حسابات المستخدم (لا يُحتسب مصروفًا) ويجمعهما transfer_group_id
--   refund       استرداد — يخفض المصروف الأصلي (refund_of_transaction_id)
CREATE TABLE transactions (
  transaction_id     UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id            UUID NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
  account_id         UUID NOT NULL,
  category_id        UUID,
  type               TEXT NOT NULL CHECK (type IN ('expense','income','transfer_out','transfer_in','refund')),
  amount             BIGINT NOT NULL CHECK (amount > 0),
  occurred_at        TIMESTAMPTZ NOT NULL,
  status             TEXT NOT NULL DEFAULT 'confirmed' CHECK (status IN ('pending_review','confirmed')),
  merchant           TEXT,
  description        TEXT,
  source             TEXT NOT NULL DEFAULT 'manual' CHECK (source IN ('manual','sms','receipt')),
  category_source    TEXT NOT NULL DEFAULT 'none' CHECK (category_source IN ('user','rule','model','none')),
  category_confidence NUMERIC(4,3),
  transfer_group_id  UUID,
  refund_of_transaction_id UUID REFERENCES transactions(transaction_id) ON DELETE SET NULL,
  is_obligation_payment BOOLEAN NOT NULL DEFAULT FALSE,
  created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at         TIMESTAMPTZ,
  UNIQUE (user_id, transaction_id),
  FOREIGN KEY (user_id, account_id)  REFERENCES financial_accounts(user_id, account_id) ON DELETE CASCADE,
  FOREIGN KEY (user_id, category_id) REFERENCES categories(user_id, category_id) ON DELETE SET NULL (category_id),
  CHECK ((type IN ('transfer_out','transfer_in')) = (transfer_group_id IS NOT NULL)),
  CHECK (type <> 'refund' OR refund_of_transaction_id IS NOT NULL)
);
CREATE INDEX tx_user_time ON transactions(user_id, occurred_at DESC) WHERE deleted_at IS NULL;
CREATE INDEX tx_user_status ON transactions(user_id, status) WHERE deleted_at IS NULL;

-- -------------------------------------------------------- ImportRecord
-- لا تُحفظ الرسالة الخام. fingerprint = بصمة مشتقة على الموبايل من (الجهة + المبلغ + الوقت + المرجع).
-- عدة سجلات استيراد قد تشير لنفس المعاملة (رسالة + إشعار تطبيق) دون إنشاء معاملة إضافية.
CREATE TABLE import_records (
  import_id      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id        UUID NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
  fingerprint    TEXT NOT NULL,
  sender         TEXT,
  source_ref     TEXT,       -- رقم مرجع العملية إن وجد في الرسالة
  parser_version TEXT,
  transaction_id UUID REFERENCES transactions(transaction_id) ON DELETE SET NULL,
  review_status  TEXT NOT NULL DEFAULT 'auto' CHECK (review_status IN ('auto','needs_review','duplicate','rejected','confirmed')),
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (user_id, fingerprint)
);

-- -------------------------------------------------------------- Budget
CREATE TABLE budgets (
  budget_id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id            UUID NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
  period_start       DATE NOT NULL,
  period_end         DATE NOT NULL,   -- آخر يوم في الدورة (يوم قبل الدخل القادم)
  opening_allocation BIGINT NOT NULL DEFAULT 0 CHECK (opening_allocation >= 0),
  savings_allocation BIGINT NOT NULL DEFAULT 0 CHECK (savings_allocation >= 0),
  created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
  CHECK (period_end >= period_start),
  UNIQUE (user_id, budget_id),
  UNIQUE (user_id, period_start)
);

CREATE TABLE budget_category_limits (
  limit_id     UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id      UUID NOT NULL,
  budget_id    UUID NOT NULL,
  category_id  UUID NOT NULL,
  amount_limit BIGINT NOT NULL CHECK (amount_limit > 0),
  FOREIGN KEY (user_id, budget_id)   REFERENCES budgets(user_id, budget_id) ON DELETE CASCADE,
  FOREIGN KEY (user_id, category_id) REFERENCES categories(user_id, category_id) ON DELETE CASCADE,
  UNIQUE (budget_id, category_id)
);

-- ---------------------------------------------------------- Obligation
CREATE TABLE obligations (
  obligation_id  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id        UUID NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
  name           TEXT NOT NULL,
  kind           TEXT NOT NULL CHECK (kind IN ('rent','bill','subscription','installment','other')),
  category_id    UUID,
  amount         BIGINT NOT NULL CHECK (amount > 0),
  recurrence     TEXT NOT NULL CHECK (recurrence IN ('once','weekly','monthly','yearly')),
  start_date     DATE NOT NULL,
  end_date       DATE,
  occurrences_count INTEGER CHECK (occurrences_count > 0),  -- لخطط الأقساط
  is_active      BOOLEAN NOT NULL DEFAULT TRUE,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (user_id, obligation_id),
  FOREIGN KEY (user_id, category_id) REFERENCES categories(user_id, category_id) ON DELETE SET NULL (category_id)
);

CREATE TABLE obligation_occurrences (
  occurrence_id       UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id             UUID NOT NULL,
  obligation_id       UUID NOT NULL,
  due_date            DATE NOT NULL,
  amount              BIGINT NOT NULL CHECK (amount > 0),
  status              TEXT NOT NULL DEFAULT 'unpaid' CHECK (status IN ('unpaid','paid','skipped')),
  paid_transaction_id UUID UNIQUE,   -- النسخة الأولى: دفعة واحدة لاستحقاق واحد
  FOREIGN KEY (user_id, obligation_id) REFERENCES obligations(user_id, obligation_id) ON DELETE CASCADE,
  FOREIGN KEY (user_id, paid_transaction_id) REFERENCES transactions(user_id, transaction_id) ON DELETE SET NULL (paid_transaction_id),
  CHECK ((status = 'paid') = (paid_transaction_id IS NOT NULL) OR status = 'skipped'),
  UNIQUE (obligation_id, due_date)
);
CREATE INDEX occ_user_due ON obligation_occurrences(user_id, due_date) WHERE status = 'unpaid';

-- --------------------------------------------------------- SavingsGoal
CREATE TABLE savings_goals (
  goal_id        UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id        UUID NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
  name           TEXT NOT NULL,
  target_amount  BIGINT NOT NULL CHECK (target_amount > 0),
  target_date    DATE NOT NULL,
  initial_saved  BIGINT NOT NULL DEFAULT 0 CHECK (initial_saved >= 0),
  status         TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active','achieved','cancelled')),
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (user_id, goal_id)
);

CREATE TABLE savings_contributions (
  contribution_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id         UUID NOT NULL,
  goal_id         UUID NOT NULL,
  amount          BIGINT NOT NULL CHECK (amount <> 0),   -- سالب = سحب من الهدف
  contributed_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  transaction_id  UUID,
  FOREIGN KEY (user_id, goal_id) REFERENCES savings_goals(user_id, goal_id) ON DELETE CASCADE,
  FOREIGN KEY (user_id, transaction_id) REFERENCES transactions(user_id, transaction_id) ON DELETE SET NULL (transaction_id)
);

-- --------------------------------------------------------------- Alert
CREATE TABLE alerts (
  alert_id    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id     UUID NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
  kind        TEXT NOT NULL CHECK (kind IN ('budget_warning','budget_exceeded','due_soon','monthly_summary','daily_summary','shortfall')),
  title       TEXT NOT NULL,
  body        TEXT NOT NULL,
  data        JSONB NOT NULL DEFAULT '{}'::jsonb,
  dedupe_key  TEXT NOT NULL,     -- يمنع تكرار نفس التنبيه
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  read_at     TIMESTAMPTZ,
  UNIQUE (user_id, dedupe_key)
);
CREATE INDEX alerts_user_time ON alerts(user_id, created_at DESC);

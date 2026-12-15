// العضو الثالث: تجهيز مدخلات التحليل لدورة الدخل الحالية وإنشاء الميزانية تلقائيًا.
import type { Db } from '../db.js';
import { getPool, one, query } from '../db.js';
import { calendarMonth, cycleFor, todayIn } from '../lib/dates.js';

export async function getUser(userId: string, db: Db = getPool()) {
  return one('SELECT user_id, timezone, currency, settings FROM users WHERE user_id=$1', [userId], db);
}

export async function primaryIncome(userId: string, db: Db = getPool()) {
  return one('SELECT * FROM income_plans WHERE user_id=$1 AND is_primary AND is_active', [userId], db);
}

/** الدورة الحالية: من خطة الدخل إن وجدت، وإلا الشهر الميلادي (بدون موعد دخل). */
export async function currentCycle(userId: string, today?: string, db: Db = getPool()) {
  const user = await getUser(userId, db);
  const t = today ?? todayIn(user.timezone);
  const plan = await primaryIncome(userId, db);
  const c = plan ? cycleFor(t, plan.pay_day) : calendarMonth(t);
  return { user, today: t, plan, ...c };
}

/** الميزانية التي تغطي اليوم؛ تُنشأ تلقائيًا للدورة الحالية إن لم توجد. */
export async function currentBudget(userId: string, today?: string, db: Db = getPool()) {
  const cyc = await currentCycle(userId, today, db);
  let budget = await one(
    'SELECT * FROM budgets WHERE user_id=$1 AND period_start <= $2 AND period_end >= $2 ORDER BY period_start DESC LIMIT 1',
    [userId, cyc.today], db);
  if (!budget) {
    // نسخ مخصص الادخار وحدود الفئات من الدورة السابقة إن وجدت
    const prev = await one('SELECT * FROM budgets WHERE user_id=$1 AND period_start < $2 ORDER BY period_start DESC LIMIT 1',
      [userId, cyc.periodStart], db);
    budget = await one(
      `INSERT INTO budgets(user_id, period_start, period_end, savings_allocation) VALUES ($1,$2,$3,$4)
       ON CONFLICT (user_id, period_start) DO UPDATE SET period_end=EXCLUDED.period_end RETURNING *`,
      [userId, cyc.periodStart, cyc.periodEnd, prev?.savings_allocation ?? 0], db);
    if (prev) {
      await query(`INSERT INTO budget_category_limits(user_id,budget_id,category_id,amount_limit)
                   SELECT user_id,$2,category_id,amount_limit FROM budget_category_limits WHERE budget_id=$1
                   ON CONFLICT DO NOTHING`, [prev.budget_id, budget.budget_id], db);
    }
  }
  return { ...cyc, budget };
}

export const TX_FOR_ANALYTICS = `
  SELECT t.transaction_id AS id, t.type, t.amount, t.occurred_at, t.status, t.category_id,
         c.name AS category_name, t.refund_of_transaction_id AS refund_of, t.is_obligation_payment
  FROM transactions t LEFT JOIN categories c ON c.category_id=t.category_id
  WHERE t.user_id=$1 AND t.deleted_at IS NULL AND t.occurred_at >= $2::date - interval '1 day' AND t.occurred_at < $3::date + interval '2 day'`;

/** يجهز جسم الطلب /v1/cycle لخدمة Python. لا يرسل كلمات مرور أو نصوص رسائل أو أرقام حسابات. */
export async function buildCycleInput(userId: string, today?: string, db: Db = getPool()) {
  const ctx = await currentBudget(userId, today, db);
  const { user, budget } = ctx;
  const txs = (await query(TX_FOR_ANALYTICS, [userId, ctx.periodStart, ctx.today], db)).rows;
  const occ = (await query(
    `SELECT o.occurrence_id, ob.name, o.due_date, o.amount FROM obligation_occurrences o
     JOIN obligations ob ON ob.obligation_id=o.obligation_id
     WHERE o.user_id=$1 AND o.status='unpaid' AND ob.is_active AND o.due_date <= $2`,
    [userId, ctx.nextIncomeDate ?? ctx.periodEnd], db)).rows;
  const limits = (await query(
    `SELECT l.category_id, c.name, l.amount_limit FROM budget_category_limits l JOIN categories c ON c.category_id=l.category_id
     WHERE l.budget_id=$1`, [budget.budget_id], db)).rows;
  return {
    ctx,
    input: {
      as_of: ctx.today,
      timezone: user.timezone,
      currency: user.currency,
      period_start: ctx.periodStart,
      next_income_date: ctx.nextIncomeDate,
      opening_allocation: budget.opening_allocation,
      savings_allocation: budget.savings_allocation,
      transactions: txs.map((t) => ({ ...t, occurred_at: new Date(t.occurred_at).toISOString() })),
      unpaid_obligations: occ,
      category_limits: limits,
      budget_warn_pct: user.settings?.budget_warn_pct ?? 80,
    },
  };
}

// العضو الثالث: نتائج التحليل الموحدة للموبايل والويب + التنبيهات + التحكم في البيانات.
import bcrypt from 'bcryptjs';
import { Router } from 'express';
import { z } from 'zod';
import { one, query } from '../db.js';
import { callAnalytics } from '../lib/analyticsClient.js';
import { requireAuth, uid } from '../lib/auth.js';
import { addDays, addMonths, todayIn } from '../lib/dates.js';
import { AppError } from '../lib/errors.js';
import { dateStr, money, moneyOrZero } from '../lib/validate.js';
import { ensureMonthlySummary } from '../services/alerts.js';
import { buildCycleInput, getUser } from '../services/cycle.js';

export const analyticsRouter = Router();
analyticsRouter.use(requireAuth);

/** الداشبورد: المتاح للصرف، المتوسط اليومي، العجز، التوقع حتى المرتب، استهلاك حدود الفئات. */
analyticsRouter.get('/cycle', async (req, res) => {
  const { input } = await buildCycleInput(uid(req));
  res.json(await callAnalytics('/v1/cycle', input));
});

async function reportInput(userId: string, from: string, to: string) {
  const user = await getUser(userId);
  const lengthDays = Math.round((Date.parse(to) - Date.parse(from)) / 86400000) + 1;
  const prevFrom = addDays(from, -lengthDays);
  const txs = (await query(`
    SELECT t.transaction_id AS id, t.type, t.amount, t.occurred_at, t.status, t.category_id, c.name AS category_name,
           t.refund_of_transaction_id AS refund_of, t.is_obligation_payment
    FROM transactions t LEFT JOIN categories c ON c.category_id=t.category_id
    WHERE t.user_id=$1 AND t.deleted_at IS NULL AND t.occurred_at >= $2::date - interval '1 day' AND t.occurred_at < $3::date + interval '2 day'`,
    [userId, prevFrom, to])).rows.map((t) => ({ ...t, occurred_at: new Date(t.occurred_at).toISOString() }));
  return { as_of: todayIn(user.timezone), timezone: user.timezone, currency: user.currency, date_from: from, date_to: to, transactions: txs };
}

const rangeQuery = z.object({ from: dateStr, to: dateStr }).refine((r) => r.to >= r.from, 'نهاية الفترة قبل بدايتها')
  .refine((r) => (Date.parse(r.to) - Date.parse(r.from)) / 86400000 <= 366, 'الفترة أطول من سنة');

/** التقارير: سلاسل يومية/أسبوعية/شهرية، أعلى الفئات، أيام الصرف المرتفع، والمقارنة بالفترة السابقة. */
analyticsRouter.get('/report', async (req, res) => {
  const r = rangeQuery.parse(req.query);
  res.json(await callAnalytics('/v1/reports', await reportInput(uid(req), r.from, r.to)));
});

analyticsRouter.get('/monthly-summary', async (req, res) => {
  const { month } = z.object({ month: z.string().regex(/^\d{4}-\d{2}$/) }).parse(req.query);
  const from = `${month}-01`;
  const to = addDays(addMonths(from, 1), -1);
  res.json(await callAnalytics('/v1/reports/monthly-summary', await reportInput(uid(req), from, to)));
});

/** تحليل قرار شراء — لا يسجل أي معاملة. */
analyticsRouter.post('/scenarios/purchase', async (req, res) => {
  const purchase = z.object({
    mode: z.enum(['cash', 'installment']), price: money, down_payment: moneyOrZero.default(0),
    installment_amount: moneyOrZero.default(0), installments_count: z.number().int().min(0).max(120).default(0),
    first_due_date: dateStr.nullish(), frequency: z.enum(['monthly', 'weekly']).default('monthly'), fees: moneyOrZero.default(0),
  }).parse(req.body);
  const { input } = await buildCycleInput(uid(req));
  res.json(await callAnalytics('/v1/scenarios/purchase', { cycle: input, purchase }));
});

// =================================================================== التنبيهات
export const alertsRouter = Router();
alertsRouter.use(requireAuth);

alertsRouter.get('/', async (req, res) => {
  const userId = uid(req);
  const { unread } = z.object({ unread: z.enum(['true', 'false']).optional() }).parse(req.query);
  const user = await getUser(userId);
  await ensureMonthlySummary(userId, todayIn(user.timezone));
  const rows = (await query(`SELECT * FROM alerts WHERE user_id=$1 AND ($2::boolean IS NOT TRUE OR read_at IS NULL) ORDER BY created_at DESC LIMIT 100`,
    [userId, unread === 'true'])).rows;
  res.json(rows);
});

alertsRouter.post('/:id/read', async (req, res) => {
  await query('UPDATE alerts SET read_at=now() WHERE user_id=$1 AND alert_id=$2 AND read_at IS NULL', [uid(req), req.params.id]);
  res.status(204).end();
});

alertsRouter.post('/read-all', async (req, res) => {
  await query('UPDATE alerts SET read_at=now() WHERE user_id=$1 AND read_at IS NULL', [uid(req)]);
  res.status(204).end();
});

// =================================================================== التحكم في البيانات
export const dataRouter = Router();
dataRouter.use(requireAuth);

/** حالة جودة البيانات وآخر مزامنة. */
dataRouter.get('/status', async (req, res) => {
  const userId = uid(req);
  const s = await one(`SELECT u.last_sync_at, u.sms_import_enabled,
      (SELECT count(*)::int FROM transactions WHERE user_id=$1 AND deleted_at IS NULL AND status='pending_review') AS pending_review,
      (SELECT count(*)::int FROM transactions WHERE user_id=$1 AND deleted_at IS NULL AND type='expense' AND category_id IS NULL) AS uncategorized,
      (SELECT count(*)::int FROM transactions WHERE user_id=$1 AND deleted_at IS NULL AND possible_duplicate_of IS NOT NULL AND status='pending_review') AS possible_duplicates,
      (SELECT count(*)::int FROM transactions WHERE user_id=$1 AND deleted_at IS NULL) AS total_transactions
    FROM users u WHERE u.user_id=$1`, [userId]);
  res.json(s);
});

const csvCell = (v: unknown) => {
  if (v === null || v === undefined) return '';
  let s = String(v);
  if (/^[=+\-@]/.test(s)) s = `'${s}`; // منع حقن الصيغ في Excel
  return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
};

/** تصدير السجل: JSON كامل أو CSV للمعاملات (المبالغ بالجنيه في CSV لسهولة القراءة). */
dataRouter.get('/export', async (req, res) => {
  const userId = uid(req);
  const { format } = z.object({ format: z.enum(['json', 'csv']).default('json') }).parse(req.query);
  const txs = (await query(`SELECT t.transaction_id, t.occurred_at, t.type, t.amount, t.status, t.merchant, t.description, t.source,
      c.name AS category, a.name AS account FROM transactions t LEFT JOIN categories c ON c.category_id=t.category_id
      JOIN financial_accounts a ON a.account_id=t.account_id WHERE t.user_id=$1 AND t.deleted_at IS NULL ORDER BY t.occurred_at`, [userId])).rows;
  if (format === 'csv') {
    const head = ['transaction_id', 'occurred_at', 'type', 'amount_egp', 'status', 'merchant', 'description', 'source', 'category', 'account'];
    const lines = txs.map((t) => [t.transaction_id, new Date(t.occurred_at).toISOString(), t.type, (t.amount / 100).toFixed(2), t.status,
      t.merchant, t.description, t.source, t.category, t.account].map(csvCell).join(','));
    res.setHeader('content-type', 'text/csv; charset=utf-8');
    res.setHeader('content-disposition', 'attachment; filename="masarefy-transactions.csv"');
    return res.send('﻿' + [head.join(','), ...lines].join('\n'));
  }
  const tables = ['financial_accounts', 'categories', 'income_plans', 'budgets', 'budget_category_limits', 'obligations',
    'obligation_occurrences', 'savings_goals', 'savings_contributions'] as const;
  const out: Record<string, unknown> = {
    exported_at: new Date().toISOString(), amounts_unit: 'piasters',
    user: await one('SELECT email, full_name, timezone, currency, settings, created_at FROM users WHERE user_id=$1', [userId]),
    transactions: txs,
  };
  for (const t of tables) out[t] = (await query(`SELECT * FROM ${t} WHERE user_id=$1`, [userId])).rows;
  res.setHeader('content-disposition', 'attachment; filename="masarefy-export.json"');
  res.json(out);
});

/** حذف الحساب وكل بياناته نهائيًا (يتطلب كلمة المرور). */
dataRouter.delete('/account', async (req, res) => {
  const userId = uid(req);
  const { password } = z.object({ password: z.string() }).parse(req.body);
  const u = await one('SELECT password_hash FROM users WHERE user_id=$1', [userId]);
  if (!u || !(await bcrypt.compare(password, u.password_hash))) throw new AppError(400, 'wrong_password', 'كلمة المرور غير صحيحة');
  await query('DELETE FROM users WHERE user_id=$1', [userId]); // CASCADE يحذف كل الجداول المرتبطة
  res.status(204).end();
});

// العضو الأول: الحسابات المالية + الفئات + خطة الدخل.
import { Router } from 'express';
import { z } from 'zod';
import { one, query } from '../db.js';
import { requireAuth, uid } from '../lib/auth.js';
import { AppError, notFound } from '../lib/errors.js';
import { money, moneyOrZero, uuid } from '../lib/validate.js';

export const accountsRouter = Router();
accountsRouter.use(requireAuth);

// الرصيد المسجل = الافتتاحي + الداخل − الخارج (تقديري حسب التسجيل، وليس رصيد البنك الفعلي)
const BALANCE_SQL = `
  SELECT a.*, a.opening_balance + COALESCE(SUM(CASE
      WHEN t.type IN ('income','transfer_in','refund') THEN t.amount
      WHEN t.type IN ('expense','transfer_out') THEN -t.amount END), 0) AS recorded_balance
  FROM financial_accounts a
  LEFT JOIN transactions t ON t.account_id=a.account_id AND t.deleted_at IS NULL AND t.status='confirmed'
  WHERE a.user_id=$1 %EXTRA%
  GROUP BY a.account_id ORDER BY a.created_at`;

accountsRouter.get('/', async (req, res) => {
  res.json((await query(BALANCE_SQL.replace('%EXTRA%', ''), [uid(req)])).rows);
});

const accountBody = z.object({
  name: z.string().min(1).max(80),
  type: z.enum(['bank', 'wallet', 'cash', 'card', 'savings']),
  opening_balance: z.number().int().default(0),
});

accountsRouter.post('/', async (req, res) => {
  const b = accountBody.parse(req.body);
  const a = await one('INSERT INTO financial_accounts(user_id,name,type,opening_balance) VALUES ($1,$2,$3,$4) RETURNING *',
    [uid(req), b.name, b.type, b.opening_balance]);
  res.status(201).json(a);
});

accountsRouter.patch('/:id', async (req, res) => {
  const id = uuid.parse(req.params.id);
  const b = accountBody.partial().extend({ is_archived: z.boolean().optional() }).parse(req.body);
  const a = await one(`UPDATE financial_accounts SET name=COALESCE($3,name), type=COALESCE($4,type),
      opening_balance=COALESCE($5,opening_balance), is_archived=COALESCE($6,is_archived)
    WHERE user_id=$1 AND account_id=$2 RETURNING *`,
    [uid(req), id, b.name ?? null, b.type ?? null, b.opening_balance ?? null, b.is_archived ?? null]);
  if (!a) throw notFound('الحساب');
  res.json(a);
});

accountsRouter.delete('/:id', async (req, res) => {
  const id = uuid.parse(req.params.id);
  const used = await one('SELECT 1 FROM transactions WHERE user_id=$1 AND account_id=$2 AND deleted_at IS NULL LIMIT 1', [uid(req), id]);
  if (used) throw new AppError(409, 'account_in_use', 'الحساب عليه معاملات؛ يمكنك أرشفته بدل حذفه');
  const r = await query('DELETE FROM financial_accounts WHERE user_id=$1 AND account_id=$2', [uid(req), id]);
  if (!r.rowCount) throw notFound('الحساب');
  res.status(204).end();
});

// ------------------------------------------------------------------ الفئات
export const categoriesRouter = Router();
categoriesRouter.use(requireAuth);

categoriesRouter.get('/', async (req, res) => {
  res.json((await query('SELECT * FROM categories WHERE user_id=$1 ORDER BY transaction_type, is_default DESC, name', [uid(req)])).rows);
});

categoriesRouter.post('/', async (req, res) => {
  const b = z.object({ name: z.string().min(1).max(60), transaction_type: z.enum(['expense', 'income']) }).parse(req.body);
  res.status(201).json(await one('INSERT INTO categories(user_id,name,transaction_type) VALUES ($1,$2,$3) RETURNING *',
    [uid(req), b.name, b.transaction_type]));
});

categoriesRouter.patch('/:id', async (req, res) => {
  const b = z.object({ name: z.string().min(1).max(60) }).parse(req.body);
  const c = await one('UPDATE categories SET name=$3 WHERE user_id=$1 AND category_id=$2 RETURNING *', [uid(req), uuid.parse(req.params.id), b.name]);
  if (!c) throw notFound('الفئة');
  res.json(c);
});

categoriesRouter.delete('/:id', async (req, res) => {
  const c = await one('SELECT is_default FROM categories WHERE user_id=$1 AND category_id=$2', [uid(req), uuid.parse(req.params.id)]);
  if (!c) throw notFound('الفئة');
  if (c.is_default) throw new AppError(409, 'default_category', 'لا يمكن حذف فئة افتراضية');
  // المعاملات المرتبطة تصبح بدون فئة (ON DELETE SET NULL) وتظهر "غير مصنف"
  await query('DELETE FROM categories WHERE user_id=$1 AND category_id=$2', [uid(req), req.params.id]);
  res.status(204).end();
});

// ------------------------------------------------------------- خطة الدخل
export const incomeRouter = Router();
incomeRouter.use(requireAuth);

incomeRouter.get('/', async (req, res) => {
  res.json((await query('SELECT * FROM income_plans WHERE user_id=$1 AND is_active ORDER BY is_primary DESC, created_at', [uid(req)])).rows);
});

/** الدخل الأساسي (المرتب): إنشاء أو تعديل. هو "متوقع" فقط ولا يُحتسب دخلاً مستلمًا. */
incomeRouter.put('/primary', async (req, res) => {
  const b = z.object({ name: z.string().min(1).max(60).default('المرتب'), expected_amount: moneyOrZero, pay_day: z.number().int().min(1).max(31) }).parse(req.body);
  const existing = await one('SELECT income_plan_id FROM income_plans WHERE user_id=$1 AND is_primary AND is_active', [uid(req)]);
  const row = existing
    ? await one('UPDATE income_plans SET name=$2, expected_amount=$3, pay_day=$4 WHERE income_plan_id=$1 RETURNING *',
        [existing.income_plan_id, b.name, b.expected_amount, b.pay_day])
    : await one('INSERT INTO income_plans(user_id,name,expected_amount,pay_day,is_primary) VALUES ($1,$2,$3,$4,true) RETURNING *',
        [uid(req), b.name, b.expected_amount, b.pay_day]);
  res.json(row);
});

incomeRouter.post('/', async (req, res) => {
  const b = z.object({ name: z.string().min(1).max(60), expected_amount: money, pay_day: z.number().int().min(1).max(31) }).parse(req.body);
  res.status(201).json(await one('INSERT INTO income_plans(user_id,name,expected_amount,pay_day,is_primary) VALUES ($1,$2,$3,$4,false) RETURNING *',
    [uid(req), b.name, b.expected_amount, b.pay_day]));
});

incomeRouter.delete('/:id', async (req, res) => {
  const r = await query('UPDATE income_plans SET is_active=false WHERE user_id=$1 AND income_plan_id=$2', [uid(req), uuid.parse(req.params.id)]);
  if (!r.rowCount) throw notFound('خطة الدخل');
  res.status(204).end();
});

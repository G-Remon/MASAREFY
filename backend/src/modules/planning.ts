// العضو الثاني: الالتزامات والاستحقاقات.  العضو الثالث: الميزانيات وحدود الفئات وأهداف الادخار.
import { Router } from 'express';
import { z } from 'zod';
import { type Db, getPool, one, query, tx } from '../db.js';
import { callAnalytics } from '../lib/analyticsClient.js';
import { requireAuth, uid } from '../lib/auth.js';
import { addDays, addMonths, todayIn } from '../lib/dates.js';
import { AppError, notFound } from '../lib/errors.js';
import { dateStr, isoDateTime, money, moneyOrZero, uuid } from '../lib/validate.js';
import { evaluateAlerts } from '../services/alerts.js';
import { currentBudget, getUser, primaryIncome } from '../services/cycle.js';

// =================================================================== الالتزامات
export const obligationsRouter = Router();
obligationsRouter.use(requireAuth);

const MAX_GENERATED = 120;

function nextDue(prev: string, recurrence: string, anchorDay: number) {
  if (recurrence === 'weekly') return addDays(prev, 7);
  if (recurrence === 'yearly') return addMonths(prev, 12, anchorDay);
  return addMonths(prev, 1, anchorDay);
}

/** يولد الاستحقاقات حتى تاريخ معين (أو حتى العدد/تاريخ النهاية). آمن للتكرار. */
async function generateOccurrences(ob: any, until: string, db: Db) {
  const anchor = Number(ob.start_date.slice(8, 10));
  let due: string = ob.start_date;
  for (let i = 0; i < MAX_GENERATED; i++) {
    if (ob.recurrence === 'once' && i > 0) break;
    if (ob.occurrences_count && i >= ob.occurrences_count) break;
    if (ob.end_date && due > ob.end_date) break;
    if (!ob.occurrences_count && due > until) break;
    await query(`INSERT INTO obligation_occurrences(user_id,obligation_id,due_date,amount) VALUES ($1,$2,$3,$4) ON CONFLICT (obligation_id,due_date) DO NOTHING`,
      [ob.user_id, ob.obligation_id, due, ob.amount], db);
    due = nextDue(due, ob.recurrence, anchor);
  }
}

async function extendHorizon(userId: string, db: Db = getPool()) {
  const user = await getUser(userId, db);
  const until = addMonths(todayIn(user.timezone), 3);
  const obs = (await query('SELECT * FROM obligations WHERE user_id=$1 AND is_active AND occurrences_count IS NULL', [userId], db)).rows;
  for (const ob of obs) await generateOccurrences(ob, until, db);
}

const obligationBody = z.object({
  name: z.string().min(1).max(80),
  kind: z.enum(['rent', 'bill', 'subscription', 'installment', 'other']),
  category_id: uuid.nullish(),
  amount: money,
  recurrence: z.enum(['once', 'weekly', 'monthly', 'yearly']),
  start_date: dateStr,
  end_date: dateStr.nullish(),
  occurrences_count: z.number().int().min(1).max(MAX_GENERATED).nullish(),
}).refine((b) => !b.end_date || b.end_date >= b.start_date, 'تاريخ النهاية قبل البداية');

obligationsRouter.get('/', async (req, res) => {
  await extendHorizon(uid(req));
  const rows = (await query(`
    SELECT o.*, c.name AS category_name,
      (SELECT min(due_date) FROM obligation_occurrences x WHERE x.obligation_id=o.obligation_id AND x.status='unpaid') AS next_due_date,
      (SELECT count(*)::int FROM obligation_occurrences x WHERE x.obligation_id=o.obligation_id AND x.status='paid') AS paid_count,
      (SELECT count(*)::int FROM obligation_occurrences x WHERE x.obligation_id=o.obligation_id) AS generated_count
    FROM obligations o LEFT JOIN categories c ON c.category_id=o.category_id
    WHERE o.user_id=$1 ORDER BY o.is_active DESC, next_due_date NULLS LAST`, [uid(req)])).rows;
  res.json(rows);
});

obligationsRouter.post('/', async (req, res) => {
  const userId = uid(req);
  const b = obligationBody.parse(req.body);
  const ob = await tx(async (c) => {
    let categoryId = b.category_id ?? null;
    if (categoryId && !(await one('SELECT 1 FROM categories WHERE user_id=$1 AND category_id=$2', [userId, categoryId], c))) throw notFound('الفئة');
    if (!categoryId) {
      const code = { rent: 'rent', bill: 'bills', subscription: 'subscriptions', installment: 'installments', other: 'other' }[b.kind];
      categoryId = (await one(`SELECT category_id FROM categories WHERE user_id=$1 AND code=$2`, [userId, code], c))?.category_id ?? null;
    }
    const o = await one(`INSERT INTO obligations(user_id,name,kind,category_id,amount,recurrence,start_date,end_date,occurrences_count)
      VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9) RETURNING *`,
      [userId, b.name, b.kind, categoryId, b.amount, b.recurrence, b.start_date, b.end_date ?? null, b.occurrences_count ?? null], c);
    const user = await getUser(userId, c);
    await generateOccurrences(o, addMonths(todayIn(user.timezone), 3), c);
    return o;
  });
  await evaluateAlerts(userId);
  res.status(201).json(ob);
});

obligationsRouter.patch('/:id', async (req, res) => {
  const userId = uid(req);
  const id = uuid.parse(req.params.id);
  const b = z.object({ name: z.string().min(1).max(80).optional(), amount: money.optional(), is_active: z.boolean().optional() }).strict().parse(req.body);
  const o = await tx(async (c) => {
    const o = await one(`UPDATE obligations SET name=COALESCE($3,name), amount=COALESCE($4,amount), is_active=COALESCE($5,is_active)
                         WHERE user_id=$1 AND obligation_id=$2 RETURNING *`, [userId, id, b.name ?? null, b.amount ?? null, b.is_active ?? null], c);
    if (!o) throw notFound('الالتزام');
    // تغيير المبلغ يسري على الاستحقاقات غير المدفوعة فقط
    if (b.amount) await query(`UPDATE obligation_occurrences SET amount=$3 WHERE user_id=$1 AND obligation_id=$2 AND status='unpaid'`, [userId, id, b.amount], c);
    return o;
  });
  await evaluateAlerts(userId);
  res.json(o);
});

obligationsRouter.delete('/:id', async (req, res) => {
  const r = await query('DELETE FROM obligations WHERE user_id=$1 AND obligation_id=$2', [uid(req), uuid.parse(req.params.id)]);
  if (!r.rowCount) throw notFound('الالتزام');
  await evaluateAlerts(uid(req));
  res.status(204).end();
});

obligationsRouter.get('/occurrences', async (req, res) => {
  const userId = uid(req);
  const f = z.object({ from: dateStr.optional(), to: dateStr.optional(), status: z.enum(['unpaid', 'paid', 'skipped']).optional() }).parse(req.query);
  await extendHorizon(userId);
  const rows = (await query(`
    SELECT x.*, o.name, o.kind FROM obligation_occurrences x JOIN obligations o ON o.obligation_id=x.obligation_id
    WHERE x.user_id=$1 AND ($2::date IS NULL OR x.due_date >= $2) AND ($3::date IS NULL OR x.due_date <= $3) AND ($4::text IS NULL OR x.status=$4)
    ORDER BY x.due_date`, [userId, f.from ?? null, f.to ?? null, f.status ?? null])).rows;
  res.json(rows);
});

/** سداد استحقاق: إما بربط معاملة موجودة أو بإنشاء معاملة دفع جديدة. يُغلق الاستحقاق فلا يُخصم مرتين. */
obligationsRouter.post('/occurrences/:id/pay', async (req, res) => {
  const userId = uid(req);
  const id = uuid.parse(req.params.id);
  const b = z.union([
    z.object({ transaction_id: uuid }),
    z.object({ account_id: uuid, occurred_at: isoDateTime, amount: money.optional() }),
  ]).parse(req.body);
  const result = await tx(async (c) => {
    const occ = await one(`SELECT x.*, o.category_id, o.name FROM obligation_occurrences x JOIN obligations o ON o.obligation_id=x.obligation_id
                           WHERE x.user_id=$1 AND x.occurrence_id=$2 FOR UPDATE OF x`, [userId, id], c);
    if (!occ) throw notFound('الاستحقاق');
    if (occ.status !== 'unpaid') throw new AppError(409, 'already_closed', 'الاستحقاق مدفوع أو متخطى بالفعل');
    let txId: string;
    if ('transaction_id' in b) {
      const t = await one(`SELECT * FROM transactions WHERE user_id=$1 AND transaction_id=$2 AND deleted_at IS NULL AND type='expense'`, [userId, b.transaction_id], c);
      if (!t) throw notFound('معاملة الدفع');
      if (await one('SELECT 1 FROM obligation_occurrences WHERE paid_transaction_id=$1', [t.transaction_id], c)) {
        throw new AppError(409, 'tx_already_linked', 'المعاملة مرتبطة باستحقاق آخر');
      }
      await query(`UPDATE transactions SET is_obligation_payment=true, category_id=COALESCE(category_id,$3), updated_at=now() WHERE transaction_id=$2 AND user_id=$1`,
        [userId, t.transaction_id, occ.category_id], c);
      txId = t.transaction_id;
    } else {
      if (!(await one('SELECT 1 FROM financial_accounts WHERE user_id=$1 AND account_id=$2', [userId, b.account_id], c))) throw notFound('الحساب');
      const t = await one(`INSERT INTO transactions(user_id,account_id,category_id,type,amount,occurred_at,merchant,is_obligation_payment,category_source)
                           VALUES ($1,$2,$3,'expense',$4,$5,$6,true,'rule') RETURNING transaction_id`,
        [userId, b.account_id, occ.category_id, b.amount ?? occ.amount, b.occurred_at, occ.name], c);
      txId = t.transaction_id;
    }
    return one(`UPDATE obligation_occurrences SET status='paid', paid_transaction_id=$2 WHERE occurrence_id=$1 RETURNING *`, [id, txId], c);
  });
  await evaluateAlerts(userId);
  res.json(result);
});

obligationsRouter.post('/occurrences/:id/skip', async (req, res) => {
  const r = await one(`UPDATE obligation_occurrences SET status='skipped' WHERE user_id=$1 AND occurrence_id=$2 AND status='unpaid' RETURNING *`,
    [uid(req), uuid.parse(req.params.id)]);
  if (!r) throw notFound('الاستحقاق');
  await evaluateAlerts(uid(req));
  res.json(r);
});

// =================================================================== الميزانيات
export const budgetsRouter = Router();
budgetsRouter.use(requireAuth);

async function budgetWithLimits(budgetId: string, db: Db = getPool()) {
  const b = await one('SELECT * FROM budgets WHERE budget_id=$1', [budgetId], db);
  b.limits = (await query(`SELECT l.limit_id, l.category_id, c.name AS category_name, l.amount_limit FROM budget_category_limits l
                           JOIN categories c ON c.category_id=l.category_id WHERE l.budget_id=$1 ORDER BY c.name`, [budgetId], db)).rows;
  return b;
}

budgetsRouter.get('/current', async (req, res) => {
  const ctx = await currentBudget(uid(req));
  res.json({ ...(await budgetWithLimits(ctx.budget.budget_id)), next_income_date: ctx.nextIncomeDate, has_income_plan: !!ctx.plan });
});

budgetsRouter.get('/', async (req, res) => {
  res.json((await query('SELECT * FROM budgets WHERE user_id=$1 ORDER BY period_start DESC LIMIT 24', [uid(req)])).rows);
});

budgetsRouter.patch('/current', async (req, res) => {
  const userId = uid(req);
  const b = z.object({ opening_allocation: moneyOrZero.optional(), savings_allocation: moneyOrZero.optional() }).strict().parse(req.body);
  const ctx = await currentBudget(userId);
  await query(`UPDATE budgets SET opening_allocation=COALESCE($2,opening_allocation), savings_allocation=COALESCE($3,savings_allocation) WHERE budget_id=$1`,
    [ctx.budget.budget_id, b.opening_allocation ?? null, b.savings_allocation ?? null]);
  await evaluateAlerts(userId);
  res.json(await budgetWithLimits(ctx.budget.budget_id));
});

/** استبدال حدود الفئات بالكامل للدورة الحالية. */
budgetsRouter.put('/current/limits', async (req, res) => {
  const userId = uid(req);
  const { limits } = z.object({ limits: z.array(z.object({ category_id: uuid, amount_limit: money })).max(50) }).parse(req.body);
  const ctx = await currentBudget(userId);
  await tx(async (c) => {
    await query('DELETE FROM budget_category_limits WHERE budget_id=$1', [ctx.budget.budget_id], c);
    for (const l of limits) {
      const cat = await one(`SELECT 1 FROM categories WHERE user_id=$1 AND category_id=$2 AND transaction_type='expense'`, [userId, l.category_id], c);
      if (!cat) throw notFound('الفئة');
      await query('INSERT INTO budget_category_limits(user_id,budget_id,category_id,amount_limit) VALUES ($1,$2,$3,$4)',
        [userId, ctx.budget.budget_id, l.category_id, l.amount_limit], c);
    }
  });
  await evaluateAlerts(userId);
  res.json(await budgetWithLimits(ctx.budget.budget_id));
});

// =================================================================== أهداف الادخار
export const goalsRouter = Router();
goalsRouter.use(requireAuth);

const GOAL_SQL = `SELECT g.*, g.initial_saved + COALESCE((SELECT sum(amount) FROM savings_contributions s WHERE s.goal_id=g.goal_id),0)::bigint AS saved
                  FROM savings_goals g WHERE g.user_id=$1`;

goalsRouter.get('/', async (req, res) => {
  res.json((await query(`${GOAL_SQL} ORDER BY g.status, g.target_date`, [uid(req)])).rows);
});

goalsRouter.post('/', async (req, res) => {
  const b = z.object({ name: z.string().min(1).max(80), target_amount: money, target_date: dateStr, initial_saved: moneyOrZero.default(0) }).parse(req.body);
  const user = await getUser(uid(req));
  if (b.target_date <= todayIn(user.timezone)) throw new AppError(400, 'date_in_past', 'الموعد المستهدف لازم يكون في المستقبل');
  res.status(201).json(await one(`INSERT INTO savings_goals(user_id,name,target_amount,target_date,initial_saved) VALUES ($1,$2,$3,$4,$5) RETURNING *, initial_saved AS saved`,
    [uid(req), b.name, b.target_amount, b.target_date, b.initial_saved]));
});

goalsRouter.patch('/:id', async (req, res) => {
  const b = z.object({ name: z.string().min(1).max(80).optional(), target_amount: money.optional(), target_date: dateStr.optional(),
    status: z.enum(['active', 'achieved', 'cancelled']).optional() }).strict().parse(req.body);
  const g = await one(`UPDATE savings_goals SET name=COALESCE($3,name), target_amount=COALESCE($4,target_amount), target_date=COALESCE($5,target_date), status=COALESCE($6,status)
                       WHERE user_id=$1 AND goal_id=$2 RETURNING goal_id`, [uid(req), uuid.parse(req.params.id), b.name ?? null, b.target_amount ?? null, b.target_date ?? null, b.status ?? null]);
  if (!g) throw notFound('الهدف');
  res.json(await one(`${GOAL_SQL} AND g.goal_id=$2`, [uid(req), g.goal_id]));
});

goalsRouter.delete('/:id', async (req, res) => {
  const r = await query('DELETE FROM savings_goals WHERE user_id=$1 AND goal_id=$2', [uid(req), uuid.parse(req.params.id)]);
  if (!r.rowCount) throw notFound('الهدف');
  res.status(204).end();
});

goalsRouter.get('/:id/contributions', async (req, res) => {
  res.json((await query('SELECT * FROM savings_contributions WHERE user_id=$1 AND goal_id=$2 ORDER BY contributed_at DESC', [uid(req), uuid.parse(req.params.id)])).rows);
});

/** مساهمة في الهدف (سالبة = سحب). يمكن ربطها بتحويل مسجل إلى حساب الادخار. */
goalsRouter.post('/:id/contributions', async (req, res) => {
  const userId = uid(req);
  const goalId = uuid.parse(req.params.id);
  const b = z.object({ amount: z.number().int().refine((v) => v !== 0, 'المبلغ لا يساوي صفر'), contributed_at: isoDateTime.optional(), transaction_id: uuid.nullish() }).parse(req.body);
  if (!(await one('SELECT 1 FROM savings_goals WHERE user_id=$1 AND goal_id=$2', [userId, goalId]))) throw notFound('الهدف');
  if (b.transaction_id && !(await one('SELECT 1 FROM transactions WHERE user_id=$1 AND transaction_id=$2 AND deleted_at IS NULL', [userId, b.transaction_id]))) throw notFound('المعاملة');
  const c = await one(`INSERT INTO savings_contributions(user_id,goal_id,amount,contributed_at,transaction_id) VALUES ($1,$2,$3,COALESCE($4::timestamptz,now()),$5) RETURNING *`,
    [userId, goalId, b.amount, b.contributed_at ?? null, b.transaction_id ?? null]);
  res.status(201).json(c);
});

/** تقدم الهدف + سيناريو "لو خفضت فئة بمقدار X كل دورة". */
goalsRouter.get('/:id/progress', async (req, res) => {
  const userId = uid(req);
  const q = z.object({ extra_per_cycle: z.coerce.number().int().min(0).default(0), current_per_cycle: z.coerce.number().int().min(0).optional() }).parse(req.query);
  const g = await one(`${GOAL_SQL} AND g.goal_id=$2`, [userId, uuid.parse(req.params.id)]);
  if (!g) throw notFound('الهدف');
  const user = await getUser(userId);
  const plan = await primaryIncome(userId);
  const ctx = await currentBudget(userId);
  const r = await callAnalytics('/v1/goals/progress', {
    as_of: todayIn(user.timezone), target_amount: g.target_amount, target_date: g.target_date,
    created_on: todayIn(user.timezone, new Date(g.created_at)), saved: g.saved, pay_day: plan?.pay_day ?? null,
    current_per_cycle: q.current_per_cycle ?? ctx.budget.savings_allocation, extra_per_cycle: q.extra_per_cycle,
  });
  res.json({ goal: g, progress: r });
});

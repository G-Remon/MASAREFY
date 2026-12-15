// العضو الثاني: المعاملات والاستيراد والمراجعة ومنع التكرار والتحويلات والاستردادات.
import { randomUUID } from 'node:crypto';
import { Router } from 'express';
import type { PoolClient } from 'pg';
import { z } from 'zod';
import { type Db, getPool, one, query, tx } from '../db.js';
import { classify } from '../lib/analyticsClient.js';
import { requireAuth, uid } from '../lib/auth.js';
import { AppError, notFound } from '../lib/errors.js';
import { isoDateTime, money, paging, uuid } from '../lib/validate.js';
import { evaluateAlerts } from '../services/alerts.js';

export const transactionsRouter = Router();
transactionsRouter.use(requireAuth);

const DUP_WINDOW_HOURS = 24;

async function assertOwned(table: 'financial_accounts' | 'categories', col: string, id: string | null | undefined, userId: string, db: Db) {
  if (!id) return;
  const r = await one(`SELECT 1 FROM ${table} WHERE user_id=$1 AND ${col}=$2`, [userId, id], db);
  if (!r) throw notFound(table === 'categories' ? 'الفئة' : 'الحساب');
}

/** يحول رمز الفئة من المصنّف إلى category_id الخاص بالمستخدم. */
async function categoryIdByCode(userId: string, code: string | null, db: Db) {
  if (!code) return null;
  const c = await one(`SELECT category_id FROM categories WHERE user_id=$1 AND code=$2 AND transaction_type='expense'`, [userId, code], db);
  return c?.category_id ?? null;
}

/** معاملة مشابهة (نفس النوع والمبلغ خلال 24 ساعة) — للتنبيه فقط، لا حذف تلقائي. */
async function findDuplicateCandidate(userId: string, type: string, amount: number, occurredAt: string, db: Db, excludeId?: string) {
  const r = await one(
    `SELECT transaction_id FROM transactions WHERE user_id=$1 AND type=$2 AND amount=$3 AND deleted_at IS NULL
       AND abs(extract(epoch FROM occurred_at - $4::timestamptz)) <= $5 * 3600
       AND ($6::uuid IS NULL OR transaction_id <> $6)
     ORDER BY abs(extract(epoch FROM occurred_at - $4::timestamptz)) LIMIT 1`,
    [userId, type, amount, occurredAt, DUP_WINDOW_HOURS, excludeId ?? null], db);
  return r?.transaction_id ?? null;
}

const SELECT_TX = `SELECT t.*, c.name AS category_name, a.name AS account_name
  FROM transactions t LEFT JOIN categories c ON c.category_id=t.category_id
  JOIN financial_accounts a ON a.account_id=t.account_id`;

async function getTx(userId: string, id: string, db: Db = getPool()) {
  const t = await one(`${SELECT_TX} WHERE t.user_id=$1 AND t.transaction_id=$2 AND t.deleted_at IS NULL`, [userId, id], db);
  if (!t) throw notFound('المعاملة');
  return t;
}

// ------------------------------------------------------------------ قائمة وبحث
transactionsRouter.get('/', async (req, res) => {
  const f = paging.extend({
    from: z.string().optional(), to: z.string().optional(),
    type: z.enum(['expense', 'income', 'transfer_out', 'transfer_in', 'refund']).optional(),
    status: z.enum(['pending_review', 'confirmed']).optional(),
    category_id: uuid.optional(), account_id: uuid.optional(),
    uncategorized: z.enum(['true', 'false']).optional(),
    q: z.string().max(100).optional(),
  }).parse(req.query);
  const where = ['t.user_id=$1', 't.deleted_at IS NULL'];
  const p: unknown[] = [uid(req)];
  const add = (sql: string, v: unknown) => { p.push(v); where.push(sql.replace('?', `$${p.length}`)); };
  if (f.from) add('t.occurred_at >= ?::date', f.from);
  if (f.to) add(`t.occurred_at < ?::date + interval '1 day'`, f.to);
  if (f.type) add('t.type = ?', f.type);
  if (f.status) add('t.status = ?', f.status);
  if (f.category_id) add('t.category_id = ?', f.category_id);
  if (f.account_id) add('t.account_id = ?', f.account_id);
  if (f.uncategorized === 'true') where.push(`t.category_id IS NULL AND t.type='expense'`);
  if (f.q) add(`(t.merchant ILIKE ? OR t.description ILIKE $${p.length})`, `%${f.q}%`);
  const w = where.join(' AND ');
  const total = (await one(`SELECT count(*)::int AS n FROM transactions t WHERE ${w}`, p)).n;
  p.push(f.limit, f.offset);
  const rows = (await query(`${SELECT_TX} WHERE ${w} ORDER BY t.occurred_at DESC, t.created_at DESC LIMIT $${p.length - 1} OFFSET $${p.length}`, p)).rows;
  res.json({ total, items: rows });
});

transactionsRouter.get('/review', async (req, res) => {
  const rows = (await query(`${SELECT_TX} WHERE t.user_id=$1 AND t.deleted_at IS NULL AND t.status='pending_review' ORDER BY t.occurred_at DESC`, [uid(req)])).rows;
  res.json({ total: rows.length, items: rows });
});

transactionsRouter.get('/:id', async (req, res) => {
  res.json(await getTx(uid(req), uuid.parse(req.params.id)));
});

// ------------------------------------------------------------------ إدخال يدوي
const manualSchema = z.object({
  type: z.enum(['expense', 'income']),
  amount: money,
  occurred_at: isoDateTime,
  account_id: uuid,
  category_id: uuid.nullish(),
  merchant: z.string().max(120).nullish(),
  description: z.string().max(500).nullish(),
});

transactionsRouter.post('/', async (req, res) => {
  const b = manualSchema.parse(req.body);
  const userId = uid(req);
  await assertOwned('financial_accounts', 'account_id', b.account_id, userId, getPool());
  await assertOwned('categories', 'category_id', b.category_id, userId, getPool());

  let categoryId = b.category_id ?? null;
  let categorySource = categoryId ? 'user' : 'none';
  let confidence: number | null = null;
  const text = [b.merchant, b.description].filter(Boolean).join(' ');
  if (!categoryId && b.type === 'expense' && text) {
    const r = (await classify([{ id: 'x', text }]))?.get('x');
    if (r && !r.needs_review) {
      categoryId = await categoryIdByCode(userId, r.category_code, getPool());
      if (categoryId) { categorySource = r.source; confidence = r.confidence; }
    }
  }
  const dup = await findDuplicateCandidate(userId, b.type, b.amount, b.occurred_at, getPool());
  const t = await one(
    `INSERT INTO transactions(user_id,account_id,category_id,type,amount,occurred_at,status,merchant,description,source,category_source,category_confidence,possible_duplicate_of)
     VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,'manual',$10,$11,$12) RETURNING transaction_id`,
    [userId, b.account_id, categoryId, b.type, b.amount, b.occurred_at, dup ? 'pending_review' : 'confirmed',
      b.merchant ?? null, b.description ?? null, categorySource, confidence, dup]);
  await evaluateAlerts(userId);
  res.status(201).json(await getTx(userId, t.transaction_id));
});

// ------------------------------------------------------------------ تعديل وتصحيح
transactionsRouter.patch('/:id', async (req, res) => {
  const id = uuid.parse(req.params.id);
  const userId = uid(req);
  const b = z.object({
    amount: money.optional(), occurred_at: isoDateTime.optional(), account_id: uuid.optional(),
    category_id: uuid.nullable().optional(), merchant: z.string().max(120).nullable().optional(),
    description: z.string().max(500).nullable().optional(),
  }).strict().parse(req.body);
  const cur = await getTx(userId, id);
  if (cur.transfer_group_id && (b.amount || b.account_id)) {
    throw new AppError(409, 'transfer_locked', 'عدّل التحويل بحذفه وإنشائه من جديد');
  }
  await assertOwned('financial_accounts', 'account_id', b.account_id, userId, getPool());
  await assertOwned('categories', 'category_id', b.category_id, userId, getPool());
  const catChanged = b.category_id !== undefined;
  await query(
    `UPDATE transactions SET amount=COALESCE($3,amount), occurred_at=COALESCE($4,occurred_at), account_id=COALESCE($5,account_id),
       category_id=CASE WHEN $6 THEN $7::uuid ELSE category_id END,
       category_source=CASE WHEN $6 THEN (CASE WHEN $7::uuid IS NULL THEN 'none' ELSE 'user' END) ELSE category_source END,
       category_confidence=CASE WHEN $6 THEN NULL ELSE category_confidence END,
       merchant=CASE WHEN $8 THEN $9 ELSE merchant END, description=CASE WHEN $10 THEN $11 ELSE description END,
       updated_at=now()
     WHERE user_id=$1 AND transaction_id=$2`,
    [userId, id, b.amount ?? null, b.occurred_at ?? null, b.account_id ?? null, catChanged, b.category_id ?? null,
      b.merchant !== undefined, b.merchant ?? null, b.description !== undefined, b.description ?? null]);
  await evaluateAlerts(userId);
  res.json(await getTx(userId, id));
});

/** تأكيد معاملة من قائمة المراجعة (اختياريًا مع تحديد الفئة). */
transactionsRouter.post('/:id/confirm', async (req, res) => {
  const id = uuid.parse(req.params.id);
  const userId = uid(req);
  const b = z.object({ category_id: uuid.nullish(), not_duplicate: z.boolean().default(true) }).parse(req.body ?? {});
  await getTx(userId, id);
  await assertOwned('categories', 'category_id', b.category_id, userId, getPool());
  await tx(async (c) => {
    await query(`UPDATE transactions SET status='confirmed', updated_at=now(),
        possible_duplicate_of = CASE WHEN $3 THEN NULL ELSE possible_duplicate_of END,
        category_id = COALESCE($4, category_id),
        category_source = CASE WHEN $4::uuid IS NOT NULL THEN 'user' ELSE category_source END
      WHERE user_id=$1 AND transaction_id=$2`, [userId, id, b.not_duplicate, b.category_id ?? null], c);
    await query(`UPDATE import_records SET review_status='confirmed' WHERE user_id=$1 AND transaction_id=$2`, [userId, id], c);
  });
  await evaluateAlerts(userId);
  res.json(await getTx(userId, id));
});

async function softDelete(userId: string, id: string, c: PoolClient) {
  const t = await one('SELECT transfer_group_id FROM transactions WHERE user_id=$1 AND transaction_id=$2 AND deleted_at IS NULL', [userId, id], c);
  if (!t) throw notFound('المعاملة');
  const ids = t.transfer_group_id
    ? (await query('SELECT transaction_id FROM transactions WHERE user_id=$1 AND transfer_group_id=$2', [userId, t.transfer_group_id], c)).rows.map((r) => r.transaction_id)
    : [id];
  await query('UPDATE transactions SET deleted_at=now(), updated_at=now() WHERE user_id=$1 AND transaction_id = ANY($2)', [userId, ids], c);
  // إعادة فتح الاستحقاق المرتبط بالمعاملة المحذوفة
  await query(`UPDATE obligation_occurrences SET status='unpaid', paid_transaction_id=NULL WHERE user_id=$1 AND paid_transaction_id = ANY($2)`, [userId, ids], c);
  await query(`DELETE FROM savings_contributions WHERE user_id=$1 AND transaction_id = ANY($2)`, [userId, ids], c);
}

transactionsRouter.delete('/:id', async (req, res) => {
  const userId = uid(req);
  await tx((c) => softDelete(userId, uuid.parse(req.params.id), c));
  await evaluateAlerts(userId);
  res.status(204).end();
});

/** رفض معاملة مستوردة (مثلاً مكررة أو ليست عملية مالية). */
transactionsRouter.post('/:id/reject', async (req, res) => {
  const userId = uid(req);
  const id = uuid.parse(req.params.id);
  await tx(async (c) => {
    await softDelete(userId, id, c);
    await query(`UPDATE import_records SET review_status='rejected' WHERE user_id=$1 AND transaction_id=$2`, [userId, id], c);
  });
  await evaluateAlerts(userId);
  res.status(204).end();
});

// ------------------------------------------------------------------ تحويل بين الحسابات
// السحب النقدي = تحويل من البنك إلى حساب "النقدية". لا يُحتسب مصروفًا.
transactionsRouter.post('/transfers', async (req, res) => {
  const userId = uid(req);
  const b = z.object({ from_account_id: uuid, to_account_id: uuid, amount: money, occurred_at: isoDateTime, description: z.string().max(200).nullish() })
    .refine((x) => x.from_account_id !== x.to_account_id, 'لا يمكن التحويل لنفس الحساب').parse(req.body);
  const group = randomUUID();
  await tx(async (c) => {
    await assertOwned('financial_accounts', 'account_id', b.from_account_id, userId, c);
    await assertOwned('financial_accounts', 'account_id', b.to_account_id, userId, c);
    for (const [acc, type] of [[b.from_account_id, 'transfer_out'], [b.to_account_id, 'transfer_in']] as const) {
      await query(`INSERT INTO transactions(user_id,account_id,type,amount,occurred_at,description,transfer_group_id) VALUES ($1,$2,$3,$4,$5,$6,$7)`,
        [userId, acc, type, b.amount, b.occurred_at, b.description ?? null, group], c);
    }
  });
  const legs = (await query(`${SELECT_TX} WHERE t.user_id=$1 AND t.transfer_group_id=$2 ORDER BY t.type DESC`, [userId, group])).rows;
  res.status(201).json({ transfer_group_id: group, legs });
});

// ------------------------------------------------------------------ استرداد
transactionsRouter.post('/:id/refunds', async (req, res) => {
  const userId = uid(req);
  const id = uuid.parse(req.params.id);
  const b = z.object({ amount: money, occurred_at: isoDateTime, account_id: uuid.optional() }).parse(req.body);
  const created = await tx(async (c) => {
    const orig = await one(`SELECT * FROM transactions WHERE user_id=$1 AND transaction_id=$2 AND deleted_at IS NULL FOR UPDATE`, [userId, id], c);
    if (!orig) throw notFound('المعاملة');
    if (orig.type !== 'expense') throw new AppError(400, 'not_expense', 'الاسترداد يكون على مصروف فقط');
    const refunded = (await one(`SELECT COALESCE(sum(amount),0)::bigint AS s FROM transactions WHERE user_id=$1 AND refund_of_transaction_id=$2 AND deleted_at IS NULL`, [userId, id], c)).s;
    if (refunded + b.amount > orig.amount) throw new AppError(400, 'refund_exceeds', 'إجمالي الاسترداد أكبر من قيمة المصروف');
    await assertOwned('financial_accounts', 'account_id', b.account_id, userId, c);
    return one(`INSERT INTO transactions(user_id,account_id,category_id,type,amount,occurred_at,refund_of_transaction_id,merchant,category_source)
                VALUES ($1,$2,$3,'refund',$4,$5,$6,$7,$8) RETURNING transaction_id`,
      [userId, b.account_id ?? orig.account_id, orig.category_id, b.amount, b.occurred_at, id, orig.merchant, orig.category_source], c);
  });
  await evaluateAlerts(userId);
  res.status(201).json(await getTx(userId, created.transaction_id));
});

/** تحويل معاملة دخل (مثلاً استرداد وصل برسالة) إلى استرداد مرتبط بمصروفه الأصلي. */
transactionsRouter.post('/:id/link-refund', async (req, res) => {
  const userId = uid(req);
  const id = uuid.parse(req.params.id);
  const { refund_of } = z.object({ refund_of: uuid }).parse(req.body);
  await tx(async (c) => {
    const t = await one(`SELECT * FROM transactions WHERE user_id=$1 AND transaction_id=$2 AND deleted_at IS NULL FOR UPDATE`, [userId, id], c);
    const orig = await one(`SELECT * FROM transactions WHERE user_id=$1 AND transaction_id=$2 AND deleted_at IS NULL AND type='expense'`, [userId, refund_of], c);
    if (!t || !orig) throw notFound('المعاملة');
    if (t.type !== 'income') throw new AppError(400, 'not_income', 'يمكن ربط معاملة دخل فقط كاسترداد');
    const refunded = (await one(`SELECT COALESCE(sum(amount),0)::bigint AS s FROM transactions WHERE user_id=$1 AND refund_of_transaction_id=$2 AND deleted_at IS NULL`, [userId, refund_of], c)).s;
    if (refunded + t.amount > orig.amount) throw new AppError(400, 'refund_exceeds', 'إجمالي الاسترداد أكبر من قيمة المصروف');
    await query(`UPDATE transactions SET type='refund', refund_of_transaction_id=$3, category_id=$4, status='confirmed', description=NULL, updated_at=now()
                 WHERE user_id=$1 AND transaction_id=$2`, [userId, id, refund_of, orig.category_id], c);
  });
  await evaluateAlerts(userId);
  res.json(await getTx(userId, id));
});

// ------------------------------------------------------------------ الاستيراد من الموبايل
// الموبايل يحلل الرسالة محليًا ويرسل الحقول فقط. النص الخام لا يصل للسيرفر.
const importItem = z.object({
  fingerprint: z.string().min(8).max(128),
  sender: z.string().max(60).nullish(),
  source_ref: z.string().max(80).nullish(),
  parser_version: z.string().max(20).nullish(),
  parser_confident: z.boolean().default(true),
  type: z.enum(['expense', 'income', 'refund']),
  amount: money,
  occurred_at: isoDateTime,
  merchant: z.string().max(120).nullish(),
  account_id: uuid.nullish(),
});

export const importsRouter = Router();
importsRouter.use(requireAuth);

importsRouter.post('/', async (req, res) => {
  const userId = uid(req);
  const { items } = z.object({ items: z.array(importItem).min(1).max(100) }).parse(req.body);
  const user = await one('SELECT sms_import_enabled FROM users WHERE user_id=$1', [userId]);
  if (!user.sms_import_enabled) throw new AppError(403, 'import_disabled', 'استيراد الرسائل متوقف من الإعدادات');

  const defaultAccount = await one(
    `SELECT account_id FROM financial_accounts WHERE user_id=$1 AND NOT is_archived
     ORDER BY (type IN ('bank','wallet','card')) DESC, created_at LIMIT 1`, [userId]);

  // التصنيف دفعة واحدة قبل فتح معاملة القاعدة
  const toClassify = items.filter((i) => i.type === 'expense' && i.merchant).map((i) => ({ id: i.fingerprint, text: i.merchant! }));
  const cls = await classify(toClassify);

  const results: any[] = [];
  for (const it of items) {
    const r = await tx(async (c) => {
      // 1) نفس البصمة = نفس الحدث وصل مرة أخرى → لا شيء جديد
      const same = await one('SELECT transaction_id FROM import_records WHERE user_id=$1 AND fingerprint=$2', [userId, it.fingerprint], c);
      if (same) return { fingerprint: it.fingerprint, result: 'duplicate', transaction_id: same.transaction_id };

      // 2) نفس مرجع العملية من مصدر آخر (رسالة + إشعار تطبيق) → سجل استيراد يشير لنفس المعاملة
      if (it.source_ref) {
        const ref = await one(`SELECT transaction_id FROM import_records WHERE user_id=$1 AND source_ref=$2 AND transaction_id IS NOT NULL LIMIT 1`, [userId, it.source_ref], c);
        if (ref) {
          await query(`INSERT INTO import_records(user_id,fingerprint,sender,source_ref,parser_version,transaction_id,review_status) VALUES ($1,$2,$3,$4,$5,$6,'duplicate')`,
            [userId, it.fingerprint, it.sender ?? null, it.source_ref, it.parser_version ?? null, ref.transaction_id], c);
          return { fingerprint: it.fingerprint, result: 'linked', transaction_id: ref.transaction_id };
        }
      }

      const accountId = it.account_id ?? defaultAccount?.account_id;
      if (!accountId) throw new AppError(400, 'no_account', 'أضف حسابًا ماليًا أولاً');
      await assertOwned('financial_accounts', 'account_id', accountId, userId, c);

      let categoryId: string | null = null, categorySource = 'none', confidence: number | null = null, classifierReview = false;
      if (it.type === 'expense') {
        const cr = cls?.get(it.fingerprint);
        if (!cls) classifierReview = true;  // خدمة التصنيف متعطلة → مراجعة يدوية
        else if (cr && !cr.needs_review) {
          categoryId = await categoryIdByCode(userId, cr.category_code, c);
          if (categoryId) { categorySource = cr.source; confidence = cr.confidence; }
        } else classifierReview = true;
      } else if (it.type === 'income') {
        categoryId = (await one(`SELECT category_id FROM categories WHERE user_id=$1 AND code='salary'`, [userId], c))?.category_id ?? null;
        categorySource = categoryId ? 'rule' : 'none';
      }
      // 3) تساوي المبلغ والتاريخ لا يكفي للحذف → مراجعة
      const dup = it.type === 'refund' ? null : await findDuplicateCandidate(userId, it.type, it.amount, it.occurred_at, c);
      // الاسترداد من رسالة لا نعرف المصروف الأصلي له → يُسجل مصروفًا سالبًا؟ لا: يدخل كدخل للمراجعة
      const type = it.type === 'refund' ? 'income' : it.type;
      const needsReview = !it.parser_confident || classifierReview || !!dup || it.type === 'refund';
      const t = await one(
        `INSERT INTO transactions(user_id,account_id,category_id,type,amount,occurred_at,status,merchant,source,category_source,category_confidence,possible_duplicate_of,description)
         VALUES ($1,$2,$3,$4,$5,$6,$7,$8,'sms',$9,$10,$11,$12) RETURNING transaction_id, status`,
        [userId, accountId, categoryId, type, it.amount, it.occurred_at, needsReview ? 'pending_review' : 'confirmed',
          it.merchant ?? null, categorySource, confidence, dup, it.type === 'refund' ? 'استرداد من رسالة — اربطه بالمصروف الأصلي' : null], c);
      await query(`INSERT INTO import_records(user_id,fingerprint,sender,source_ref,parser_version,transaction_id,review_status) VALUES ($1,$2,$3,$4,$5,$6,$7)`,
        [userId, it.fingerprint, it.sender ?? null, it.source_ref ?? null, it.parser_version ?? null, t.transaction_id, needsReview ? 'needs_review' : 'auto'], c);
      return { fingerprint: it.fingerprint, result: 'created', transaction_id: t.transaction_id, status: t.status,
        possible_duplicate_of: dup, category_id: categoryId };
    });
    results.push(r);
  }
  await query('UPDATE users SET last_sync_at=now() WHERE user_id=$1', [userId]);
  await evaluateAlerts(userId);
  res.json({ results, classifier_available: cls !== null || toClassify.length === 0 });
});

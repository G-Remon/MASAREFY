// اختبارات القبول الرئيسية (صفحة 12 من المقترح) على الباك إند + خدمة Python الحقيقية + PostgreSQL.
import request from 'supertest';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { createApp } from '../src/app.js';
import { closePool } from '../src/db.js';
import { addDays, todayIn } from '../src/lib/dates.js';

const app = createApp();
const EGP = 100;
const today = todayIn('Africa/Cairo');
const at = (d: string, h = 9) => `${d}T${String(h).padStart(2, '0')}:00:00+02:00`;

async function newUser(email: string) {
  const r = await request(app).post('/api/auth/register').send({ email, password: 'password123', full_name: 'Test' });
  expect(r.status).toBe(201);
  const auth = { Authorization: `Bearer ${r.body.token}` };
  const accounts = await request(app).get('/api/accounts').set(auth);
  const cats = await request(app).get('/api/categories').set(auth);
  const cat = (code: string) => cats.body.find((c: any) => c.code === code).category_id;
  return { auth, cashId: accounts.body[0].account_id, cat };
}

afterAll(async () => { await closePool(); });

describe('رحلة المستخدم ومثال صفحة 4', () => {
  let u: Awaited<ReturnType<typeof newUser>>;
  let bankId: string;
  let periodStart: string;
  let occurrenceId: string;
  let shopTxId: string;

  beforeAll(async () => {
    u = await newUser('ahmed@example.com');
    // موعد الدخل القادم بعد 20 يومًا بالضبط
    const nextIncome = addDays(today, 20);
    const payDay = Number(nextIncome.slice(8, 10));
    await request(app).put('/api/income-plans/primary').set(u.auth).send({ expected_amount: 15000 * EGP, pay_day: payDay }).expect(200);
    const budget = await request(app).get('/api/budgets/current').set(u.auth).expect(200);
    expect(budget.body.next_income_date).toBe(nextIncome);
    periodStart = budget.body.period_start;
    bankId = (await request(app).post('/api/accounts').set(u.auth).send({ name: 'بنك مصر', type: 'bank' }).expect(201)).body.account_id;
  });

  it('المتاح 5000 والمتوسط اليومي 250', async () => {
    await request(app).post('/api/transactions').set(u.auth)
      .send({ type: 'income', amount: 15000 * EGP, occurred_at: at(periodStart), account_id: bankId, category_id: u.cat('salary') }).expect(201);
    await request(app).post('/api/transactions').set(u.auth)
      .send({ type: 'expense', amount: 3000 * EGP, occurred_at: at(today), account_id: bankId, merchant: 'Carrefour Maadi' }).expect(201);
    const shop = await request(app).post('/api/transactions').set(u.auth)
      .send({ type: 'expense', amount: 2000 * EGP, occurred_at: at(today, 11), account_id: bankId, merchant: 'ZARA City Stars' }).expect(201);
    shopTxId = shop.body.transaction_id;
    expect(shop.body.category_name).toBe('التسوق');       // صنفها المصنّف بالقواعد
    expect(shop.body.category_source).toBe('rule');

    const ob = await request(app).post('/api/obligations').set(u.auth)
      .send({ name: 'الإيجار', kind: 'rent', amount: 3000 * EGP, recurrence: 'monthly', start_date: addDays(today, 5) }).expect(201);
    const occ = await request(app).get('/api/obligations/occurrences').set(u.auth).query({ status: 'unpaid' });
    occurrenceId = occ.body.find((o: any) => o.obligation_id === ob.body.obligation_id).occurrence_id;
    await request(app).patch('/api/budgets/current').set(u.auth).send({ savings_allocation: 2000 * EGP }).expect(200);

    const c = (await request(app).get('/api/analytics/cycle').set(u.auth).expect(200)).body;
    expect(c.available_to_spend).toBe(5000 * EGP);
    expect(c.days_remaining).toBe(20);
    expect(c.daily_available).toBe(250 * EGP);
  });

  it('تجربة شراء 2000 نقدًا: المتاح 3000 واليومي 150 بدون تسجيل معاملة', async () => {
    const before = (await request(app).get('/api/transactions').set(u.auth)).body.total;
    const s = (await request(app).post('/api/analytics/scenarios/purchase').set(u.auth).send({ mode: 'cash', price: 2000 * EGP }).expect(200)).body;
    expect(s.after.available_to_spend).toBe(3000 * EGP);
    expect(s.after.daily_available).toBe(150 * EGP);
    expect((await request(app).get('/api/transactions').set(u.auth)).body.total).toBe(before);
  });

  it('دفع الالتزام لا يخصم مرتين', async () => {
    await request(app).post(`/api/obligations/occurrences/${occurrenceId}/pay`).set(u.auth)
      .send({ account_id: bankId, occurred_at: at(today, 12) }).expect(200);
    const c = (await request(app).get('/api/analytics/cycle').set(u.auth)).body;
    expect(c.available_to_spend).toBe(5000 * EGP);
    await request(app).post(`/api/obligations/occurrences/${occurrenceId}/pay`).set(u.auth)
      .send({ account_id: bankId, occurred_at: at(today, 12) }).expect(409);
  });

  it('الاسترداد يخفض المصروف الأصلي، والتحويل لا يُحتسب مصروفًا', async () => {
    await request(app).post(`/api/transactions/${shopTxId}/refunds`).set(u.auth).send({ amount: 500 * EGP, occurred_at: at(today, 13) }).expect(201);
    await request(app).post(`/api/transactions/${shopTxId}/refunds`).set(u.auth).send({ amount: 1600 * EGP, occurred_at: at(today, 13) }).expect(400);
    await request(app).post('/api/transactions/transfers').set(u.auth)
      .send({ from_account_id: bankId, to_account_id: u.cashId, amount: 1000 * EGP, occurred_at: at(today, 14) }).expect(201);
    const c = (await request(app).get('/api/analytics/cycle').set(u.auth)).body;
    expect(c.available_to_spend).toBe(5500 * EGP);
    const accts = (await request(app).get('/api/accounts').set(u.auth)).body;
    expect(accts.find((a: any) => a.account_id === u.cashId).recorded_balance).toBe(1000 * EGP);
  });

  it('حذف معاملة الدفع يعيد فتح الاستحقاق', async () => {
    const occ = (await request(app).get('/api/obligations/occurrences').set(u.auth).query({ status: 'paid' })).body[0];
    await request(app).delete(`/api/transactions/${occ.paid_transaction_id}`).set(u.auth).expect(204);
    const again = (await request(app).get('/api/obligations/occurrences').set(u.auth).query({ status: 'unpaid' })).body;
    expect(again.some((o: any) => o.occurrence_id === occ.occurrence_id)).toBe(true);
  });

  it('عجز الميزانية يظهر والمتاح اليومي صفر + تنبيه', async () => {
    await request(app).patch('/api/budgets/current').set(u.auth).send({ savings_allocation: 20000 * EGP }).expect(200);
    const c = (await request(app).get('/api/analytics/cycle').set(u.auth)).body;
    expect(c.shortfall).toBeGreaterThan(0);
    expect(c.daily_available).toBe(0);
    const alerts = (await request(app).get('/api/alerts').set(u.auth)).body;
    expect(alerts.some((a: any) => a.kind === 'shortfall')).toBe(true);
    expect(alerts.some((a: any) => a.kind === 'due_soon')).toBe(false); // الاستحقاق بعد 5 أيام والإعداد 3
    await request(app).patch('/api/budgets/current').set(u.auth).send({ savings_allocation: 2000 * EGP }).expect(200);
  });

  it('حدود الفئات تولد تنبيه تجاوز', async () => {
    await request(app).put('/api/budgets/current/limits').set(u.auth)
      .send({ limits: [{ category_id: u.cat('groceries'), amount_limit: 2500 * EGP }] }).expect(200);
    const c = (await request(app).get('/api/analytics/cycle').set(u.auth)).body;
    expect(c.category_usage[0].status).toBe('exceeded');
    const alerts = (await request(app).get('/api/alerts').set(u.auth)).body;
    expect(alerts.some((a: any) => a.kind === 'budget_exceeded')).toBe(true);
  });

  it('تقرير الفترة: الفترة السابقة صفر → نسبة التغير null', async () => {
    const r = (await request(app).get('/api/analytics/report').set(u.auth).query({ from: periodStart, to: today }).expect(200)).body;
    expect(r.comparison.previous).toBe(0);
    expect(r.comparison.change_pct).toBeNull();
    expect(r.top_categories.length).toBeGreaterThan(0);
  });

  it('هدف ادخار مع سيناريو خفض', async () => {
    const g = (await request(app).post('/api/goals').set(u.auth)
      .send({ name: 'لابتوب', target_amount: 12000 * EGP, target_date: addDays(today, 200) }).expect(201)).body;
    await request(app).post(`/api/goals/${g.goal_id}/contributions`).set(u.auth).send({ amount: 1000 * EGP }).expect(201);
    const p = (await request(app).get(`/api/goals/${g.goal_id}/progress`).set(u.auth).query({ extra_per_cycle: 500 * EGP }).expect(200)).body;
    expect(p.goal.saved).toBe(1000 * EGP);
    expect(p.progress.remaining).toBe(11000 * EGP);
    expect(p.progress.with_cut.per_cycle).toBe(2500 * EGP);
  });
});

describe('الاستيراد ومنع التكرار والمراجعة', () => {
  it('نفس العملية مرتين لا تتكرر، والمرجع المشترك يربط نفس المعاملة', async () => {
    const u = await newUser('sara@example.com');
    const item = { fingerprint: 'fp-0001-abcdef', sender: 'CIB', source_ref: 'REF123', type: 'expense', amount: 250 * EGP,
      occurred_at: at(today, 10), merchant: 'TALABAT EGYPT', parser_version: 'cib-1' };
    const r1 = (await request(app).post('/api/imports').set(u.auth).send({ items: [item] }).expect(200)).body.results[0];
    expect(r1.result).toBe('created');
    expect(r1.status).toBe('confirmed');
    const r2 = (await request(app).post('/api/imports').set(u.auth).send({ items: [item] }).expect(200)).body.results[0];
    expect(r2).toMatchObject({ result: 'duplicate', transaction_id: r1.transaction_id });
    const r3 = (await request(app).post('/api/imports').set(u.auth).send({ items: [{ ...item, fingerprint: 'fp-push-0001' }] })).body.results[0];
    expect(r3).toMatchObject({ result: 'linked', transaction_id: r1.transaction_id });
    expect((await request(app).get('/api/transactions').set(u.auth)).body.total).toBe(1);

    // تصحيح التصنيف
    const fixed = (await request(app).patch(`/api/transactions/${r1.transaction_id}`).set(u.auth).send({ category_id: u.cat('entertainment') }).expect(200)).body;
    expect(fixed.category_source).toBe('user');
  });

  it('تاجر غير معروف أو مبلغ مشابه → قائمة المراجعة', async () => {
    const u = await newUser('omar@example.com');
    await request(app).post('/api/transactions').set(u.auth)
      .send({ type: 'expense', amount: 400 * EGP, occurred_at: at(today, 9), account_id: u.cashId }).expect(201);
    const res = (await request(app).post('/api/imports').set(u.auth).send({ items: [
      { fingerprint: 'fp-unknown-01', type: 'expense', amount: 77 * EGP, occurred_at: at(today, 8), merchant: 'XYZ 99' },
      { fingerprint: 'fp-dup-0002', type: 'expense', amount: 400 * EGP, occurred_at: at(today, 10), merchant: 'Uber trip' },
    ] }).expect(200)).body.results;
    expect(res[0].status).toBe('pending_review');
    expect(res[1].status).toBe('pending_review');
    expect(res[1].possible_duplicate_of).toBeTruthy();
    const review = (await request(app).get('/api/transactions/review').set(u.auth)).body;
    expect(review.total).toBe(2);
    await request(app).post(`/api/transactions/${res[0].transaction_id}/confirm`).set(u.auth).send({ category_id: u.cat('other') }).expect(200);
    await request(app).post(`/api/transactions/${res[1].transaction_id}/reject`).set(u.auth).expect(204);
    expect((await request(app).get('/api/transactions/review').set(u.auth)).body.total).toBe(0);
  });

  it('إيقاف الاستيراد يرفض الرسائل والإدخال اليدوي مستمر', async () => {
    const u = await newUser('mona@example.com');
    await request(app).patch('/api/me').set(u.auth).send({ sms_import_enabled: false }).expect(200);
    await request(app).post('/api/imports').set(u.auth)
      .send({ items: [{ fingerprint: 'fp-off-00001', type: 'expense', amount: 100, occurred_at: at(today) }] }).expect(403);
    await request(app).post('/api/transactions').set(u.auth)
      .send({ type: 'expense', amount: 100, occurred_at: at(today), account_id: u.cashId }).expect(201);
  });
});

describe('الحالات الحدية والأمان', () => {
  it('شهر بدون معاملات وبدون موعد دخل: لا قسمة ولا أخطاء', async () => {
    const u = await newUser('empty@example.com');
    const c = (await request(app).get('/api/analytics/cycle').set(u.auth).expect(200)).body;
    expect(c.available_to_spend).toBe(0);
    expect(c.daily_available).toBeNull();
    expect(c.warnings).toContain('next_income_date_missing');
  });

  it('عزل بيانات المستخدمين', async () => {
    const a = await newUser('a@example.com');
    const b = await newUser('b@example.com');
    const t = (await request(app).post('/api/transactions').set(a.auth)
      .send({ type: 'expense', amount: 100, occurred_at: at(today), account_id: a.cashId }).expect(201)).body;
    await request(app).get(`/api/transactions/${t.transaction_id}`).set(b.auth).expect(404);
    await request(app).delete(`/api/transactions/${t.transaction_id}`).set(b.auth).expect(404);
    await request(app).post('/api/transactions').set(b.auth)
      .send({ type: 'expense', amount: 100, occurred_at: at(today), account_id: a.cashId }).expect(404);
    await request(app).post('/api/transactions').set(b.auth)
      .send({ type: 'expense', amount: 100, occurred_at: at(today), account_id: b.cashId, category_id: a.cat('food') }).expect(404);
    expect((await request(app).get('/api/transactions').set(b.auth)).body.total).toBe(0);
    await request(app).get('/api/transactions').expect(401);
  });

  it('توقف خدمة Python: التحليل 503 والتسجيل مستمر للمراجعة', async () => {
    const u = await newUser('down@example.com');
    const saved = process.env.ANALYTICS_URL;
    process.env.ANALYTICS_URL = 'http://127.0.0.1:1';
    try {
      await request(app).get('/api/analytics/cycle').set(u.auth).expect(503);
      const r = (await request(app).post('/api/imports').set(u.auth).send({ items: [
        { fingerprint: 'fp-down-00001', type: 'expense', amount: 100, occurred_at: at(today), merchant: 'Talabat' }] }).expect(200)).body;
      expect(r.classifier_available).toBe(false);
      expect(r.results[0].status).toBe('pending_review');
    } finally {
      process.env.ANALYTICS_URL = saved;
    }
  });

  it('التصدير وحذف الحساب', async () => {
    const u = await newUser('bye@example.com');
    await request(app).post('/api/transactions').set(u.auth)
      .send({ type: 'expense', amount: 12345, occurred_at: at(today), account_id: u.cashId, merchant: '=cmd()' }).expect(201);
    const csv = await request(app).get('/api/data/export').set(u.auth).query({ format: 'csv' }).expect(200);
    expect(csv.text).toContain('123.45');
    expect(csv.text).toContain("'=cmd()");
    await request(app).delete('/api/data/account').set(u.auth).send({ password: 'wrong' }).expect(400);
    await request(app).delete('/api/data/account').set(u.auth).send({ password: 'password123' }).expect(204);
    await request(app).post('/api/auth/login').send({ email: 'bye@example.com', password: 'password123' }).expect(401);
  });
});

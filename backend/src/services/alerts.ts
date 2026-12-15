// العضو الثالث: توليد التنبيهات حسب الحدث (تجاوز الحد، اقتراب الاستحقاق، العجز، الملخص الشهري).
// dedupe_key يمنع تكرار نفس التنبيه. الموبايل يسحب التنبيهات غير المقروءة ويعرضها كإشعار محلي.
import { one, query } from '../db.js';
import { callAnalytics } from '../lib/analyticsClient.js';
import { addDays, addMonths } from '../lib/dates.js';
import { buildCycleInput, getUser } from './cycle.js';

const egp = (piasters: number) => (piasters / 100).toLocaleString('en-US', { maximumFractionDigits: 2 });

async function add(userId: string, kind: string, dedupe: string, title: string, body: string, data: object = {}) {
  await query(`INSERT INTO alerts(user_id,kind,title,body,data,dedupe_key) VALUES ($1,$2,$3,$4,$5,$6)
               ON CONFLICT (user_id, dedupe_key) DO NOTHING`, [userId, kind, title, body, data, dedupe]);
}

/** يُستدعى بعد أي تغيير في المعاملات أو الالتزامات أو الميزانية. لا يرمي أخطاء أبدًا. */
export async function evaluateAlerts(userId: string): Promise<void> {
  try {
    const user = await getUser(userId);
    const s = user.settings ?? {};
    const { ctx, input } = await buildCycleInput(userId);
    const bid = ctx.budget.budget_id;

    if (s.alerts?.due_soon !== false) {
      const horizon = addDays(ctx.today, s.due_soon_days ?? 3);
      const due = (await query(
        `SELECT o.occurrence_id, o.due_date, o.amount, ob.name FROM obligation_occurrences o
         JOIN obligations ob ON ob.obligation_id=o.obligation_id
         WHERE o.user_id=$1 AND o.status='unpaid' AND ob.is_active AND o.due_date BETWEEN $2 AND $3`,
        [userId, ctx.today, horizon])).rows;
      for (const d of due) {
        await add(userId, 'due_soon', `due:${d.occurrence_id}`, `استحقاق قريب: ${d.name}`,
          `مطلوب ${egp(d.amount)} جنيه بتاريخ ${d.due_date}`, { occurrence_id: d.occurrence_id });
      }
    }

    const r: any = await callAnalytics('/v1/cycle', input);
    if (s.alerts?.budget_limit !== false) {
      for (const u of r.category_usage) {
        if (u.status === 'warning') {
          await add(userId, 'budget_warning', `bw:${bid}:${u.category_id}`, `اقتربت من حد ${u.name}`,
            `صرفت ${u.used_pct}% من حد الفئة (${egp(u.spent)} من ${egp(u.limit)} جنيه)`, { category_id: u.category_id });
        } else if (u.status === 'exceeded') {
          await add(userId, 'budget_exceeded', `be:${bid}:${u.category_id}`, `تجاوزت حد ${u.name}`,
            `صرفت ${egp(u.spent)} جنيه والحد ${egp(u.limit)} جنيه`, { category_id: u.category_id });
        }
      }
    }
    if (r.shortfall > 0) {
      await add(userId, 'shortfall', `sf:${bid}`, 'عجز في الميزانية',
        `الالتزامات والادخار أكبر من المتاح بمقدار ${egp(r.shortfall)} جنيه حتى الدخل القادم`, {});
    }
  } catch {
    // التنبيهات لا يجب أن تُفشل أي عملية أساسية (مثلاً لو خدمة Python واقفة)
  }
}

/** ملخص الشهر السابق — يُنشأ مرة واحدة عند أول طلب للتنبيهات بعد بداية الشهر. */
export async function ensureMonthlySummary(userId: string, today: string) {
  const user = await getUser(userId);
  if (user.settings?.alerts?.monthly_summary === false) return;
  const firstOfThis = today.slice(0, 8) + '01';
  const prevStart = addMonths(firstOfThis, -1);
  const prevEnd = addDays(firstOfThis, -1);
  const key = `ms:${prevStart.slice(0, 7)}`;
  if (await one('SELECT 1 FROM alerts WHERE user_id=$1 AND dedupe_key=$2', [userId, key])) return;
  const hasData = await one(`SELECT 1 FROM transactions WHERE user_id=$1 AND deleted_at IS NULL
                              AND occurred_at >= $2::date AND occurred_at < $3::date LIMIT 1`, [userId, prevStart, firstOfThis]);
  if (!hasData) return;
  try {
    const txs = (await query(`SELECT t.transaction_id AS id, t.type, t.amount, t.occurred_at, t.status, t.category_id,
        c.name AS category_name, t.refund_of_transaction_id AS refund_of
      FROM transactions t LEFT JOIN categories c ON c.category_id=t.category_id
      WHERE t.user_id=$1 AND t.deleted_at IS NULL AND t.occurred_at >= ($2::date - interval '32 day') AND t.occurred_at < $3::date + interval '1 day'`,
      [userId, prevStart, firstOfThis])).rows.map((t) => ({ ...t, occurred_at: new Date(t.occurred_at).toISOString() }));
    const s: any = await callAnalytics('/v1/reports/monthly-summary', {
      as_of: prevEnd, timezone: user.timezone, currency: user.currency, date_from: prevStart, date_to: prevEnd, transactions: txs,
    });
    await add(userId, 'monthly_summary', key, `ملخص شهر ${prevStart.slice(0, 7)}`,
      s.summary_lines.join('\n') || 'لا توجد بيانات كافية', { totals: s.report.totals });
  } catch { /* يُعاد المحاولة في الطلب التالي */ }
}

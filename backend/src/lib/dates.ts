// أدوات التواريخ: كل التواريخ "اليومية" نصوص YYYY-MM-DD بتوقيت المستخدم.

export function todayIn(tz: string, now = new Date()): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: tz, year: 'numeric', month: '2-digit', day: '2-digit' }).format(now);
}

const pad = (n: number) => String(n).padStart(2, '0');
export const ymd = (y: number, m: number, d: number) => `${y}-${pad(m)}-${pad(d)}`;
const daysInMonth = (y: number, m: number) => new Date(Date.UTC(y, m, 0)).getUTCDate();

export function payDate(y: number, m: number, payDay: number): string {
  return ymd(y, m, Math.min(payDay, daysInMonth(y, m)));
}

export function addDays(date: string, n: number): string {
  const d = new Date(date + 'T00:00:00Z');
  d.setUTCDate(d.getUTCDate() + n);
  return d.toISOString().slice(0, 10);
}

export function addMonths(date: string, n: number, anchorDay?: number): string {
  const [y, m, d] = date.split('-').map(Number);
  const total = (m - 1) + n;
  const ny = y + Math.floor(total / 12);
  const nm = (total % 12 + 12) % 12 + 1;
  return ymd(ny, nm, Math.min(anchorDay ?? d, daysInMonth(ny, nm)));
}

/** دورة الدخل التي تحتوي اليوم: تبدأ في آخر موعد قبض <= اليوم وتنتهي قبل الموعد التالي. */
export function cycleFor(today: string, payDay: number) {
  const [y, m] = today.split('-').map(Number);
  let start = payDate(y, m, payDay);
  if (start > today) {
    const prev = addMonths(ymd(y, m, 1), -1);
    const [py, pm] = prev.split('-').map(Number);
    start = payDate(py, pm, payDay);
  }
  const [sy, sm] = start.split('-').map(Number);
  const nextMonth = addMonths(ymd(sy, sm, 1), 1);
  const [ny, nm] = nextMonth.split('-').map(Number);
  const nextIncome = payDate(ny, nm, payDay);
  return { periodStart: start, periodEnd: addDays(nextIncome, -1), nextIncomeDate: nextIncome };
}

/** دورة شهرية عادية عند غياب خطة الدخل. */
export function calendarMonth(today: string) {
  const [y, m] = today.split('-').map(Number);
  return { periodStart: ymd(y, m, 1), periodEnd: ymd(y, m, daysInMonth(y, m)), nextIncomeDate: null as string | null };
}

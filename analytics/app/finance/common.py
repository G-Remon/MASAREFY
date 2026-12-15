from __future__ import annotations

import calendar
from datetime import date, datetime
from zoneinfo import ZoneInfo

from ..schemas import Tx


def local_date(dt: datetime, tz: str) -> date:
    """تاريخ المعاملة بالتوقيت المحلي للمستخدم (للتجميع اليومي)."""
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=ZoneInfo("UTC"))
    return dt.astimezone(ZoneInfo(tz)).date()


def confirmed(txs: list[Tx]) -> list[Tx]:
    return [t for t in txs if t.status == "confirmed"]


def in_range(txs: list[Tx], tz: str, start: date, end: date) -> list[Tx]:
    return [t for t in txs if start <= local_date(t.occurred_at, tz) <= end]


def net_expense_by_tx(txs: list[Tx]) -> dict[str, int]:
    """صافي كل مصروف بعد طرح الاستردادات المرتبطة به.

    الاسترداد يخفض المصروف الأصلي. إذا تجاوز الاسترداد قيمة المصروف لا ينزل الصافي تحت الصفر.
    الاسترداد غير المرتبط بمصروف موجود في القائمة يُعامل كخصم مستقل (قيمة سالبة) تحت مفتاحه.
    """
    net: dict[str, int] = {t.id: t.amount for t in txs if t.type == "expense"}
    for r in (t for t in txs if t.type == "refund"):
        if r.refund_of in net:
            net[r.refund_of] = max(0, net[r.refund_of] - r.amount)
        else:
            net[r.id] = -r.amount
    return net


def totals(txs: list[Tx]) -> dict[str, int]:
    """إجماليات الدخل والمصروف. التحويلات بين الحسابات لا تُحتسب أبدًا."""
    income = sum(t.amount for t in txs if t.type == "income")
    gross_exp = sum(t.amount for t in txs if t.type == "expense")
    refunds = sum(t.amount for t in txs if t.type == "refund")
    net_exp = max(0, sum(net_expense_by_tx(txs).values()))
    return {"income": income, "gross_expenses": gross_exp, "refunds": refunds, "net_expenses": net_exp}


def pay_date_in_month(year: int, month: int, pay_day: int) -> date:
    last = calendar.monthrange(year, month)[1]
    return date(year, month, min(pay_day, last))


def next_pay_dates(after: date, until: date, pay_day: int) -> list[date]:
    """مواعيد الدخل الواقعة بعد after وحتى until (شاملة)."""
    out: list[date] = []
    y, m = after.year, after.month
    while True:
        d = pay_date_in_month(y, m, pay_day)
        if d > until:
            break
        if d > after:
            out.append(d)
        m += 1
        if m == 13:
            y, m = y + 1, 1
    return out


def pct(part: int, whole: int) -> float | None:
    if whole == 0:
        return None
    return round(part * 100 / whole, 1)

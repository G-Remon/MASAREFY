"""حساب المتاح للصرف في دورة الدخل الحالية + التوقع البسيط حتى المرتب.

المتاح التقديري = مخصص بداية الدورة + الدخل المستلم − صافي المصروفات
                 − الالتزامات القادمة غير المدفوعة − مخصص الادخار
المتوسط اليومي = المتاح الموجب ÷ الأيام المتبقية حتى موعد الدخل القادم
"""
from __future__ import annotations

from datetime import datetime, timezone
from collections import defaultdict

from ..schemas import CALCULATION_VERSION, CycleInput
from .common import confirmed, in_range, net_expense_by_tx, pct, totals

MIN_DAYS_FOR_FORECAST = 3


def analyze_cycle(inp: CycleInput) -> dict:
    warnings: list[str] = []
    tz = inp.timezone

    period_txs = in_range(inp.transactions, tz, inp.period_start, inp.as_of)
    pending_count = sum(1 for t in period_txs if t.status == "pending_review")
    txs = confirmed(period_txs)
    t = totals(txs)

    # الالتزامات غير المدفوعة المستحقة قبل الدخل القادم (بما فيها المتأخرة)
    if inp.next_income_date is not None:
        upcoming = [o for o in inp.unpaid_obligations if o.due_date < inp.next_income_date]
        days_remaining = (inp.next_income_date - inp.as_of).days
    else:
        upcoming = list(inp.unpaid_obligations)
        days_remaining = None
        warnings.append("next_income_date_missing")
    upcoming_total = sum(o.amount for o in upcoming)

    available = (inp.opening_allocation + t["income"] - t["net_expenses"]
                 - upcoming_total - inp.savings_allocation)
    shortfall = max(0, -available)

    if days_remaining is None or days_remaining <= 0:
        daily_available = None  # لا قسمة عند انعدام الأيام المتبقية
        if days_remaining is not None:
            warnings.append("income_date_reached")
    else:
        daily_available = max(0, available) // days_remaining

    # ---- توقع بسيط (ليس ML): متوسط الصرف غير الملتزم به × الأيام المتبقية
    days_elapsed = (inp.as_of - inp.period_start).days + 1
    net_by_tx = net_expense_by_tx(txs)
    obligation_ids = {x.id for x in txs if x.is_obligation_payment}
    discretionary = max(0, sum(v for k, v in net_by_tx.items() if k not in obligation_ids))
    if days_elapsed >= MIN_DAYS_FOR_FORECAST and days_remaining and days_remaining > 0:
        avg_daily_spend = discretionary // days_elapsed
        projected_spend = avg_daily_spend * days_remaining
        projected_end = available - projected_spend
        forecast = {
            "status": "ok",
            "avg_daily_spend": avg_daily_spend,
            "projected_spend": projected_spend,
            "projected_end_balance": projected_end,
            "projected_shortfall": max(0, -projected_end),
            "method": "average_daily_discretionary_spend",
        }
    else:
        forecast = {"status": "insufficient_data", "avg_daily_spend": None,
                    "projected_spend": None, "projected_end_balance": None,
                    "projected_shortfall": None, "method": "average_daily_discretionary_spend"}

    # ---- استهلاك حدود الفئات
    spent_by_cat: dict[str, int] = defaultdict(int)
    cat_of = {x.id: x.category_id for x in txs}
    for tx_id, v in net_by_tx.items():
        c = cat_of.get(tx_id)
        if c:
            spent_by_cat[c] += v
    category_usage = []
    for lim in inp.category_limits:
        spent = max(0, spent_by_cat.get(lim.category_id, 0))
        used = pct(spent, lim.amount_limit)
        status = "exceeded" if spent > lim.amount_limit else (
            "warning" if used is not None and used >= inp.budget_warn_pct else "ok")
        category_usage.append({"category_id": lim.category_id, "name": lim.name,
                               "limit": lim.amount_limit, "spent": spent,
                               "remaining": lim.amount_limit - spent, "used_pct": used, "status": status})

    if pending_count:
        warnings.append("pending_transactions_excluded")

    return {
        "currency": inp.currency,
        "as_of": inp.as_of.isoformat(),
        "period_start": inp.period_start.isoformat(),
        "next_income_date": inp.next_income_date.isoformat() if inp.next_income_date else None,
        "opening_allocation": inp.opening_allocation,
        "income_received": t["income"],
        "net_expenses": t["net_expenses"],
        "refunds": t["refunds"],
        "upcoming_obligations": upcoming_total,
        "upcoming_obligations_list": [
            {"occurrence_id": o.occurrence_id, "name": o.name, "due_date": o.due_date.isoformat(), "amount": o.amount}
            for o in sorted(upcoming, key=lambda o: o.due_date)],
        "savings_allocation": inp.savings_allocation,
        "available_to_spend": available,
        "shortfall": shortfall,
        "days_remaining": days_remaining,
        "daily_available": daily_available,
        "forecast": forecast,
        "category_usage": category_usage,
        "pending_review_count": pending_count,
        "warnings": warnings,
        "calculation_version": CALCULATION_VERSION,
        "generated_at": datetime.now(timezone.utc).isoformat(),
    }

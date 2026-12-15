"""سيناريوهات "ماذا لو" — لا تغير السجل المالي أبدًا؛ النتيجة مؤقتة.

لا نفترض فائدة أو شروط تمويل لم يدخلها المستخدم.
"""
from __future__ import annotations

import math
from datetime import date, timedelta

from ..schemas import CALCULATION_VERSION, GoalInput, PurchaseInput
from .common import next_pay_dates
from .cycle import analyze_cycle


def _add_months(d: date, n: int) -> date:
    import calendar
    m = d.month - 1 + n
    y = d.year + m // 12
    m = m % 12 + 1
    return date(y, m, min(d.day, calendar.monthrange(y, m)[1]))


def installment_schedule(first: date, count: int, amount: int, frequency: str) -> list[dict]:
    out = []
    for i in range(count):
        due = _add_months(first, i) if frequency == "monthly" else first + timedelta(weeks=i)
        out.append({"due_date": due, "amount": amount})
    return out


def purchase_scenario(inp: PurchaseInput) -> dict:
    base = analyze_cycle(inp.cycle)
    p = inp.purchase
    cycle_end = inp.cycle.next_income_date  # الاستحقاقات قبل هذا التاريخ تقع في الدورة الحالية
    errors: list[str] = []

    if p.mode == "cash":
        current_impact = p.price + p.fees
        future: list[dict] = []
        total_cost = p.price + p.fees
    else:
        if p.installments_count <= 0 or p.installment_amount <= 0 or p.first_due_date is None:
            errors.append("installment_details_required")
            return {"errors": errors}
        sched = installment_schedule(p.first_due_date, p.installments_count, p.installment_amount, p.frequency)
        in_cycle = [s for s in sched if cycle_end is None or s["due_date"] < cycle_end]
        if cycle_end is None:
            in_cycle = [s for s in sched if s["due_date"] <= inp.cycle.as_of]
        future = [s for s in sched if s not in in_cycle]
        current_impact = p.down_payment + p.fees + sum(s["amount"] for s in in_cycle)
        total_cost = p.down_payment + p.fees + p.installment_amount * p.installments_count

    after_available = base["available_to_spend"] - current_impact
    days = base["days_remaining"]
    after_daily = (max(0, after_available) // days) if days and days > 0 else None

    return {
        "currency": base["currency"],
        "mode": p.mode,
        "before": {"available_to_spend": base["available_to_spend"], "daily_available": base["daily_available"],
                   "shortfall": base["shortfall"]},
        "after": {"available_to_spend": after_available, "daily_available": after_daily,
                  "shortfall": max(0, -after_available)},
        "current_cycle_impact": current_impact,
        "future_commitments": [{"due_date": s["due_date"].isoformat(), "amount": s["amount"]} for s in future],
        "future_commitments_total": sum(s["amount"] for s in future),
        "total_cost": total_cost,
        "extra_cost_over_price": total_cost - p.price,
        "days_remaining": days,
        "is_affordable_now": after_available >= 0,
        "recorded": False,  # السيناريو لا يُسجل كمعاملة
        "assumptions": ["no_interest_beyond_entered_fees"] if p.mode == "installment" else [],
        "calculation_version": CALCULATION_VERSION,
    }


def goal_progress(inp: GoalInput) -> dict:
    """تقدم هدف الادخار والمطلوب لكل دورة دخل، مع سيناريو خفض المصروفات اختياريًا."""
    saved = max(0, inp.saved)
    remaining = max(0, inp.target_amount - saved)

    if inp.pay_day:
        cycles_remaining = len(next_pay_dates(inp.as_of, inp.target_date, inp.pay_day))
    else:  # بدون موعد دخل: نعد الشهور المتبقية
        cycles_remaining = max(0, (inp.target_date.year - inp.as_of.year) * 12 + inp.target_date.month - inp.as_of.month)

    required_per_cycle = (math.ceil(remaining / cycles_remaining) if cycles_remaining > 0
                          else (remaining if remaining else 0))

    # الخطة الخطية من تاريخ الإنشاء حتى الموعد المستهدف
    total_days = max(1, (inp.target_date - inp.created_on).days)
    elapsed = min(total_days, max(0, (inp.as_of - inp.created_on).days))
    expected_by_now = inp.target_amount * elapsed // total_days
    gap = expected_by_now - saved  # موجب = متأخر عن الخطة

    def projection(per_cycle: int) -> dict:
        if remaining == 0:
            return {"per_cycle": per_cycle, "cycles_needed": 0, "meets_target_date": True}
        if per_cycle <= 0:
            return {"per_cycle": per_cycle, "cycles_needed": None, "meets_target_date": False}
        n = math.ceil(remaining / per_cycle)
        return {"per_cycle": per_cycle, "cycles_needed": n, "meets_target_date": n <= cycles_remaining}

    result = {
        "target_amount": inp.target_amount,
        "saved": saved,
        "remaining": remaining,
        "progress_pct": round(min(100.0, saved * 100 / inp.target_amount), 1),
        "cycles_remaining": cycles_remaining,
        "required_per_cycle": required_per_cycle,
        "expected_saved_by_now": expected_by_now,
        "gap_vs_plan": gap,
        "status": "achieved" if remaining == 0 else ("overdue" if cycles_remaining == 0 else
                  ("on_track" if gap <= 0 else "behind")),
        "current_plan": projection(inp.current_per_cycle),
        "calculation_version": CALCULATION_VERSION,
    }
    if inp.extra_per_cycle:
        result["with_cut"] = projection(inp.current_per_cycle + inp.extra_per_cycle)
        result["assumptions"] = ["cut_continues_every_cycle", "savings_go_to_goal"]
    return result

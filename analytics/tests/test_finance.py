"""اختبارات القبول للحسابات المالية — مبنية على المثال في صفحة 4 من المقترح وحالات صفحة 12."""
from datetime import date

from app.finance.cycle import analyze_cycle
from app.finance.reports import build_report, monthly_summary
from app.finance.scenarios import goal_progress, purchase_scenario
from app.schemas import CycleInput, GoalInput, PurchaseInput, PurchaseScenario, ReportInput, Tx

EGP = 100  # قرش


def tx(id, type, amount_egp, day, **kw):
    return Tx(id=id, type=type, amount=amount_egp * EGP, occurred_at=f"2026-12-{day:02d}T10:00:00+02:00", **kw)


def page4_cycle(**overrides) -> CycleInput:
    base = dict(
        as_of=date(2026, 12, 10), period_start=date(2026, 12, 1), next_income_date=date(2026, 12, 30),
        opening_allocation=0, savings_allocation=2000 * EGP,
        transactions=[tx("inc", "income", 15000, 1), tx("e1", "expense", 3000, 3, category_id="food"),
                      tx("e2", "expense", 2000, 6, category_id="shop")],
        unpaid_obligations=[{"occurrence_id": "o1", "name": "ايجار", "due_date": "2026-12-25", "amount": 3000 * EGP}],
    )
    base.update(overrides)
    return CycleInput(**base)


# ------------------------------------------------------------ مثال صفحة 4
def test_page4_available_and_daily():
    r = analyze_cycle(page4_cycle())
    assert r["income_received"] == 15000 * EGP
    assert r["net_expenses"] == 5000 * EGP
    assert r["upcoming_obligations"] == 3000 * EGP
    assert r["available_to_spend"] == 5000 * EGP
    assert r["days_remaining"] == 20
    assert r["daily_available"] == 250 * EGP
    assert r["shortfall"] == 0


def test_page4_cash_purchase_2000():
    r = purchase_scenario(PurchaseInput(cycle=page4_cycle(), purchase=PurchaseScenario(mode="cash", price=2000 * EGP)))
    assert r["after"]["available_to_spend"] == 3000 * EGP
    assert r["after"]["daily_available"] == 150 * EGP
    assert r["recorded"] is False


def test_installment_splits_current_and_future_cycles():
    p = PurchaseScenario(mode="installment", price=12000 * EGP, down_payment=2000 * EGP,
                         installment_amount=1000 * EGP, installments_count=10, first_due_date=date(2026, 12, 20))
    r = purchase_scenario(PurchaseInput(cycle=page4_cycle(), purchase=p))
    assert r["current_cycle_impact"] == 3000 * EGP  # مقدم + قسط 20 ديسمبر
    assert len(r["future_commitments"]) == 9
    assert r["total_cost"] == 12000 * EGP
    assert r["extra_cost_over_price"] == 0


def test_savings_goal_12000_over_6_cycles():
    g = goal_progress(GoalInput(as_of=date(2026, 12, 10), created_on=date(2026, 12, 10),
                                target_amount=12000 * EGP, target_date=date(2027, 6, 10), pay_day=30))
    assert g["cycles_remaining"] == 6
    assert g["required_per_cycle"] == 2000 * EGP


def test_goal_cut_scenario():
    g = goal_progress(GoalInput(as_of=date(2026, 12, 10), created_on=date(2026, 12, 10),
                                target_amount=12000 * EGP, target_date=date(2027, 6, 10), pay_day=30,
                                current_per_cycle=1500 * EGP, extra_per_cycle=500 * EGP))
    assert g["current_plan"]["meets_target_date"] is False
    assert g["with_cut"]["cycles_needed"] == 6 and g["with_cut"]["meets_target_date"] is True


# ------------------------------------------------------------ قواعد صفحة 12
def test_transfer_not_counted_as_expense():
    extra = [Tx(id="t1", type="transfer_out", amount=1000 * EGP, occurred_at="2026-12-05T10:00:00+02:00"),
             Tx(id="t2", type="transfer_in", amount=1000 * EGP, occurred_at="2026-12-05T10:00:00+02:00")]
    c = page4_cycle()
    r = analyze_cycle(page4_cycle(transactions=c.transactions + extra))
    assert r["available_to_spend"] == 5000 * EGP


def test_refund_reduces_original_expense():
    c = page4_cycle()
    refund = Tx(id="r1", type="refund", amount=500 * EGP, occurred_at="2026-12-08T10:00:00+02:00", refund_of="e2")
    r = analyze_cycle(page4_cycle(transactions=c.transactions + [refund]))
    assert r["net_expenses"] == 4500 * EGP
    assert r["available_to_spend"] == 5500 * EGP


def test_paid_obligation_not_double_deducted():
    # الإيجار اتدفع: بقى معاملة مصروف، والاستحقاق اتقفل (مش في unpaid_obligations)
    c = page4_cycle()
    paid = tx("rent", "expense", 3000, 9, is_obligation_payment=True)
    r = analyze_cycle(page4_cycle(transactions=c.transactions + [paid], unpaid_obligations=[]))
    assert r["available_to_spend"] == 5000 * EGP


def test_pending_transactions_excluded_and_counted():
    c = page4_cycle()
    pend = tx("p1", "expense", 999, 7, status="pending_review")
    r = analyze_cycle(page4_cycle(transactions=c.transactions + [pend]))
    assert r["available_to_spend"] == 5000 * EGP
    assert r["pending_review_count"] == 1
    assert "pending_transactions_excluded" in r["warnings"]


def test_shortfall_makes_daily_zero():
    r = analyze_cycle(page4_cycle(savings_allocation=9000 * EGP))
    assert r["available_to_spend"] == -2000 * EGP
    assert r["shortfall"] == 2000 * EGP
    assert r["daily_available"] == 0


def test_missing_income_date_no_division():
    r = analyze_cycle(page4_cycle(next_income_date=None))
    assert r["days_remaining"] is None and r["daily_available"] is None
    assert "next_income_date_missing" in r["warnings"]


def test_income_day_reached_no_division():
    r = analyze_cycle(page4_cycle(as_of=date(2026, 12, 30)))
    assert r["daily_available"] is None


def test_forecast_projection():
    r = analyze_cycle(page4_cycle())
    f = r["forecast"]
    assert f["status"] == "ok"
    assert f["avg_daily_spend"] == 500 * EGP          # 5000 / 10 أيام
    assert f["projected_spend"] == 10000 * EGP
    assert f["projected_shortfall"] == 5000 * EGP


def test_category_limit_status():
    r = analyze_cycle(page4_cycle(category_limits=[{"category_id": "food", "name": "اكل", "amount_limit": 3500 * EGP},
                                                   {"category_id": "shop", "name": "تسوق", "amount_limit": 1500 * EGP}]))
    st = {u["category_id"]: u["status"] for u in r["category_usage"]}
    assert st == {"food": "warning", "shop": "exceeded"}


def test_timezone_day_boundary():
    # 23:30 UTC يوم 30 نوفمبر = 01:30 القاهرة يوم 1 ديسمبر → داخل الدورة
    late = Tx(id="x", type="expense", amount=100 * EGP, occurred_at="2026-11-30T23:30:00+00:00")
    c = page4_cycle()
    r = analyze_cycle(page4_cycle(transactions=c.transactions + [late]))
    assert r["net_expenses"] == 5100 * EGP


# ------------------------------------------------------------ التقارير
def test_report_zero_previous_period_pct_is_null():
    r = build_report(ReportInput(as_of=date(2026, 12, 31), date_from=date(2026, 12, 1), date_to=date(2026, 12, 31),
                                 transactions=page4_cycle().transactions))
    assert r["comparison"]["previous"] == 0
    assert r["comparison"]["change_pct"] is None
    assert r["comparison"]["change"] == 5000 * EGP


def test_report_partial_month_compares_same_days():
    txs = [Tx(id="n1", type="expense", amount=100 * EGP, occurred_at="2026-11-05T10:00:00+02:00"),
           Tx(id="n2", type="expense", amount=900 * EGP, occurred_at="2026-11-25T10:00:00+02:00"),
           Tx(id="d1", type="expense", amount=200 * EGP, occurred_at="2026-12-05T10:00:00+02:00")]
    r = build_report(ReportInput(as_of=date(2026, 12, 10), date_from=date(2026, 12, 1), date_to=date(2026, 12, 30),
                                 transactions=txs))
    c = r["comparison"]
    assert c["basis"] == "same_elapsed_days"
    assert c["previous"] == 100 * EGP  # فقط أول 10 أيام من الفترة السابقة
    assert c["change_pct"] == 100.0


def test_empty_month():
    r = build_report(ReportInput(as_of=date(2026, 12, 31), date_from=date(2026, 12, 1), date_to=date(2026, 12, 31)))
    assert r["totals"]["expenses"] == 0
    assert "no_expenses_in_period" in r["data_quality"]
    assert len(r["series"]["daily"]) == 31


def test_monthly_summary_lines():
    s = monthly_summary(ReportInput(as_of=date(2026, 12, 31), date_from=date(2026, 12, 1), date_to=date(2026, 12, 31),
                                    transactions=[tx("a", "expense", 600, 2, category_id="f", category_name="الطعام"),
                                                  tx("b", "expense", 400, 3, category_id="t", category_name="المواصلات")]))
    assert s["summary_lines"][0] == "أكثر فئة إنفاقًا: الطعام (60.0% من المصروفات)"

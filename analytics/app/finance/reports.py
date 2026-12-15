"""التقارير: الصرف يوميًا/أسبوعيًا/شهريًا، أعلى الفئات، أيام الصرف المرتفع، ومقارنة عادلة بالفترة السابقة.

المقارنة العادلة: إذا كانت الفترة الحالية لم تكتمل (date_to بعد as_of) نقارن عدد الأيام المنقضية
بنفس عدد الأيام من بداية الفترة السابقة، ونوضح ذلك في الحقل comparison.basis.
"""
from __future__ import annotations

import statistics
from collections import defaultdict
from datetime import date, timedelta

from ..schemas import CALCULATION_VERSION, ReportInput, Tx
from .common import confirmed, local_date, net_expense_by_tx, pct, totals


def _expense_rows(txs: list[Tx], tz: str) -> list[tuple[date, str, str, int]]:
    """(التاريخ، رقم الفئة، اسم الفئة، الصافي) لكل مصروف بعد الاستردادات."""
    by_id = {t.id: t for t in txs}
    rows = []
    for tx_id, v in net_expense_by_tx(txs).items():
        t = by_id[tx_id]
        cat_id = t.category_id
        cat_name = t.category_name
        rows.append((local_date(t.occurred_at, tz), cat_id or "uncategorized", cat_name or "غير مصنف", v))
    return rows


def _sum_between(rows, start: date, end: date) -> int:
    return sum(v for d, _, _, v in rows if start <= d <= end)


def _by_category(rows, start: date, end: date) -> dict[str, dict]:
    acc: dict[str, dict] = {}
    for d, cid, cname, v in rows:
        if start <= d <= end:
            e = acc.setdefault(cid, {"category_id": cid, "name": cname, "amount": 0})
            e["amount"] += v
    return acc


def build_report(inp: ReportInput) -> dict:
    tz = inp.timezone
    txs = confirmed(inp.transactions)
    rows = _expense_rows(txs, tz)

    start = inp.date_from
    effective_end = min(inp.date_to, inp.as_of)
    is_partial = inp.date_to > inp.as_of
    length = (inp.date_to - inp.date_from).days + 1
    elapsed = max(0, (effective_end - start).days + 1)

    prev_start = start - timedelta(days=length)
    prev_end_full = start - timedelta(days=1)
    prev_end = prev_start + timedelta(days=elapsed - 1) if is_partial else prev_end_full

    cur_txs = [t for t in txs if start <= local_date(t.occurred_at, tz) <= effective_end]
    cur_tot = totals(cur_txs)

    # ---- سلاسل الرسوم
    daily = defaultdict(int)
    for d, _, _, v in rows:
        if start <= d <= effective_end:
            daily[d] += v
    daily_series = []
    d = start
    while d <= effective_end:
        daily_series.append({"date": d.isoformat(), "amount": max(0, daily.get(d, 0))})
        d += timedelta(days=1)

    weekly = defaultdict(int)
    monthly = defaultdict(int)
    for item in daily_series:
        dd = date.fromisoformat(item["date"])
        wk_start = dd - timedelta(days=(dd.weekday() + 2) % 7)  # الأسبوع يبدأ السبت
        weekly[wk_start] += item["amount"]
        monthly[dd.strftime("%Y-%m")] += item["amount"]

    # ---- أعلى الفئات
    cur_cats = _by_category(rows, start, effective_end)
    total_exp = max(0, sum(c["amount"] for c in cur_cats.values()))
    top_categories = sorted(cur_cats.values(), key=lambda c: -c["amount"])
    for c in top_categories:
        c["share_pct"] = pct(c["amount"], total_exp)

    # ---- أيام الصرف المرتفع: أعلى من المتوسط + انحراف معياري واحد (أيام فيها صرف فقط)
    spend_days = [x["amount"] for x in daily_series if x["amount"] > 0]
    high_days = []
    if len(spend_days) >= 3:
        mean = statistics.mean(spend_days)
        sd = statistics.pstdev(spend_days)
        threshold = mean + sd
        high_days = sorted([x for x in daily_series if x["amount"] > threshold],
                           key=lambda x: -x["amount"])[:5]

    # ---- المقارنة
    prev_total = max(0, _sum_between(rows, prev_start, prev_end))
    cur_total = total_exp
    prev_cats = _by_category(rows, prev_start, prev_end)
    changes = []
    for cid in set(cur_cats) | set(prev_cats):
        cur_v = cur_cats.get(cid, {}).get("amount", 0)
        prev_v = prev_cats.get(cid, {}).get("amount", 0)
        name = (cur_cats.get(cid) or prev_cats.get(cid))["name"]
        changes.append({"category_id": cid, "name": name, "current": cur_v, "previous": prev_v,
                        "change": cur_v - prev_v, "change_pct": pct(cur_v - prev_v, prev_v)})
    changes.sort(key=lambda c: -abs(c["change"]))

    data_quality = []
    if elapsed == 0:
        data_quality.append("period_not_started")
    if cur_total == 0:
        data_quality.append("no_expenses_in_period")
    pending = sum(1 for t in inp.transactions if t.status == "pending_review"
                  and start <= local_date(t.occurred_at, tz) <= effective_end)

    return {
        "currency": inp.currency,
        "period": {"from": start.isoformat(), "to": inp.date_to.isoformat(),
                   "effective_to": effective_end.isoformat(), "is_partial": is_partial, "days_counted": elapsed},
        "totals": {"income": cur_tot["income"], "expenses": cur_total, "refunds": cur_tot["refunds"],
                   "net": cur_tot["income"] - cur_total},
        "series": {
            "daily": daily_series,
            "weekly": [{"week_start": k.isoformat(), "amount": v} for k, v in sorted(weekly.items())],
            "monthly": [{"month": k, "amount": v} for k, v in sorted(monthly.items())],
        },
        "top_categories": top_categories,
        "high_spend_days": high_days,
        "comparison": {
            "previous_from": prev_start.isoformat(), "previous_to": prev_end.isoformat(),
            "basis": "same_elapsed_days" if is_partial else "full_equal_period",
            "current": cur_total, "previous": prev_total,
            "change": cur_total - prev_total,
            "change_pct": pct(cur_total - prev_total, prev_total),  # null إذا كانت السابقة صفرًا
            "biggest_changes": changes[:5],
        },
        "pending_review_count": pending,
        "data_quality": data_quality,
        "calculation_version": CALCULATION_VERSION,
    }


def monthly_summary(inp: ReportInput) -> dict:
    """ملخص شهري مبني فقط على الأرقام المحسوبة (لا نصوص مولدة بالذكاء الاصطناعي)."""
    r = build_report(inp)
    lines: list[str] = []
    top = r["top_categories"][0] if r["top_categories"] else None
    if top:
        lines.append(f"أكثر فئة إنفاقًا: {top['name']} ({top['share_pct']}% من المصروفات)")
    cmp_ = r["comparison"]
    if cmp_["change_pct"] is not None:
        direction = "زيادة" if cmp_["change"] > 0 else "انخفاض"
        lines.append(f"{direction} الإنفاق {abs(cmp_['change_pct'])}% عن الفترة السابقة")
    elif cmp_["previous"] == 0 and cmp_["current"] > 0:
        lines.append("لا توجد مصروفات مسجلة في الفترة السابقة للمقارنة")
    if cmp_["biggest_changes"]:
        b = cmp_["biggest_changes"][0]
        if b["change"] != 0:
            lines.append(f"أكبر تغير كان في فئة {b['name']}")
    if r["pending_review_count"]:
        lines.append(f"يوجد {r['pending_review_count']} معاملة بانتظار المراجعة وغير محتسبة")
    return {"report": r, "summary_lines": lines, "calculation_version": CALCULATION_VERSION}

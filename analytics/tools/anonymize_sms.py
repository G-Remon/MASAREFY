"""أداة تجميع بيانات حقيقية منقحة من رسائل أعضاء الفريق (بموافقتهم).

الخطوات:
1. كل عضو يصدّر رسائله من موبايله بتطبيق "SMS Backup & Restore" (ملف XML) أو CSV فيه الأعمدة address,date,body.
2. يشغّل الأداة على جهازه هو:
       python tools/anonymize_sms.py my_sms.xml -o my_labeled.csv
3. الأداة:
   - تحتفظ بالرسائل المالية فقط، وتستبعد أكواد OTP والرسائل الشخصية.
   - تمسح أرقام الكروت والحسابات والتليفونات والأسماء والرصيد المتاح والمراجع.
   - تطلع اسم التاجر والمبلغ واتجاه العملية.
4. العضو يراجع الملف بعينه، ويملا عمود category، وبعدين بس يبعته للفريق.
5. الملفات تتجمع في data/real_labeled.csv، ونعيد التدريب: python -m app.classifier.model

الرسالة الأصلية لا تخرج من جهاز صاحبها. الملف الناتج فيه نص منقح فقط.
"""
from __future__ import annotations

import argparse
import csv
import hashlib
import re
import sys
import xml.etree.ElementTree as ET
from datetime import datetime, timezone
from pathlib import Path

CATEGORIES = ["food", "groceries", "transport", "bills", "subscriptions", "health", "shopping",
              "entertainment", "education", "rent", "other"]

OTP_RE = re.compile(r"(otp|one[- ]time|verification|كود|رمز التحقق|رمز التفعيل|كلمة (ال)?سر|password|passcode|pin\b)", re.I)
MONEY_RE = re.compile(r"(EGP|LE|L\.E|جنيه|ج\.م|جم)\s*([\d,]+(?:\.\d{1,2})?)|([\d,]+(?:\.\d{1,2})?)\s*(EGP|LE|L\.E|جنيه|ج\.م|جم)", re.I)
FIN_HINT_RE = re.compile(r"(purchase|pos|debited|credited|payment|paid|withdraw|transfer|refund|card|"
                         r"خصم|شراء|سحب|استلام|وارد|received|ايداع|إيداع|تحويل|دفع|استرداد|كارت|بطاقة|حساب|مبلغ)", re.I)
CREDIT_RE = re.compile(r"(credited|deposit|received|refund|reversal|ايداع|إيداع|اضافة|إضافة|استلام|استرداد|تحويل وارد)", re.I)
BALANCE_RE = re.compile(r"((available|avail\.?|current)?\s*(balance|bal\.?)|الرصيد( المتاح)?|رصيدك)[^\d]{0,20}[\d,]+(\.\d+)?", re.I)
NAME_RE = re.compile(r"((dear|mr\.?|mrs\.?|ms\.?)\s+[A-Za-z]+|(عزيزي|عزيزتي|السيد|السيدة|الاستاذ|أستاذ)\s+[؀-ۿ]+)", re.I)
LONG_NUM_RE = re.compile(r"[*xX#]*\d[\d\s*xX-]{2,}\d")  # كروت/حسابات/تليفونات/مراجع
URL_RE = re.compile(r"https?://\S+|www\.\S+")
_STOP = r"(?=\s+(?:on|at|بتاريخ|يوم|في)\b|\s+(?:on|بتاريخ|يوم|في)\s|[.,،]|\s+\d|\s*\[|$)"
# حروف الجر الأقوى أولاً: "لدى كارفور" أوضح من "من حسابك"
MERCHANT_RES = [re.compile(r"(?:\bat\b|لدى|لدي|عند|لصالح|\bto\b)\s+(.{2,40}?)" + _STOP, re.I),
                re.compile(r"(?:\bfrom\b|\bin\b|من|إلى|الى)\s+(.{2,40}?)" + _STOP, re.I)]
_NOT_MERCHANT = re.compile(r"(حساب|كارت|بطاقة|account|card|رصيد|جنيه|EGP|\[)", re.I)


def mask(body: str) -> str:
    t = URL_RE.sub("[URL]", body)
    t = BALANCE_RE.sub("[BALANCE]", t)
    t = NAME_RE.sub(lambda m: m.group(0).split()[0] + " [NAME]", t)
    # نحمي المبلغ قبل مسح الأرقام الطويلة
    amounts = []
    t = MONEY_RE.sub(lambda m: (amounts.append(m.group(0)) or f"[[AMT{len(amounts) - 1}]]"), t)
    t = LONG_NUM_RE.sub("[NUM]", t)
    for i, a in enumerate(amounts):
        t = t.replace(f"[[AMT{i}]]", a)
    return re.sub(r"\s+", " ", t).strip()


def parse_amount(body: str) -> float | None:
    m = MONEY_RE.search(body)
    if not m:
        return None
    raw = (m.group(2) or m.group(3) or "").replace(",", "")
    try:
        return float(raw)
    except ValueError:
        return None


def extract_merchant(masked: str) -> str:
    for rx in MERCHANT_RES:
        for m in rx.finditer(masked):
            cand = m.group(1).strip(" -:*")
            if cand and not _NOT_MERCHANT.search(cand):
                return cand
    return ""


def is_financial(body: str) -> bool:
    if OTP_RE.search(body):
        return False
    return bool(MONEY_RE.search(body)) and bool(FIN_HINT_RE.search(body))


def read_messages(path: Path):
    if path.suffix.lower() == ".xml":
        for el in ET.parse(path).getroot().iter("sms"):
            if el.get("type", "1") != "1":  # الرسائل الواردة فقط
                continue
            yield el.get("address", ""), el.get("date", ""), el.get("body", "")
    else:
        with open(path, encoding="utf-8") as f:
            for r in csv.DictReader(f):
                yield r.get("address", ""), r.get("date", ""), r.get("body", "")


def to_day(date_raw: str) -> str:
    try:
        ms = int(date_raw)
        return datetime.fromtimestamp(ms / 1000, tz=timezone.utc).strftime("%Y-%m")  # الشهر فقط، مش اليوم والساعة
    except (ValueError, OSError):
        return (date_raw or "")[:7]


def sender_label(address: str) -> str:
    """أسماء الجهات (CIB, NBE, VF-Cash) تفضل؛ أي رقم تليفون يتمسح."""
    return "[PHONE]" if re.search(r"\d{5,}", address or "") else (address or "").strip()[:20]


def run(inp: Path, out: Path, test_share: float = 0.25) -> dict:
    kept, skipped_otp, skipped_other = [], 0, 0
    for address, date_raw, body in read_messages(inp):
        if OTP_RE.search(body or ""):
            skipped_otp += 1
            continue
        if not body or not is_financial(body):
            skipped_other += 1
            continue
        masked = mask(body)
        merchant = extract_merchant(masked)
        kept.append({
            "text": merchant or masked[:80],
            "category": "",
            "merchant": merchant,
            "direction": "credit" if CREDIT_RE.search(body) else "debit",
            "amount": parse_amount(body),
            "sender": sender_label(address),
            "month": to_day(date_raw),
            "masked_body": masked,
        })
    for r in kept:  # التقسيم ثابت حسب التاجر: نفس التاجر دايمًا في نفس المجموعة
        h = int(hashlib.sha1((r["merchant"] or r["text"]).lower().encode()).hexdigest(), 16)
        r["split"] = "test" if (h % 100) < test_share * 100 else "train"
    with open(out, "w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=["text", "category", "merchant", "direction", "amount", "sender", "month", "split", "masked_body"])
        w.writeheader()
        w.writerows(kept)
    return {"kept": len(kept), "skipped_otp": skipped_otp, "skipped_non_financial": skipped_other}


if __name__ == "__main__":
    ap = argparse.ArgumentParser(description="Anonymize exported SMS into a labeling CSV")
    ap.add_argument("input", type=Path)
    ap.add_argument("-o", "--output", type=Path, default=Path("labeled_sms.csv"))
    a = ap.parse_args()
    stats = run(a.input, a.output)
    print(stats)
    print(f"راجع {a.output} بعينك، وامسح أي سطر فيه بيانات شخصية لسه باينة، واملا عمود category من القائمة:")
    print(", ".join(CATEGORIES))
    sys.exit(0)

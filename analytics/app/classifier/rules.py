"""خط الأساس: تصنيف بالقواعد وأسماء التجار المعروفة.

المفتاح = رمز الفئة الثابت (code) المستخدم في الفئات الافتراضية.
الكلمات تُطابق بعد التطبيع (حروف صغيرة، توحيد الألف والياء والتاء المربوطة).
"""
from __future__ import annotations

import re

RULES: dict[str, list[str]] = {
    "food": ["talabat", "طلبات", "mcdonald", "ماكدونالدز", "kfc", "كنتاكي", "pizza", "بيتزا", "elmenus",
             "مطعم", "restaurant", "cafe", "كافيه", "starbucks", "costa", "buffalo burger", "cook door",
             "كوك دور", "مؤمن", "momen", "breadfast", "بريدفاست", "حلواني", "el abd", "العبد"],
    "groceries": ["carrefour", "كارفور", "hyper one", "هايبر وان", "spinneys", "سبينيز", "kazyon", "كازيون",
                  "metro market", "مترو ماركت", "seoudi", "سعودي", "اولاد رجب", "awlad ragab", "سوبر ماركت",
                  "supermarket", "خير زمان", "kheir zaman", "rabbit", "gourmet", "جورميه", "fathalla", "فتح الله"],
    "transport": ["uber", "اوبر", "careem", "كريم", "swvl", "سويفل", "indrive", "اندرايف", "didi", "ديدي",
                  "بنزين", "fuel", "petrol", "wataniya", "وطنية", "total energies", "توتال", "chillout",
                  "مترو الانفاق", "cairo metro", "parking", "جراج", "موقف"],
    "bills": ["كهرباء", "electricity", "مياه", "water company", "غاز", "natural gas", "town gas", "تاون جاس",
              "petrotrade", "بتروتريد", "fawry bill", "we internet", "te data", "تي داتا", "vodafone cash bill",
              "فاتورة", "bill payment", "orange bill", "etisalat bill", "اتصالات", "شحن رصيد", "recharge"],
    "subscriptions": ["netflix", "نتفليكس", "spotify", "سبوتيفاي", "shahid", "شاهد", "watch it", "واتش ات",
                      "anghami", "انغامي", "youtube premium", "apple.com", "icloud", "google one", "osn",
                      "chatgpt", "openai", "claude.ai", "anthropic", "adobe", "microsoft 365", "اشتراك"],
    "health": ["صيدلية", "pharmacy", "seif", "سيف", "el ezaby", "العزبي", "roshdy", "رشدي", "معمل",
               "alborg", "البرج", "al mokhtabar", "المختبر", "مستشفى", "hospital", "clinic", "عيادة", "vezeeta", "فيزيتا"],
    "shopping": ["amazon", "امازون", "noon", "نون", "jumia", "جوميا", "zara", "h&m", "lc waikiki",
                 "ال سي وايكيكي", "defacto", "ديفاكتو", "ikea", "ايكيا", "b.tech", "بي تك", "raya", "راية",
                 "2b", "tradeline", "shein", "شي ان", "city stars", "mall", "مول"],
    "entertainment": ["cinema", "سينما", "vox", "فوكس", "playstation", "steam", "ticketsmarche",
                      "تذكرتي", "tazkarti", "nadi", "نادي", "gym", "جيم", "bowling", "ملاهي"],
    "education": ["udemy", "coursera", "جامعة", "university", "مصروفات دراسية", "tuition", "كورس",
                  "course", "مكتبة", "bookstore", "diwan", "ديوان", "سنتر", "درس"],
    "rent": ["ايجار", "rent", "سكن", "landlord"],
}


def normalize(text: str) -> str:
    t = (text or "").lower()
    t = re.sub(r"[إأآا]", "ا", t)
    t = t.replace("ى", "ي").replace("ة", "ه").replace("ـ", "")
    t = re.sub(r"[ً-ْ]", "", t)  # التشكيل
    t = re.sub(r"\d{4,}", " ", t)  # إزالة الأرقام الطويلة (مراجع/حسابات)
    t = re.sub(r"\s+", " ", t)
    return t.strip()


_NORMALIZED = {code: [normalize(k) for k in kws] for code, kws in RULES.items()}


def match_rule(text: str) -> tuple[str, str] | None:
    """يعيد (رمز الفئة، الكلمة المطابقة) أو None. الأطول مطابقة يفوز لتقليل الالتباس."""
    t = f" {normalize(text)} "
    best: tuple[str, str] | None = None
    for code, kws in _NORMALIZED.items():
        for k in kws:
            # الكلمات القصيرة (<=3) لازم تكون كلمة مستقلة
            hit = (f" {k} " in t) if len(k) <= 3 else (k in t)
            if hit and (best is None or len(k) > len(best[1])):
                best = (code, k)
    return best

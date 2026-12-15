"""مولد بيانات تدريب اصطناعية واقعية لأوصاف المعاملات.

مهم: دي بيانات اصطناعية. بتحسن النموذج كبداية، لكن التقييم النهائي في المناقشة
لازم يكون على عينات حقيقية منقحة (شوف tools/anonymize_sms.py).

التقسيم بين التدريب والاختبار على مستوى **اسم التاجر**: التجار اللي في الاختبار
ما ظهروش في التدريب خالص، علشان الرقم يقيس التعميم مش الحفظ.
"""
from __future__ import annotations

import csv
import random
from pathlib import Path

SEED = 7
OUT = Path(__file__).parent / "synthetic_transactions.csv"

# أسماء تجار وأنماط عامة لكل فئة (عربي + إنجليزي). الأسماء العامة مقصودة: النموذج لازم يتعلم الكلمات الدالة.
MERCHANTS: dict[str, list[str]] = {
    "food": ["Talabat", "Elmenus", "McDonalds", "KFC", "Hardees", "Burger King", "Pizza Hut", "Dominos", "Papa Johns",
             "Buffalo Burger", "Cook Door", "Mo'men", "Gad", "Abou Tarek", "Zooba", "Koshary El Tahrir", "Starbucks",
             "Costa Coffee", "Cilantro", "Beano's", "TBS", "Cinnabon", "Krispy Kreme", "El Abd", "La Poire",
             "Wahmy", "Shawarma Reem", "Felfela", "Sobhy Kaber", "Bazooka", "Chicken Fila", "Andrea", "Lord's Cafe",
             "مطعم الشبراوي", "مطعم جاد", "كشري ابو طارق", "حلواني العبد", "مطعم زوبا", "كافيه اونلاين", "فطاطري الحسين",
             "مشويات الرفاعي", "مطعم السلطان", "بيتزا كينج", "كافتيريا الجامعة", "شاورما ريم"],
    "groceries": ["Carrefour", "Hyper One", "Spinneys", "Kazyon", "Metro Market", "Seoudi", "Awlad Ragab", "Kheir Zaman",
                  "Gourmet Egypt", "Fathalla", "Oscar Grand Stores", "Ragab Sons", "BIM Market", "Lulu Hypermarket",
                  "Rabbit", "Breadfast", "Instashop", "Zahran Market", "Mahmoud El Far", "Alfa Market", "Panda",
                  "كارفور", "هايبر وان", "كازيون", "سعودي ماركت", "اولاد رجب", "خير زمان", "فتح الله ماركت",
                  "سوبر ماركت النور", "بقالة الحمد", "ماركت الخير", "محمود الفار", "زهران ماركت", "خضري السوق", "جزار الامانة"],
    "transport": ["Uber", "Careem", "Swvl", "InDrive", "Didi", "Halan", "Wataniya Petroleum", "TotalEnergies",
                  "Chillout", "Mobil", "Emarat Misr", "Misr Petroleum", "Cairo Metro", "Go Bus", "Blue Bus",
                  "Egypt Air", "ENR Tickets", "Parking Mall of Egypt", "Valeo Parking",
                  "اوبر", "كريم", "سويفل", "محطة وطنية", "بنزين موبيل", "مترو الانفاق", "جو باص", "سكة حديد مصر",
                  "جراج وسط البلد", "موقف سيارات", "غسيل عربيات", "زيت وفلتر العربية", "ميكانيكي"],
    "bills": ["North Cairo Electricity", "South Cairo Electricity", "Alex Electricity", "Cairo Water Company",
              "Town Gas", "Petrotrade", "WE Internet", "TE Data", "Vodafone Bill", "Orange Bill", "Etisalat Bill",
              "Fawry Bills", "Khales", "Aman Bills", "Masary",
              "فاتورة كهرباء", "شركة الكهرباء", "فاتورة مياه", "شركة المياه", "فاتورة غاز", "تاون جاس", "بتروتريد",
              "فاتورة النت", "وي انترنت", "فاتورة تليفون", "شحن رصيد فودافون", "شحن كارت اورانج", "فوري مدفوعات", "خالص"],
    "subscriptions": ["Netflix", "Spotify", "Shahid", "Anghami", "OSN Plus", "Watch It", "YouTube Premium",
                      "Apple.com Bill", "iCloud", "Google One", "Google Play", "ChatGPT Plus", "Claude Pro", "Adobe",
                      "Microsoft 365", "Canva Pro", "Duolingo", "LinkedIn Premium", "Disney Plus", "Amazon Prime",
                      "نتفليكس", "شاهد", "انغامي", "اشتراك سبوتيفاي", "اشتراك يوتيوب", "اشتراك شهري", "تجديد اشتراك"],
    "health": ["El Ezaby Pharmacy", "Seif Pharmacy", "Roshdy Pharmacy", "Misr Pharmacies", "19011 Pharmacy",
               "Alborg Lab", "Al Mokhtabar", "Cairo Scan", "Vezeeta", "Cleopatra Hospital", "Dar El Fouad",
               "As-Salam Hospital", "Andalusia Hospital", "Dental Clinic", "Magrabi Eye",
               "صيدلية العزبي", "صيدلية سيف", "صيدلية رشدي", "صيدلية مصر", "صيدلية الشفاء", "معمل البرج", "معمل المختبر",
               "عيادة اسنان", "كشف دكتور", "مستشفى السلام", "اشعة كايرو سكان", "نظارات المغربي", "علاج طبيعي"],
    "shopping": ["Amazon.eg", "Noon", "Jumia", "Shein", "Zara", "H&M", "LC Waikiki", "Defacto", "Max Fashion",
                 "Splash", "Centrepoint", "IKEA", "Homzmart", "B.Tech", "Raya Shop", "2B", "Tradeline", "Dream 2000",
                 "Sport Gallery", "Decathlon", "Adidas", "Nike", "Concrete", "Town Team", "Cottonil", "Oriflame",
                 "امازون", "نون", "جوميا", "محل ملابس", "محل احذية", "اكسسوارات موبايل", "محل هدايا", "مكتبة ادوات منزلية",
                 "بي تك", "راية شوب", "ديفاكتو", "ال سي وايكيكي", "تاون تيم"],
    "entertainment": ["VOX Cinemas", "Galaxy Cinema", "Cinema Point 90", "Renaissance Cinema", "PlayStation Store",
                      "Steam", "Xbox", "Tazkarti", "Ticketsmarche", "Gold's Gym", "Smart Gym", "Dream Park",
                      "Magic Planet", "Bowling Center", "Escape Room", "Sakia El Sawy", "Cairo Jazz Club", "Kidzania",
                      "سينما جالاكسي", "سينما فوكس", "تذكرتي", "تذاكر ماتش", "اشتراك جيم", "نادي الصيد", "ملاهي دريم بارك",
                      "بولينج", "حفلة ساقية الصاوي", "رحلة الساحل", "خروجة مع الاصحاب", "بلايستيشن كافيه"],
    "education": ["Udemy", "Coursera", "edX", "British Council", "AUC Tuition", "GUC Fees", "Cairo University Fees",
                  "Ain Shams University", "Diwan Bookstore", "Alef Bookstores", "Shorouk Bookstore", "ITI", "Sprints",
                  "Almentor", "Nafham", "Berlitz",
                  "مصروفات جامعة", "مصروفات الكلية", "كورس انجليزي", "كورس برمجة", "سنتر دروس", "درس خصوصي", "مكتبة ديوان",
                  "مكتبة الشروق", "كتب جامعية", "مذكرات وتصوير", "ادوات مكتبية", "رسوم امتحان"],
    "rent": ["Rent Payment", "Monthly Rent", "Landlord", "Apartment Rent", "Student Housing",
             "ايجار الشقة", "دفع الايجار", "ايجار سكن الطلبة", "تحويل للمالك", "مقدم ايجار", "ايجار شهري", "ايجار المحل"],
}

CITIES = ["CAIRO", "GIZA", "NASR CITY", "MAADI", "HELIOPOLIS", "ZAYED", "OCTOBER", "NEW CAIRO", "ALEX", "MANSOURA",
          "TANTA", "DOKKI", "MOHANDESSIN", "SHOUBRA", "EG", "EGY", "القاهرة", "الجيزة", "مدينة نصر", "المعادي"]

TEMPLATES_EN = ["POS PURCHASE {m} {c}", "Purchase at {m}", "{m} {c}", "{M}", "{M}*{n}", "ECOM {m}.COM",
                "Card payment {m}", "{m} - {c} - EG", "PAYMENT TO {M}", "{M} {n} {c}", "POS {M}", "{m} online order"]
TEMPLATES_AR = ["{m}", "دفع لدى {m}", "شراء من {m}", "عملية شراء {m}", "خصم لصالح {m}", "{m} {c}",
                "مدفوعات {m}", "دفع بالكارت {m}", "{m} فرع {c}"]


def typo(s: str, rng: random.Random) -> str:
    if len(s) < 6 or rng.random() > 0.15:
        return s
    i = rng.randrange(1, len(s) - 1)
    return s[:i] + s[i + 1:]  # حرف ناقص


def render(m: str, rng: random.Random) -> str:
    is_ar = any("؀" <= ch <= "ۿ" for ch in m)
    tpl = rng.choice(TEMPLATES_AR if is_ar else TEMPLATES_EN)
    m2 = typo(m, rng)
    return tpl.format(m=m2, M=m2.upper(), c=rng.choice(CITIES), n=rng.randint(1000, 99999999))


def build(per_merchant: int = 12, test_share: float = 0.25):
    rng = random.Random(SEED)
    rows = []
    for cat, merchants in MERCHANTS.items():
        ms = merchants[:]
        rng.shuffle(ms)
        n_test = max(2, round(len(ms) * test_share))
        for i, m in enumerate(ms):
            split = "test" if i < n_test else "train"
            for _ in range(per_merchant):
                rows.append({"text": render(m, rng), "category": cat, "merchant": m, "split": split})
    rng.shuffle(rows)
    with open(OUT, "w", encoding="utf-8", newline="") as f:
        w = csv.DictWriter(f, fieldnames=["text", "category", "merchant", "split"])
        w.writeheader()
        w.writerows(rows)
    return rows


if __name__ == "__main__":
    rows = build()
    print(len(rows), "rows,", sum(r["split"] == "test" for r in rows), "test rows ->", OUT)

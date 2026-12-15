from pathlib import Path

from tools.anonymize_sms import extract_merchant, is_financial, mask, run

SAMPLES = [
    ("CIB", "1765800000000", "Dear Ahmed, your card ending 4521 was used for EGP 350.00 at TALABAT EGYPT on 15/12. Available balance EGP 12,345.67"),
    ("NBE", "1765800000000", "تم خصم مبلغ 1,200 جنيه من حسابك رقم 1234567890 لدى كارفور المعادي بتاريخ 15/12 الرصيد المتاح 5,000 جنيه"),
    ("CIB", "1765800000000", "Your OTP for EGP 350 purchase is 482913. Do not share it."),
    ("01012345678", "1765800000000", "هتيجي امتى؟"),
    ("VF-Cash", "1765800000000", "تم استلام 500 جنيه من 01098765432 رصيدك 900 جنيه"),
]


def test_otp_and_personal_messages_dropped():
    assert not is_financial(SAMPLES[2][2])
    assert not is_financial(SAMPLES[3][2])
    assert is_financial(SAMPLES[0][2])


def test_masking_removes_identifiers_but_keeps_amount():
    m = mask(SAMPLES[0][2])
    assert "4521" not in m and "Ahmed" not in m and "12,345" not in m
    assert "EGP 350.00" in m
    m2 = mask(SAMPLES[1][2])
    assert "1234567890" not in m2 and "5,000" not in m2 and "1,200 جنيه" in m2


def test_merchant_extraction():
    assert extract_merchant(mask(SAMPLES[0][2])) == "TALABAT EGYPT"
    assert extract_merchant(mask(SAMPLES[1][2])) == "كارفور المعادي"


def test_run_end_to_end(tmp_path: Path):
    src = tmp_path / "sms.csv"
    import csv
    with open(src, "w", encoding="utf-8", newline="") as f:
        w = csv.writer(f)
        w.writerow(["address", "date", "body"])
        w.writerows(SAMPLES)
    out = tmp_path / "out.csv"
    stats = run(src, out)
    assert stats == {"kept": 3, "skipped_otp": 1, "skipped_non_financial": 1}
    text = out.read_text(encoding="utf-8-sig")
    for secret in ["4521", "Ahmed", "1234567890", "01098765432", "01012345678", "482913"]:
        assert secret not in text

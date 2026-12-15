from fastapi.testclient import TestClient

from app.main import INTERNAL_TOKEN, app

client = TestClient(app)
H = {"X-Internal-Token": INTERNAL_TOKEN}


def test_requires_token():
    assert client.post("/v1/cycle", json={}).status_code == 401


def test_cycle_contract():
    body = {"as_of": "2026-12-10", "period_start": "2026-12-01", "next_income_date": "2026-12-30",
            "savings_allocation": 200000,
            "transactions": [{"id": "i", "type": "income", "amount": 1500000, "occurred_at": "2026-12-01T09:00:00+02:00"},
                             {"id": "e", "type": "expense", "amount": 500000, "occurred_at": "2026-12-02T09:00:00+02:00"}],
            "unpaid_obligations": [{"occurrence_id": "o", "name": "rent", "due_date": "2026-12-20", "amount": 300000}]}
    r = client.post("/v1/cycle", json=body, headers=H).json()
    assert r["currency"] == "EGP"
    assert r["available_to_spend"] == 500000 and r["daily_available"] == 25000
    assert r["calculation_version"] == "1.0"


def test_classify_rule_and_unknown():
    r = client.post("/v1/classify", headers=H, json={"items": [
        {"id": "1", "text": "POS TALABAT EGYPT 1234567"}, {"id": "2", "text": "xx"}]}).json()["results"]
    assert r[0]["category_code"] == "food" and r[0]["source"] == "rule"
    assert r[1]["needs_review"] is True and r[1]["category_code"] is None


def test_bad_installment_returns_422():
    body = {"cycle": {"as_of": "2026-12-10", "period_start": "2026-12-01"},
            "purchase": {"mode": "installment", "price": 100}}
    assert client.post("/v1/scenarios/purchase", json=body, headers=H).status_code == 422

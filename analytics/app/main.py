"""خدمة Python الداخلية (FastAPI) — يستدعيها الباك إند فقط.

الحماية: كل طلب يجب أن يحمل الترويسة X-Internal-Token المطابقة لمتغير البيئة INTERNAL_TOKEN.
"""
from __future__ import annotations

import os

from fastapi import Depends, FastAPI, Header, HTTPException
from pydantic import BaseModel

from .classifier.model import MODEL_VERSION, Classifier
from .finance.cycle import analyze_cycle
from .finance.reports import build_report, monthly_summary
from .finance.scenarios import goal_progress, purchase_scenario
from .schemas import CALCULATION_VERSION, CycleInput, GoalInput, PurchaseInput, ReportInput

INTERNAL_TOKEN = os.environ.get("INTERNAL_TOKEN", "dev-internal-token")

app = FastAPI(title="Expense Analytics Service", version=CALCULATION_VERSION)
_classifier = Classifier.load()


def require_token(x_internal_token: str | None = Header(default=None)):
    if x_internal_token != INTERNAL_TOKEN:
        raise HTTPException(status_code=401, detail="invalid internal token")


@app.get("/health")
def health():
    return {"status": "ok", "calculation_version": CALCULATION_VERSION,
            "model_version": MODEL_VERSION, "model_loaded": _classifier.pipe is not None}


@app.post("/v1/cycle", dependencies=[Depends(require_token)])
def cycle(inp: CycleInput):
    return analyze_cycle(inp)


@app.post("/v1/scenarios/purchase", dependencies=[Depends(require_token)])
def purchase(inp: PurchaseInput):
    res = purchase_scenario(inp)
    if "errors" in res:
        raise HTTPException(status_code=422, detail=res["errors"])
    return res


@app.post("/v1/goals/progress", dependencies=[Depends(require_token)])
def goal(inp: GoalInput):
    return goal_progress(inp)


@app.post("/v1/reports", dependencies=[Depends(require_token)])
def report(inp: ReportInput):
    return build_report(inp)


@app.post("/v1/reports/monthly-summary", dependencies=[Depends(require_token)])
def summary(inp: ReportInput):
    return monthly_summary(inp)


class ClassifyItem(BaseModel):
    id: str
    text: str


class ClassifyRequest(BaseModel):
    items: list[ClassifyItem]


@app.post("/v1/classify", dependencies=[Depends(require_token)])
def classify(req: ClassifyRequest):
    return {"results": [{"id": it.id, **_classifier.predict(it.text)} for it in req.items]}

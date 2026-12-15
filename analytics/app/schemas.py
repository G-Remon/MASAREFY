"""عقد البيانات بين الباك إند وخدمة Python.

قواعد عامة:
- كل المبالغ أعداد صحيحة بالقروش (1 جنيه = 100 قرش). قاعدة التقريب: تقريب لأسفل (floor) للقسمة.
- التواريخ بصيغة ISO. occurred_at يحمل المنطقة الزمنية، ويُحوَّل لتاريخ محلي حسب timezone.
- القيمة null تعني "غير متاحة" وليست صفرًا.
- لا تستقبل الوحدة كلمة مرور أو نص رسالة أو رقم حساب.
"""
from __future__ import annotations

from datetime import date, datetime
from typing import Literal, Optional

from pydantic import BaseModel, Field

CALCULATION_VERSION = "1.0"

TxType = Literal["expense", "income", "transfer_out", "transfer_in", "refund"]


class Tx(BaseModel):
    id: str
    type: TxType
    amount: int = Field(gt=0)
    occurred_at: datetime
    status: Literal["confirmed", "pending_review"] = "confirmed"
    category_id: Optional[str] = None
    category_name: Optional[str] = None
    refund_of: Optional[str] = None
    is_obligation_payment: bool = False


class UnpaidOccurrence(BaseModel):
    occurrence_id: str
    name: str
    due_date: date
    amount: int = Field(gt=0)


class CategoryLimit(BaseModel):
    category_id: str
    name: str
    amount_limit: int = Field(gt=0)


class CycleInput(BaseModel):
    as_of: date
    timezone: str = "Africa/Cairo"
    currency: str = "EGP"
    period_start: date
    next_income_date: Optional[date] = None
    opening_allocation: int = Field(default=0, ge=0)
    savings_allocation: int = Field(default=0, ge=0)
    transactions: list[Tx] = []
    unpaid_obligations: list[UnpaidOccurrence] = []
    category_limits: list[CategoryLimit] = []
    budget_warn_pct: int = Field(default=80, ge=1, le=100)


class PurchaseScenario(BaseModel):
    mode: Literal["cash", "installment"]
    price: int = Field(gt=0)
    down_payment: int = Field(default=0, ge=0)
    installment_amount: int = Field(default=0, ge=0)
    installments_count: int = Field(default=0, ge=0)
    first_due_date: Optional[date] = None
    frequency: Literal["monthly", "weekly"] = "monthly"
    fees: int = Field(default=0, ge=0)


class PurchaseInput(BaseModel):
    cycle: CycleInput
    purchase: PurchaseScenario


class GoalInput(BaseModel):
    as_of: date
    target_amount: int = Field(gt=0)
    target_date: date
    created_on: date
    saved: int = Field(default=0)  # المبلغ المدخر الأولي + المساهمات المؤكدة
    pay_day: Optional[int] = Field(default=None, ge=1, le=31)
    current_per_cycle: int = Field(default=0, ge=0)  # ما يخصصه حاليًا كل دورة
    extra_per_cycle: int = Field(default=0, ge=0)    # سيناريو: وفر إضافي من خفض فئة


class ReportInput(BaseModel):
    as_of: date
    timezone: str = "Africa/Cairo"
    currency: str = "EGP"
    date_from: date
    date_to: date
    transactions: list[Tx] = []  # يجب أن تغطي الفترة الحالية والسابقة المساوية لها

"""مصنّف الفئات: قواعد أولاً، ثم نموذج TF-IDF + Naive Bayes.

- إذا طابقت قاعدة: الفئة بثقة 0.95 ومصدر "rule".
- غير ذلك: النموذج. إذا كانت الثقة أقل من REVIEW_THRESHOLD تبقى المعاملة للمراجعة دون فئة مؤكدة.
- إذا كان النص فارغًا أو قصيرًا جدًا: needs_review مباشرة.
"""
from __future__ import annotations

import csv
import json
from dataclasses import dataclass
from pathlib import Path

import joblib
import numpy as np
from sklearn.feature_extraction.text import TfidfVectorizer
from sklearn.metrics import classification_report, f1_score
from sklearn.model_selection import train_test_split
from sklearn.naive_bayes import ComplementNB
from sklearn.pipeline import Pipeline

from .rules import match_rule, normalize

ROOT = Path(__file__).resolve().parents[2]
DATA_PATH = ROOT / "data" / "seed_transactions.csv"
MODEL_PATH = ROOT / "models" / "category_model.joblib"
REPORT_PATH = ROOT / "models" / "evaluation_report.json"
MODEL_VERSION = "nb-tfidf-1.0"
REVIEW_THRESHOLD = 0.55


def load_data(path: Path = DATA_PATH) -> tuple[list[str], list[str]]:
    with open(path, encoding="utf-8") as f:
        rows = list(csv.DictReader(f))
    return [normalize(r["text"]) for r in rows], [r["category"] for r in rows]


def make_pipeline() -> Pipeline:
    # n-grams على مستوى الحروف تناسب العربية والإنجليزية والأخطاء الإملائية في أسماء التجار
    return Pipeline([
        ("tfidf", TfidfVectorizer(analyzer="char_wb", ngram_range=(2, 4), min_df=1, sublinear_tf=True)),
        ("nb", ComplementNB(alpha=0.3)),
    ])


def _review_rate_and_f1(texts, y_true, pipe) -> tuple[float, float, float]:
    """يحسب Macro F1 للنظام الكامل (قواعد + نموذج) ونسبة الإحالة للمراجعة."""
    preds, reviewed = [], 0
    for t in texts:
        r = predict_with(pipe, t)
        if r["needs_review"]:
            reviewed += 1
            preds.append("__review__")
        else:
            preds.append(r["category_code"])
    answered = [(p, y) for p, y in zip(preds, y_true) if p != "__review__"]
    acc_answered = (sum(p == y for p, y in answered) / len(answered)) if answered else 0.0
    return f1_score(y_true, preds, average="macro", zero_division=0), reviewed / len(texts), acc_answered


def train_and_evaluate(seed: int = 42) -> dict:
    X, y = load_data()
    X_tr, X_te, y_tr, y_te = train_test_split(X, y, test_size=0.3, random_state=seed, stratify=y)
    pipe = make_pipeline().fit(X_tr, y_tr)

    model_only = pipe.predict(X_te)
    rules_only = [(match_rule(t) or ("__review__", ""))[0] for t in X_te]
    f1_sys, review_rate, acc_answered = _review_rate_and_f1(X_te, y_te, pipe)

    report = {
        "model_version": MODEL_VERSION,
        "dataset": {"size": len(X), "train": len(X_tr), "test": len(X_te),
                    "distribution": {c: y.count(c) for c in sorted(set(y))},
                    "note": "بيانات بذرة مصطنعة للتجربة — يجب استبدالها بعينات حقيقية منقحة قبل التقييم النهائي"},
        "baseline_rules_macro_f1": round(f1_score(y_te, rules_only, average="macro", zero_division=0), 3),
        "model_only_macro_f1": round(f1_score(y_te, model_only, average="macro", zero_division=0), 3),
        "system_macro_f1": round(f1_sys, 3),
        "system_review_rate": round(review_rate, 3),
        "system_accuracy_on_answered": round(acc_answered, 3),
        "review_threshold": REVIEW_THRESHOLD,
        "per_class_model_only": classification_report(y_te, model_only, output_dict=True, zero_division=0),
    }
    # النموذج النهائي يُدرَّب على كل البيانات
    final = make_pipeline().fit(X, y)
    MODEL_PATH.parent.mkdir(parents=True, exist_ok=True)
    joblib.dump(final, MODEL_PATH)
    REPORT_PATH.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    return report


def predict_with(pipe: Pipeline | None, text: str) -> dict:
    norm = normalize(text)
    if len(norm) < 3:
        return {"category_code": None, "confidence": None, "source": "none",
                "needs_review": True, "reason": "text_too_short", "model_version": MODEL_VERSION}
    rule = match_rule(norm)
    if rule:
        return {"category_code": rule[0], "confidence": 0.95, "source": "rule",
                "needs_review": False, "reason": f"merchant_keyword:{rule[1]}", "model_version": MODEL_VERSION}
    if pipe is None:
        return {"category_code": None, "confidence": None, "source": "none",
                "needs_review": True, "reason": "model_unavailable", "model_version": MODEL_VERSION}
    proba = pipe.predict_proba([norm])[0]
    i = int(np.argmax(proba))
    conf = float(proba[i])
    code = str(pipe.classes_[i])
    needs = conf < REVIEW_THRESHOLD
    return {"category_code": None if needs else code, "suggested_code": code,
            "confidence": round(conf, 3), "source": "model", "needs_review": needs,
            "reason": "low_confidence" if needs else "model_prediction", "model_version": MODEL_VERSION}


@dataclass
class Classifier:
    pipe: Pipeline | None = None

    @classmethod
    def load(cls) -> "Classifier":
        if MODEL_PATH.exists():
            return cls(joblib.load(MODEL_PATH))
        return cls(None)

    def predict(self, text: str) -> dict:
        return predict_with(self.pipe, text)


if __name__ == "__main__":
    rep = train_and_evaluate()
    print(json.dumps({k: v for k, v in rep.items() if k != "per_class_model_only"}, ensure_ascii=False, indent=2))

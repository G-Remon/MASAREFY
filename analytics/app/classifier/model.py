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
from sklearn.calibration import CalibratedClassifierCV
from sklearn.model_selection import GroupKFold, cross_val_score
from sklearn.svm import LinearSVC
from sklearn.naive_bayes import ComplementNB
from sklearn.pipeline import Pipeline

from .rules import match_rule, normalize

ROOT = Path(__file__).resolve().parents[2]
DATA_PATH = ROOT / "data" / "seed_transactions.csv"
MODEL_PATH = ROOT / "models" / "category_model.joblib"
REPORT_PATH = ROOT / "models" / "evaluation_report.json"
MODEL_VERSION = "tfidf-2.0"
REVIEW_THRESHOLD = 0.55
MIN_SIMILARITY = 0.35  # أقل تشابه (cosine) مع أقرب مثال تدريب؛ أقل منه = نص غريب على النموذج → مراجعة


SYNTH_PATH = ROOT / "data" / "synthetic_transactions.csv"
REAL_PATH = ROOT / "data" / "real_labeled.csv"   # ينتجها فريق العمل بأداة tools/anonymize_sms.py ثم التصنيف اليدوي


def _read(path: Path) -> list[dict]:
    if not path.exists():
        return []
    with open(path, encoding="utf-8") as f:
        return [r for r in csv.DictReader(f) if r.get("text") and r.get("category")]


def load_data(path: Path = DATA_PATH) -> tuple[list[str], list[str]]:
    rows = _read(path)
    return [normalize(r["text"]) for r in rows], [r["category"] for r in rows]


def make_pipeline(kind: str = "nb") -> Pipeline:
    # n-grams على مستوى الحروف تناسب العربية والإنجليزية والأخطاء الإملائية في أسماء التجار
    feats = TfidfVectorizer(analyzer="char_wb", ngram_range=(2, 4), min_df=1, sublinear_tf=True)
    if kind == "svm":
        clf = CalibratedClassifierCV(LinearSVC(C=0.5), cv=3)  # Calibrated علشان نطلع درجة ثقة
    else:
        clf = ComplementNB(alpha=0.3)
    return Pipeline([("tfidf", feats), ("clf", clf)])


def _review_rate_and_f1(texts, y_true, pipe, train_matrix=None) -> tuple[float, float, float]:
    """Macro F1 للنظام الكامل (قواعد + نموذج)، ونسبة الإحالة للمراجعة، والدقة على ما تمت الإجابة عليه."""
    preds, reviewed = [], 0
    for t in texts:
        r = predict_with(pipe, t, train_matrix)
        if r["needs_review"]:
            reviewed += 1
            preds.append("__review__")
        else:
            preds.append(r["category_code"])
    answered = [(p, y) for p, y in zip(preds, y_true) if p != "__review__"]
    acc_answered = (sum(p == y for p, y in answered) / len(answered)) if answered else 0.0
    return f1_score(y_true, preds, average="macro", zero_division=0), reviewed / len(texts), acc_answered


def _evaluate(name, X_te, y_te, pipe, train_matrix=None) -> dict:
    rules_only = [(match_rule(t) or ("__review__", ""))[0] for t in X_te]
    model_only = pipe.predict(X_te)
    f1_sys, review_rate, acc = _review_rate_and_f1(X_te, y_te, pipe, train_matrix)
    return {
        "test_set": name, "size": len(X_te),
        "baseline_rules_macro_f1": round(f1_score(y_te, rules_only, average="macro", zero_division=0), 3),
        "model_only_macro_f1": round(f1_score(y_te, model_only, average="macro", zero_division=0), 3),
        "system_macro_f1": round(f1_sys, 3),
        "system_review_rate": round(review_rate, 3),
        "system_accuracy_on_answered": round(acc, 3),
        "per_class_model_only": classification_report(y_te, model_only, output_dict=True, zero_division=0),
    }


def train_and_evaluate() -> dict:
    seed = _read(DATA_PATH)
    synth = _read(SYNTH_PATH)
    real = _read(REAL_PATH)
    train = seed + [r for r in synth if r.get("split") == "train"] + [r for r in real if r.get("split") != "test"]
    X = [normalize(r["text"]) for r in train]
    y = [r["category"] for r in train]
    groups = [r.get("merchant") or r["text"] for r in train]

    # اختيار النموذج بـ Cross-Validation مجمّع حسب التاجر (بدون لمس مجموعة الاختبار)
    cv = GroupKFold(n_splits=5)
    candidates = {}
    for kind in ("nb", "svm"):
        scores = cross_val_score(make_pipeline(kind), X, y, groups=groups, cv=cv, scoring="f1_macro")
        candidates[kind] = round(float(np.mean(scores)), 3)
    best = max(candidates, key=candidates.get)
    pipe = make_pipeline(best).fit(X, y)
    train_matrix = pipe.named_steps["tfidf"].transform(X)

    evaluations = []
    synth_test = [r for r in synth if r.get("split") == "test"]
    if synth_test:
        evaluations.append(_evaluate("synthetic_unseen_merchants", [normalize(r["text"]) for r in synth_test],
                                     [r["category"] for r in synth_test], pipe, train_matrix))
    real_test = [r for r in real if r.get("split") == "test"]
    if real_test:
        evaluations.append(_evaluate("real_anonymized", [normalize(r["text"]) for r in real_test],
                                     [r["category"] for r in real_test], pipe, train_matrix))

    report = {
        "model_version": MODEL_VERSION,
        "chosen_model": {"nb": "TF-IDF (char 2-4) + ComplementNB", "svm": "TF-IDF (char 2-4) + LinearSVC (calibrated)"}[best],
        "cv_macro_f1_by_model": candidates,
        "review_threshold": REVIEW_THRESHOLD,
        "min_similarity": MIN_SIMILARITY,
        "dataset": {"train_size": len(X), "seed_rows": len(seed), "synthetic_train_rows": len(X) - len(seed) - len(real),
                    "real_rows": len(real), "distribution": {c: y.count(c) for c in sorted(set(y))}},
        "evaluations": evaluations,
        "honesty_note": ("synthetic_unseen_merchants يقيس التعميم على تجار لم يرهم النموذج، لكنه ما زال بيانات مصطنعة. "
                         "الرقم المعتمد للمناقشة هو real_anonymized بعد إضافة بيانات الفريق الحقيقية."),
    }
    MODEL_PATH.parent.mkdir(parents=True, exist_ok=True)
    joblib.dump({"pipe": pipe, "train_matrix": pipe.named_steps["tfidf"].transform(X)}, MODEL_PATH)
    REPORT_PATH.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    return report


def predict_with(pipe: Pipeline | None, text: str, train_matrix=None) -> dict:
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
    similarity = None
    if train_matrix is not None:
        vec = pipe.named_steps["tfidf"].transform([norm])
        similarity = float((train_matrix @ vec.T).max()) if vec.nnz else 0.0
    proba = pipe.predict_proba([norm])[0]
    i = int(np.argmax(proba))
    conf = float(proba[i])
    code = str(pipe.classes_[i])
    unfamiliar = similarity is not None and similarity < MIN_SIMILARITY
    needs = conf < REVIEW_THRESHOLD or unfamiliar
    reason = "unfamiliar_text" if unfamiliar else ("low_confidence" if needs else "model_prediction")
    return {"category_code": None if needs else code, "suggested_code": code,
            "confidence": round(conf, 3), "similarity": None if similarity is None else round(similarity, 3),
            "source": "model", "needs_review": needs, "reason": reason, "model_version": MODEL_VERSION}


@dataclass
class Classifier:
    pipe: Pipeline | None = None
    train_matrix: object = None

    @classmethod
    def load(cls) -> "Classifier":
        if not MODEL_PATH.exists():
            return cls(None)
        obj = joblib.load(MODEL_PATH)
        if isinstance(obj, dict):
            return cls(obj["pipe"], obj.get("train_matrix"))
        return cls(obj)

    def predict(self, text: str) -> dict:
        return predict_with(self.pipe, text, self.train_matrix)


if __name__ == "__main__":
    rep = train_and_evaluate()
    slim = {**rep, "evaluations": [{k: v for k, v in e.items() if k != "per_class_model_only"} for e in rep["evaluations"]]}
    print(json.dumps(slim, ensure_ascii=False, indent=2))

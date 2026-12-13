#!/usr/bin/env python3
"""Trains and evaluates the MyDay category suggester, then exports it for the Java server.

    cd ml && pip install -r requirements.txt && python train.py

Reads    data/titles*.csv (add your own, e.g. titles_mine.csv)  used for training and cross-validation
         data/holdout.csv                                    looked at ONCE, at the end
Writes   ../src/main/resources/ml/category-model.json        the model the server loads
         ../src/test/resources/ml/parity_cases.json          expected answers for the Java test
         reports/results.md, metrics.json, *.png             numbers and charts for the README
"""
import glob
import json
import os
import sys
import time
from functools import partial

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np
import pandas as pd
from scipy.optimize import minimize_scalar
from scipy.special import logsumexp, softmax
from sklearn.feature_extraction.text import CountVectorizer, TfidfVectorizer
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import accuracy_score, confusion_matrix, f1_score, precision_recall_fscore_support
from sklearn.model_selection import RepeatedStratifiedKFold
from sklearn.naive_bayes import MultinomialNB

from baseline import baseline_predict
from features import CLASSES, extract, tokens

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
MODEL_OUT = os.path.join(ROOT, "src/main/resources/ml/category-model.json")
PARITY_OUT = os.path.join(ROOT, "src/test/resources/ml/parity_cases.json")
REPORTS = os.path.join(HERE, "reports")
SEED = 42
TARGET_PRECISION = 0.90      # when the app shows a suggestion, aim to be right at least this often
FEEDBACK_WEIGHT = 3.0        # one user correction counts like this many training titles

CONFIGS = {
    "words": {"bigrams": False, "char_ngrams": [], "binary": True},
    "words + word pairs": {"bigrams": True, "char_ngrams": [], "binary": True},
    "words + char pieces": {"bigrams": False, "char_ngrams": [3, 4], "binary": True},
    "words + pairs + char pieces": {"bigrams": True, "char_ngrams": [3, 4], "binary": True},
    "words + pairs + char pieces (counts)": {"bigrams": True, "char_ngrams": [3, 4], "binary": False},
}
ALPHAS = [0.1, 0.3, 1.0]
LR_CS = [3, 10, 30]


# ---------------------------------------------------------------- data

def load(path):
    # utf-8-sig: Excel's "CSV UTF-8" starts the file with a BOM. Excel with Indonesian settings
    # separates columns with ";" instead of ",", so try that too.
    df = pd.read_csv(path, encoding="utf-8-sig", dtype=str, keep_default_na=False)
    if list(df.columns) != ["title", "cat"]:
        df = pd.read_csv(path, encoding="utf-8-sig", dtype=str, keep_default_na=False, sep=";")
    if list(df.columns) != ["title", "cat"]:
        sys.exit(f"{path}: the first line must be exactly: title,cat")
    df["title"] = df["title"].str.strip()
    df["cat"] = df["cat"].str.strip().str.lower()
    df = df[df["title"] != ""]  # skip empty lines (keeps the index = line number - 2)
    bad = df[~df["cat"].isin(CLASSES)]
    if len(bad):
        sys.exit(f"{path}: unknown category (use one of {', '.join(CLASSES)}). "
                 f"Rows (line numbers in the file):\n"
                 + "\n".join(f"  line {i + 2}: {t!r} -> {c!r}" for i, t, c in
                             zip(bad.index, bad["title"], bad["cat"])))
    df = df.reset_index(drop=True)
    df["y"] = df["cat"].map(CLASSES.index).astype(int)
    return df


def key(title):
    return " ".join(tokens(title))


def load_data():
    train = pd.concat([load(p) for p in sorted(glob.glob(os.path.join(HERE, "data/titles*.csv")))],
                      ignore_index=True)
    hold = load(os.path.join(HERE, "data/holdout.csv"))
    dup = train[train["title"].map(key).duplicated(keep=False)]
    if len(dup):
        sys.exit("Duplicate titles in training data:\n" + dup.to_string())
    leak = set(train["title"].map(key)) & set(hold["title"].map(key))
    if leak:
        sys.exit("Titles that appear in both training and hold-out data: %s" % sorted(leak))
    return train, hold


# ---------------------------------------------------------------- models

def nb_fit(texts, y, cfg, alpha, weights=None):
    vec = CountVectorizer(analyzer=partial(extract, cfg=cfg))
    X = vec.fit_transform(texts)
    nb = MultinomialNB(alpha=alpha).fit(X, y, sample_weight=weights)
    return vec, nb


def nb_jll(vec, nb, texts):
    """Joint log-likelihood per class (unnormalised log posterior)."""
    return nb.predict_joint_log_proba(vec.transform(texts))


def lr_fit_predict(cfg, C):
    def run(tr_texts, tr_y, te_texts):
        vec = TfidfVectorizer(analyzer=partial(extract, cfg=cfg), sublinear_tf=True)
        clf = LogisticRegression(C=C, max_iter=3000).fit(vec.fit_transform(tr_texts), tr_y)
        return clf.predict(vec.transform(te_texts))
    return run


def nb_fit_predict(cfg, alpha):
    def run(tr_texts, tr_y, te_texts):
        vec, nb = nb_fit(tr_texts, tr_y, cfg, alpha)
        return nb.predict(vec.transform(te_texts))
    return run


def cv_scores(fit_predict, texts, y, splits):
    accs, f1s = [], []
    for tr, te in splits:
        pred = fit_predict([texts[i] for i in tr], y[tr], [texts[i] for i in te])
        accs.append(accuracy_score(y[te], pred))
        f1s.append(f1_score(y[te], pred, average="macro"))
    return float(np.mean(accs)), float(np.std(accs)), float(np.mean(f1s))


# ---------------------------------------------------------------- calibration

def nll(T, jll, y):
    z = jll / T
    z = z - logsumexp(z, axis=1, keepdims=True)
    return -z[np.arange(len(y)), y].mean()


def fit_temperature(jll, y):
    res = minimize_scalar(lambda lt: nll(np.exp(lt), jll, y), bounds=(np.log(0.5), np.log(500)), method="bounded")
    return float(np.exp(res.x))


def ece(probs, y, bins=10):
    conf, pred = probs.max(1), probs.argmax(1)
    edges = np.linspace(0, 1, bins + 1)
    total = 0.0
    for lo, hi in zip(edges[:-1], edges[1:]):
        m = (conf > lo) & (conf <= hi)
        if m.any():
            total += m.mean() * abs((pred[m] == y[m]).mean() - conf[m].mean())
    return float(total)


def reliability(probs, y, bins=10):
    conf, pred = probs.max(1), probs.argmax(1)
    edges = np.linspace(0, 1, bins + 1)
    xs, ys = [], []
    for lo, hi in zip(edges[:-1], edges[1:]):
        m = (conf > lo) & (conf <= hi)
        if m.sum() >= 5:
            xs.append(conf[m].mean())
            ys.append((pred[m] == y[m]).mean())
    return xs, ys


def selective(probs, y, thresholds):
    conf, pred = probs.max(1), probs.argmax(1)
    rows = []
    for t in thresholds:
        m = conf >= t
        rows.append((float(t), float(m.mean()), float((pred[m] == y[m]).mean()) if m.any() else float("nan")))
    return rows


def seen_share(train_texts, test_texts):
    """Share of words in the test titles that also appear somewhere in the training titles."""
    vocab = {t for x in train_texts for t in tokens(x)}
    toks = [t for x in test_texts for t in tokens(x)]
    return float(np.mean([t in vocab for t in toks]))


def learning_curve(texts, y, cfg, alpha, splits, fractions=(0.25, 0.5, 0.75, 1.0)):
    rng = np.random.default_rng(SEED)
    rows = []
    for frac in fractions:
        accs = []
        for tr, te in splits:
            sub = rng.choice(tr, size=int(len(tr) * frac), replace=False)
            vec, nb = nb_fit([texts[i] for i in sub], y[sub], cfg, alpha)
            accs.append(accuracy_score(y[te], nb.predict(vec.transform([texts[i] for i in te]))))
        rows.append((int(len(splits[0][0]) * frac), float(np.mean(accs))))
    return rows


# ---------------------------------------------------------------- main

def main():
    t0 = time.time()
    os.makedirs(REPORTS, exist_ok=True)
    train, hold = load_data()
    texts, y = train["title"].tolist(), train["y"].to_numpy()
    h_texts, h_y = hold["title"].tolist(), hold["y"].to_numpy()
    print(f"train {len(train)} titles, hold-out {len(hold)} titles")
    print(train["cat"].value_counts().to_string())

    splits = list(RepeatedStratifiedKFold(n_splits=5, n_repeats=3, random_state=SEED).split(texts, y))

    # 1) rule-based baseline (no training)
    base_accs, base_f1s = [], []
    for _, te in splits:
        p = baseline_predict([texts[i] for i in te])
        base_accs.append(accuracy_score(y[te], p))
        base_f1s.append(f1_score(y[te], p, average="macro"))
    cv_rows = [("Keyword rules (baseline)", "-", float(np.mean(base_accs)), float(np.std(base_accs)), float(np.mean(base_f1s)))]

    # 2) Naive Bayes and Logistic Regression on several feature sets
    best_nb = None
    for name, cfg in CONFIGS.items():
        for a in ALPHAS:
            acc, sd, f1 = cv_scores(nb_fit_predict(cfg, a), texts, y, splits)
            cv_rows.append(("Naive Bayes: " + name, f"alpha={a}", acc, sd, f1))
            if best_nb is None or (acc, f1) > (best_nb[0], best_nb[1]):
                best_nb = (acc, f1, name, a)
    best_lr = None
    for name in ("words", "words + pairs + char pieces"):
        for C in LR_CS:
            acc, sd, f1 = cv_scores(lr_fit_predict(CONFIGS[name], C), texts, y, splits)
            cv_rows.append(("TF-IDF + Logistic Regression: " + name, f"C={C}", acc, sd, f1))
            if best_lr is None or (acc, f1) > (best_lr[0], best_lr[1]):
                best_lr = (acc, f1, name, C)
    nb_name, alpha = best_nb[2], best_nb[3]
    cfg = CONFIGS[nb_name]
    lr_name, lr_C = best_lr[2], best_lr[3]
    print(f"\nbest Naive Bayes: {nb_name}, alpha={alpha}  (CV acc {best_nb[0]:.3f})")
    print(f"best Logistic Regression: {lr_name}, C={lr_C}  (CV acc {best_lr[0]:.3f})")

    # 3) out-of-fold scores of the chosen Naive Bayes -> temperature + threshold
    oof_jll, oof_y, oof_idx = [], [], []
    for tr, te in splits:
        vec, nb = nb_fit([texts[i] for i in tr], y[tr], cfg, alpha)
        oof_jll.append(nb_jll(vec, nb, [texts[i] for i in te]))
        oof_y.append(y[te])
        oof_idx.append(te)
    oof_jll, oof_y, oof_idx = np.vstack(oof_jll), np.concatenate(oof_y), np.concatenate(oof_idx)
    T = fit_temperature(oof_jll, oof_y)
    p_raw, p_cal = softmax(oof_jll, axis=1), softmax(oof_jll / T, axis=1)
    cal = {"temperature": T, "ece_raw": ece(p_raw, oof_y), "ece_cal": ece(p_cal, oof_y),
           "nll_raw": float(nll(1.0, oof_jll, oof_y)), "nll_cal": float(nll(T, oof_jll, oof_y))}
    print("calibration:", {k: round(v, 3) for k, v in cal.items()})

    thresholds = np.round(np.arange(0.30, 0.951, 0.05), 2)
    sel_oof = selective(p_cal, oof_y, thresholds)
    ok = [r for r in sel_oof if r[2] >= TARGET_PRECISION]
    threshold = ok[0][0] if ok else 0.60
    print("threshold:", threshold)

    # 4) the hold-out set: looked at once
    vec_e, nb_e = nb_fit(texts, y, cfg, alpha)
    h_jll = nb_jll(vec_e, nb_e, h_texts)
    h_prob = softmax(h_jll / T, axis=1)
    h_pred = h_prob.argmax(1)
    lr_pred = lr_fit_predict(CONFIGS[lr_name], lr_C)(texts, y, h_texts)
    base_pred = np.array(baseline_predict(h_texts))
    hold_rows = []
    for label, pred in (("Keyword rules (baseline)", base_pred), ("TF-IDF + Logistic Regression", lr_pred),
                        ("Naive Bayes (shipped design)", h_pred)):
        hold_rows.append((label, float(accuracy_score(h_y, pred)), float(f1_score(h_y, pred, average="macro"))))
    sel_hold = selective(h_prob, h_y, thresholds)
    shown = h_prob.max(1) >= threshold
    hold_sel = (float(shown.mean()), float((h_pred[shown] == h_y[shown]).mean()))
    cm_hold = confusion_matrix(h_y, h_pred, labels=range(len(CLASSES)))
    cm_oof = confusion_matrix(oof_y, p_cal.argmax(1), labels=range(len(CLASSES)))
    prf = precision_recall_fscore_support(h_y, h_pred, labels=range(len(CLASSES)), zero_division=0)
    wrong = [(h_texts[i], CLASSES[h_y[i]], CLASSES[h_pred[i]], float(h_prob[i].max())) for i in np.where(h_pred != h_y)[0]]
    oof_wrong = pd.Series([(CLASSES[a], CLASSES[b]) for a, b in zip(oof_y, p_cal.argmax(1)) if a != b]).value_counts().head(6)

    extra = {
        "seen_hold": seen_share(texts, h_texts),
        "seen_cv": float(np.mean([seen_share([texts[i] for i in tr], [texts[i] for i in te]) for tr, te in splits])),
        "curve": learning_curve(texts, y, cfg, alpha, splits),
    }

    # 5) final model: refit on training + hold-out titles, export for Java
    all_texts, all_y = texts + h_texts, np.concatenate([y, h_y])
    vec, nb = nb_fit(all_texts, all_y, cfg, alpha)
    names = vec.get_feature_names_out()
    counts = nb.feature_count_
    model = {
        "version": "nb-1",
        "classes": CLASSES,
        "config": cfg,
        "alpha": alpha,
        "temperature": T,
        "threshold": threshold,
        "feedback_weight": FEEDBACK_WEIGHT,
        "trained_on": len(all_texts),
        "class_docs": [int(v) for v in nb.class_count_],
        "features": {n: [int(round(v)) for v in counts[:, j]] for j, n in enumerate(names)},
    }
    os.makedirs(os.path.dirname(MODEL_OUT), exist_ok=True)
    with open(MODEL_OUT, "w", encoding="utf-8") as f:
        json.dump(model, f, ensure_ascii=False, separators=(",", ":"), sort_keys=True)
    print(f"model: {len(names)} features, {os.path.getsize(MODEL_OUT) / 1024:.0f} KB -> {MODEL_OUT}")

    write_parity(vec, nb, cfg, alpha, T, all_texts, all_y)
    write_reports(train, hold, cv_rows, hold_rows, best_nb, best_lr, cal, threshold, sel_oof, sel_hold, hold_sel,
                  prf, wrong, oof_wrong, cm_hold, cm_oof, p_raw, p_cal, oof_y, len(names), extra)
    print(f"done in {time.time() - t0:.1f}s")


# ---------------------------------------------------------------- parity fixtures for the Java test

QUERIES = [
    "Rapat kelompok PBO", "rapat kelompok pbo", "Gym hari dada", "Nonton film", "Meeting dengan klien",
    "Belanja bulanan di pasar", "Kafé nongkrong", "UAS Struktur Data 2026", "!!!", "", "   ", "Zzzqx wvut",
    "Mengerjakan tugas statistika", "Lari 5K di GBK", "Standup", "Baca jurnal", "Kerja kelompok", "Ngoding MyDay",
    "Study group at the library", "Haircut and groceries", "Sprint planning besok pagi", "Latihan gitar akustik",
    "Dinner with friends tonight", "Naïve Bayes lecture", "Jelantara", "Rapat Jelantara", "Ngopi bareng",
    "ngopi sambil ngoding", "Café Nongkrong", "Bab 3 UTS", "A", "Yoga yoga yoga", "Belajar bahasa Jepang",
]
SCENARIOS = [
    ([("Jelantara", "kuliah"), ("Ngerjain Jelantara", "kuliah"), ("Rapat Jelantara", "kuliah")], 3.0),
    ([("Ngopi sambil ngoding", "lainnya"), ("Sesi ngopi", "pribadi")], 2.5),
    ([("Café Nongkrong", "pribadi"), ("Café Nongkrong", "pribadi")], 3.0),
]


def known_count(vec, text, cfg):
    return sum(1 for f in extract(text, cfg) if f in vec.vocabulary_)


def write_parity(vec, nb, cfg, alpha, T, all_texts, all_y):
    cases = {"global": [], "overlays": []}
    for q in QUERIES:
        p = softmax(nb_jll(vec, nb, [q]) / T, axis=1)[0]
        cases["global"].append({"title": q, "known": known_count(vec, q, cfg), "probs": [float(v) for v in p]})
    for examples, weight in SCENARIOS:
        ex_texts = [t for t, _ in examples]
        ex_y = np.array([CLASSES.index(c) for _, c in examples])
        v2, nb2 = nb_fit(all_texts + ex_texts, np.concatenate([all_y, ex_y]), cfg, alpha,
                         weights=np.concatenate([np.ones(len(all_texts)), np.full(len(ex_texts), weight)]))
        entry = {"weight": weight, "examples": [{"title": t, "cat": c} for t, c in examples], "queries": []}
        for q in QUERIES:
            p = softmax(nb_jll(v2, nb2, [q]) / T, axis=1)[0]
            entry["queries"].append({"title": q, "known": known_count(v2, q, cfg), "probs": [float(v) for v in p]})
        cases["overlays"].append(entry)
    os.makedirs(os.path.dirname(PARITY_OUT), exist_ok=True)
    with open(PARITY_OUT, "w", encoding="utf-8") as f:
        json.dump(cases, f, ensure_ascii=False, indent=1)


# ---------------------------------------------------------------- reports

def pct(v):
    return f"{100 * v:.1f}%"


def write_reports(train, hold, cv_rows, hold_rows, best_nb, best_lr, cal, threshold, sel_oof, sel_hold, hold_sel,
                  prf, wrong, oof_wrong, cm_hold, cm_oof, p_raw, p_cal, oof_y, n_features, extra):
    L = []
    L.append("# Category suggester: results\n")
    L.append("Generated by `ml/train.py`. Do not edit by hand.\n")
    L.append("## Data\n")
    L.append("| Category | Training titles | Hold-out titles |\n|---|---:|---:|")
    for c in CLASSES:
        L.append(f"| {c} | {(train['cat'] == c).sum()} | {(hold['cat'] == c).sum()} |")
    L.append(f"| **total** | **{len(train)}** | **{len(hold)}** |\n")
    L.append("## 1. Model selection (5-fold cross-validation, repeated 3 times, training titles only)\n")
    L.append("| Model | Setting | Accuracy | Macro-F1 |\n|---|---|---:|---:|")
    for name, setting, acc, sd, f1 in sorted(cv_rows, key=lambda r: -r[2]):
        L.append(f"| {name} | {setting} | {pct(acc)} ± {pct(sd)} | {pct(f1)} |")
    L.append(f"\nChosen: **Naive Bayes, {best_nb[2]}, alpha={best_nb[3]}**. Naive Bayes is what the server runs, because a user's "
             "corrections can be learned instantly by adding word counts (no retraining).\n")
    L.append("## 2. Hold-out test (titles the model never saw and I never tuned on)\n")
    L.append("| Model | Accuracy | Macro-F1 |\n|---|---:|---:|")
    for name, acc, f1 in hold_rows:
        L.append(f"| {name} | {pct(acc)} | {pct(f1)} |")
    L.append("\n**Read this before quoting the hold-out numbers.** The hold-out accuracy is much higher than the "
             "cross-validation accuracy because I wrote the hold-out titles after the training titles, so they reuse many "
             f"of the same words: {pct(extra['seen_hold'])} of the words in the hold-out titles appear in the training titles, "
             f"against {pct(extra['seen_cv'])} for the test titles inside cross-validation. The keyword baseline scores "
             "about the same on both sets because it is not trained. The cross-validation figure is the more "
             "conservative estimate; real accuracy depends on how close a user's own wording is to the training data.\n")
    L.append("Per category, Naive Bayes:\n")
    L.append("| Category | Precision | Recall | F1 | Titles |\n|---|---:|---:|---:|---:|")
    for i, c in enumerate(CLASSES):
        L.append(f"| {c} | {pct(prf[0][i])} | {pct(prf[1][i])} | {pct(prf[2][i])} | {int(prf[3][i])} |")
    L.append("\nConfusion matrix on the hold-out set (rows = real category, columns = predicted): see `confusion_matrix.png`.\n")
    L.append("Titles it got wrong:\n")
    L.append("| Title | Real | Predicted | Confidence |\n|---|---|---|---:|")
    for t, real, pred, conf in sorted(wrong, key=lambda r: -r[3]):
        L.append(f"| {t} | {real} | {pred} | {pct(conf)} |")
    L.append("\nMost common mix-ups in cross-validation (real -> predicted):\n")
    for (a, b), n in oof_wrong.items():
        L.append(f"- {a} -> {b}: {n} times")
    L.append("\n## 3. More data helps (learning curve, cross-validation)\n")
    L.append("| Training titles used | Accuracy |\n|---:|---:|")
    for n, acc in extra["curve"]:
        L.append(f"| {n} | {pct(acc)} |")
    L.append("\nAccuracy is still rising with more data, which is why the app also learns from each user's corrections.\n")
    L.append("## 4. Is the percentage honest? (calibration)\n")
    L.append("Plain Naive Bayes is over-confident. One number, a temperature, is fitted on the cross-validation "
             "predictions to soften it.\n")
    L.append("| | Before | After |\n|---|---:|---:|")
    L.append(f"| Calibration error (ECE, lower is better) | {cal['ece_raw']:.3f} | {cal['ece_cal']:.3f} |")
    L.append(f"| Log loss | {cal['nll_raw']:.3f} | {cal['nll_cal']:.3f} |")
    L.append(f"\nTemperature = {cal['temperature']:.2f}. See `calibration.png`.\n")
    L.append("## 5. When should the app speak up?\n")
    L.append("The app only shows a suggestion when the confidence is at least a threshold, otherwise it stays quiet.\n")
    L.append("| Threshold | Shown for (cross-val.) | Right when shown (cross-val.) | Shown for (hold-out) | Right when shown (hold-out) |\n|---:|---:|---:|---:|---:|")
    for (t, cov, acc), (_, cov2, acc2) in zip(sel_oof, sel_hold):
        mark = " **<-- used**" if abs(t - threshold) < 1e-9 else ""
        L.append(f"| {t:.2f}{mark} | {pct(cov)} | {pct(acc)} | {pct(cov2)} | {pct(acc2) if acc2 == acc2 else '-'} |")
    L.append(f"\nWith threshold {threshold:.2f}, the hold-out set gets a suggestion for {pct(hold_sel[0])} of titles and "
             f"{pct(hold_sel[1])} of those are right.\n")
    L.append(f"_Model size: {n_features} features. The shipped model is refit on training + hold-out titles; "
             "the numbers above come from the model trained without the hold-out set._\n")
    with open(os.path.join(REPORTS, "results.md"), "w", encoding="utf-8") as f:
        f.write("\n".join(L))

    metrics = {
        "train_titles": len(train), "holdout_titles": len(hold),
        "chosen": {"model": "naive_bayes", "features": best_nb[2], "alpha": best_nb[3]},
        "cv_accuracy": best_nb[0], "cv_macro_f1": best_nb[1],
        "holdout": {n: {"accuracy": a, "macro_f1": f} for n, a, f in hold_rows},
        "calibration": cal, "threshold": threshold,
        "holdout_suggestion": {"coverage": hold_sel[0], "accuracy_when_shown": hold_sel[1]},
    }
    with open(os.path.join(REPORTS, "metrics.json"), "w") as f:
        json.dump(metrics, f, indent=1)

    # charts
    short = [c for c in CLASSES]
    fig, axes = plt.subplots(1, 2, figsize=(11, 4.6))
    for ax, cm, title, norm in ((axes[0], cm_hold, "Hold-out set (counts)", False),
                                (axes[1], cm_oof, "Cross-validation (share of each real category)", True)):
        data = cm / cm.sum(1, keepdims=True) if norm else cm
        ax.imshow(data, cmap="Purples", vmin=0, vmax=data.max())
        ax.set_xticks(range(5), short, rotation=30)
        ax.set_yticks(range(5), short)
        ax.set_xlabel("predicted")
        ax.set_ylabel("real")
        ax.set_title(title, fontsize=11)
        for i in range(5):
            for j in range(5):
                v = data[i, j]
                ax.text(j, i, f"{v:.0%}" if norm else int(v), ha="center", va="center",
                        color="white" if v > data.max() * 0.55 else "black", fontsize=9)
    fig.tight_layout()
    fig.savefig(os.path.join(REPORTS, "confusion_matrix.png"), dpi=130)
    plt.close(fig)

    fig, ax = plt.subplots(figsize=(4.8, 4.4))
    ax.plot([0, 1], [0, 1], "--", color="#999", label="perfect")
    for probs, label, color in ((p_raw, "before", "#d9534f"), (p_cal, "after", "#5b4a9e")):
        xs, ys = reliability(probs, oof_y)
        ax.plot(xs, ys, "o-", color=color, label=label)
    ax.set_xlabel("confidence shown")
    ax.set_ylabel("how often it is right")
    ax.set_title("Calibration (cross-validation)", fontsize=11)
    ax.legend()
    fig.tight_layout()
    fig.savefig(os.path.join(REPORTS, "calibration.png"), dpi=130)
    plt.close(fig)


if __name__ == "__main__":
    main()

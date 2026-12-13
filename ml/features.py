"""Turns an activity title into a list of text features.

IMPORTANT: the Java class com.myday.ml.CategoryModel (method extract) must do exactly
the same thing. src/test/.../CategoryModelTest checks this against parity_cases.json,
which train.py writes, so a mismatch fails the build.
"""
import re
import unicodedata

# Same order as the categories in the app (Activity.cat).
CLASSES = ["kuliah", "kerja", "pribadi", "olahraga", "lainnya"]


def tokens(text):
    """Lower-case, drop accents, keep only a-z and 0-9, split on everything else."""
    t = unicodedata.normalize("NFKD", text.lower())
    t = "".join(ch for ch in t if not unicodedata.combining(ch))
    return re.sub(r"[^a-z0-9]+", " ", t).split()


def extract(text, cfg):
    """List of feature strings for one title.

    w:word     every word
    b:a_b      every pair of neighbouring words        (cfg["bigrams"])
    c:xyz      character pieces of each word, padded   (cfg["char_ngrams"], e.g. [3, 4])
               with ^ and $ so word starts and ends count. Pieces help with
               Indonesian word endings and small typos (mengerjakan ~ kerjain).
    binary: a feature counts once per title, however often it appears.
    """
    toks = tokens(text)
    feats = ["w:" + t for t in toks]
    if cfg["bigrams"]:
        feats += ["b:" + a + "_" + b for a, b in zip(toks, toks[1:])]
    for t in toks:
        padded = "^" + t + "$"
        for n in cfg["char_ngrams"]:
            feats += ["c:" + padded[i:i + n] for i in range(len(padded) - n + 1)]
    if cfg["binary"]:
        feats = list(dict.fromkeys(feats))
    return feats

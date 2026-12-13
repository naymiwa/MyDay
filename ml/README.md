# Smart category suggestion

When you type an activity name in MyDay ("Rapat kelompok PBO"), the app guesses the category
(Class, Work, Personal, Exercise, Other), shows how sure it is, and selects it for you.
If you pick a different category, it learns your choice. This folder holds everything needed to
build and test that model. The server itself needs no Python: it only reads the finished
model file.

```
titles typed by the person
        │
        ▼
 features: words + pieces of words ("kerja", "^ke", "erj", "ja$")
        │
        ▼
 Naive Bayes: how typical is each feature for each category?
        │
        ▼
 softened with a temperature  ──►  "Class 87%"
        │
        ▼
 shown only if ≥ 60% sure (otherwise the app stays quiet)
```

## Results

All numbers are produced by `python train.py` and written to [`reports/results.md`](reports/results.md).

| | Accuracy |
|---|---:|
| Keyword rules (baseline I wrote before training) | 56.8% |
| TF-IDF + Logistic Regression | 83.0% |
| **Naive Bayes (what the app runs)** | **81.7%** (± 2.6) |

Measured with 5-fold cross-validation repeated 3 times on 974 labelled titles, 5 categories
(chance is about 20%). Logistic Regression is about 1 point better, which is within the
noise (±3). Naive Bayes was kept because a user's corrections can be learned instantly by
adding counts, with no retraining.

**When it speaks.** The app only shows a suggestion when the model is at least 60% sure.
In cross-validation that is about 81% of titles, and 90.7% of those suggestions are right.

**Is the percentage honest?** Plain Naive Bayes is badly over-confident (calibration error 0.165).
One number, a temperature fitted on the cross-validation predictions, brings it to 0.030:
when the app says 90%, it is right about 90% of the time. See `reports/calibration.png`.
The app never shows 100%; it shows "99%+".

![confusion matrix](reports/confusion_matrix.png)

### A number to be careful with

On the 75-title hold-out set the model scores 90.7%. **Do not quote that as the accuracy.** I wrote
the hold-out titles after the training titles, so they reuse many of the same words (80% of their
words appear in the training data, against 75% for the test titles inside cross-validation), and the
untrained keyword baseline scores about the same on both sets. Cross-validation is the more
honest estimate, and a real person's own wording may be further from the training data still.

The learning curve is still rising (61% with 194 titles, 82% with 779), so more data helps. That is
the reason the app also learns from each person's corrections.

### Why cross-validation went up from 76.5% to 81.7%

The first version was trained on 733 titles. `data/titles_3.csv` then added 241 more synthetic
titles (Indonesian–English pairs written in the same tidy style). With them, cross-validation went
from 76.5% to 81.7%, but **the hold-out score stayed at 90.7%**. So the jump mostly says the new
titles are easy to tell apart from each other, not that the model got better at new wording.
Treat 81.7% as an upper-end estimate for real users. Real titles in `data/titles_mine.csv` are what
would actually test it.

## Data

`data/titles.csv` and `data/titles_2.csv` hold 733 titles, about half Indonesian and half English,
written by hand in the style of a student's planner. `data/titles_3.csv` adds 241 more: the same
activities written once in Indonesian and once in English. All 974 are synthetic: no real user's
titles are in them. `data/titles_mine.csv` is empty, waiting for real titles. `data/holdout.csv` holds 75 more, which training never touches.

How titles were labelled:

| Category | What goes in it |
|---|---|
| `kuliah` | lectures, labs, exams, assignments, thesis, studying (also alone), group work for a course |
| `kerja` | paid work or internship: client and team meetings, deploys, job applications and interviews |
| `pribadi` | daily life: errands, chores, family and friends, health, money, worship, self-care |
| `olahraga` | exercise and sport |
| `lainnya` | everything else: hobbies, entertainment, trips, events, volunteering, student organisations |

`lainnya` is a catch-all, so it is the hardest category and the one that gets mixed up with
`pribadi` most (see the confusion list in `reports/results.md`). Some titles are honestly ambiguous ("Belajar bahasa Jepang":
study or hobby?).

**Make it yours:** add your own real titles to a new file such as `data/titles_mine.csv`
(columns `title,cat`) and run `python train.py` again. Every `data/titles*.csv` file is used.
Even 100 of your own titles will help more than 100 invented ones.

## How it learns from corrections

Each person's corrections are stored in the `category_feedback` table, tied to their account.
When they ask for a suggestion, those titles are added on top of the shared model as extra
word counts (each correction counts like 3 training titles). That is just addition, so it
works instantly. Two consequences:

- Only the person who made a correction sees its effect. Nobody can change the shared model or
  anyone else's suggestions.
- Only an explicit choice is recorded: picking a category yourself, or tapping "Use it". Silently
  accepting the pre-selected category is not recorded, so the model does not just reinforce its
  own guesses.

One correction per title per person: correcting the same title again replaces the old one.

## Files

| File | What it does |
|---|---|
| `features.py` | Turns a title into features. The Java class `CategoryModel.extract` must match it exactly |
| `baseline.py` | The keyword-rule baseline |
| `train.py` | Cleans and checks the data, compares models, calibrates, evaluates, exports the model |
| `reports/` | Results, confusion matrix, calibration chart |
| `../src/main/resources/ml/category-model.json` | The trained model the server loads (about 200 KB) |
| `../src/test/resources/ml/parity_cases.json` | Answers from Python that the Java tests must reproduce |
| `../src/main/java/com/myday/ml/` | The Java side: model, service, endpoints |

## Retrain

```
cd ml
pip install -r requirements.txt
python train.py
```

Commit the new `category-model.json`, `parity_cases.json` and `reports/`. Then run
`./mvnw test`: `CategoryModelTest` checks that Java gives the same probabilities as scikit-learn
(to 9 decimals, including the "user corrections" case), so a mismatch between the two
implementations fails the build.

## Limits

- Trained on invented titles by one author. It has not been measured on real users yet.
- Only Indonesian and English, and mostly student life.
- Pieces of words can mislead: "mengerjakan tugas" (doing homework) contains "kerja" (work).
  More data reduces this; it does not remove it.
- The percentage is calibrated on this data. On very different titles it can be too confident.
- Corrections are weighted 3x with a fixed rule. A better weight could be chosen with real usage data.

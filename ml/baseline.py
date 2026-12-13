"""The simple rule-based baseline the model has to beat.

Written BEFORE looking at any results and never tuned on the data: a reasonable person's
keyword lists for each category. A title gets the category with the most keyword hits;
no hit at all means "lainnya" (other).
"""
from features import CLASSES, tokens

KEYWORDS = {
    "kuliah": ["kuliah", "kelas", "tugas", "ujian", "uts", "uas", "kuis", "quiz", "praktikum", "prak",
               "skripsi", "dosen", "lecture", "class", "exam", "homework", "assignment", "thesis",
               "study", "belajar", "lab", "jurnal", "paper", "responsi", "midterm", "makalah"],
    "kerja": ["kerja", "meeting", "rapat", "klien", "client", "kantor", "magang", "internship",
              "deploy", "standup", "sprint", "interview", "wawancara", "lembur", "freelance",
              "laporan", "report", "office", "vendor", "manager", "atasan"],
    "pribadi": ["belanja", "laundry", "keluarga", "family", "ibu", "mom", "bayar", "pay", "dokter",
                "doctor", "masak", "cook", "beres", "bersihin", "clean", "haircut", "rambut",
                "grocery", "kado", "gift", "hangout", "nongkrong", "cuci", "dentist", "obat"],
    "olahraga": ["lari", "run", "gym", "futsal", "badminton", "renang", "swim", "yoga", "sepeda",
                 "bike", "cycling", "jogging", "jog", "workout", "basket", "basketball", "olahraga",
                 "senam", "pilates", "voli", "volleyball", "tennis", "soccer", "hiit", "cardio"],
}


def baseline_one(title):
    toks = tokens(title)
    best, best_hits = "lainnya", 0
    for cat in CLASSES:
        if cat == "lainnya":
            continue
        hits = sum(1 for t in toks if t in KEYWORDS[cat])
        if hits > best_hits:
            best, best_hits = cat, hits
    return CLASSES.index(best)


def baseline_predict(titles):
    return [baseline_one(t) for t in titles]

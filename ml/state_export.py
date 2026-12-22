"""Xuat nhan + nguon + giay phep tung anh ra ml/labels/state-<bo>.csv (dua len git duoc; anh goc khong len git)."""
import csv
import json
from pathlib import Path

ML = Path(__file__).resolve().parent
for kind in ("bed", "room", "toilet", "bin"):
    base = ML / "data" / "state" / kind
    rows = {r["id"]: r for r in json.loads((base / "index.json").read_text("utf-8"))}
    labels = json.loads((base / "labels.json").read_text("utf-8"))
    held = set(json.loads((base / "testset.json").read_text("utf-8")))
    (ML / "labels").mkdir(exist_ok=True)
    with open(ML / "labels" / f"state-{kind}.csv", "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f, lineterminator="\n")
        w.writerow(["ma_anh", "nhan", "tap", "giay_phep", "nguon", "khung_x1", "y1", "x2", "y2"])
        for i in sorted(labels):
            r = rows[i]
            w.writerow([i, labels[i], "kiem tra" if i in held else "huan luyen", r["license"], r["page"]] + ["%.4f" % v for v in r["box"]])
    print(kind, len(labels))

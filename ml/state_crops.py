"""
Buoc 2 - tai anh, cat dung vung giuong / thung rac (giong cach ung dung cat theo khung YOLO) va xep bang anh de gan nhan.
Chay:  ml/.venv/Scripts/python ml/state_crops.py <bed|bin|toilet|sink|room> 480
       room = ca khung hinh phong ngu (khong cat), de cham ca phong gon hay bua do
Ra:    ml/data/state/<bo>/crops/<ma>.jpg, index.json (nguon + giay phep tung anh), sheets/NN.jpg (moi bang 48 anh, danh so)
"""
import csv
import io
import json
import random
import sys
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent / "data" / "state"
CLS = {"bed": "/m/03ssj5", "bin": "/m/0bjyj5"}
IMG_COLS = ["ImageID", "Subset", "OriginalURL", "OriginalLandingURL", "License", "AuthorProfileURL", "Author", "Title"]
MARGIN = 0.08
COCO = {"bed": ("bed", 200, 120), "room": ("bed", 150, 90), "toilet": ("toilet", 110, 110), "sink": ("sink", 130, 60)}  # lop, rong, cao toi thieu (px)


def candidates(kind):
    """Moi anh lay 1 vat to nhat, khung du lon de thay ro trang thai"""
    best = {}

    def add(key, area, row):
        if key not in best or area > best[key][0]:
            best[key] = (area, row)

    if kind in COCO:
        name, min_w, min_h = COCO[kind]
        for r in json.loads((ROOT / "meta" / f"coco_{name}.json").read_text("utf-8")):
            x, y, w, h = r["box"]
            if kind == "room" and w * h > 0.55 * r["w"] * r["h"]:  # giuong chiem gan het anh -> khong thay phong
                continue
            if w >= min_w and h >= min_h:
                add("coco%d" % r["id"], w * h, {"id": "coco%d" % r["id"], "url": r["url"], "page": r["source"], "author": "",
                    "license": r["license"], "license_url": r["license_url"], "box": [x / r["w"], y / r["h"], (x + w) / r["w"], (y + h) / r["h"]]})
    for f in (sorted((ROOT / "meta").glob("oi_*.json")) if kind in CLS else []):
        split = f.stem[3:]
        d = json.loads(f.read_text("utf-8"))
        info = {r[0]: dict(zip(IMG_COLS, r)) for r in csv.reader(d["images"])}
        for b in d["boxes"]:
            # ImageID,Source,LabelName,Confidence,XMin,XMax,YMin,YMax,IsOccluded,IsTruncated,IsGroupOf,IsDepiction,IsInside
            if b[2] != CLS[kind] or b[0] not in info or b[10] == "1" or b[11] == "1":
                continue
            x1, x2, y1, y2 = map(float, b[4:8])
            if (x2 - x1) * (y2 - y1) < (0.12 if kind == "bed" else 0.05):
                continue
            m = info[b[0]]
            add("oi" + b[0], (x2 - x1) * (y2 - y1), {"id": "oi" + b[0], "url": f"https://open-images-dataset.s3.amazonaws.com/{split}/{b[0]}.jpg",
                "page": m["OriginalLandingURL"], "author": m["Author"], "license": "CC BY 2.0", "license_url": m["License"], "box": [x1, y1, x2, y2]})
    rows = [v[1] for v in best.values()]
    rows.sort(key=lambda r: r["id"])
    random.Random(7).shuffle(rows)
    return rows


def fetch(row, out):
    path = out / (row["id"] + ".jpg")
    full = out.parent / "full" / path.name  # anh nguyen (canh dai 640) de train mo hinh phat hien thung rac
    if path.exists() and (full.exists() or not full.parent.exists()):
        return True
    try:
        data = urllib.request.urlopen(urllib.request.Request(row["url"], headers={"User-Agent": "image-dataset-research/1.0"}), timeout=30).read()
        img = Image.open(io.BytesIO(data)).convert("RGB")
        w, h = img.size
        if full.parent.exists():
            small = img.copy()
            small.thumbnail((640, 640))
            small.save(full, quality=88)
        x1, y1, x2, y2 = (0, 0, 1, 1) if out.parent.name == "room" else row["box"]
        mx, my = (x2 - x1) * MARGIN, (y2 - y1) * MARGIN
        img = img.crop((int(max(0, x1 - mx) * w), int(max(0, y1 - my) * h), int(min(1, x2 + mx) * w), int(min(1, y2 + my) * h)))
        if min(img.size) < 90:
            return False
        img.thumbnail((448, 448))
        img.save(path, quality=90)
        return True
    except Exception:
        return False


def sheets(rows, base, start):
    out = base / "sheets"
    out.mkdir(exist_ok=True)
    for s in range(start // 48, (len(rows) + 47) // 48):
        page = Image.new("RGB", (8 * 190, 6 * 160), "white")
        dr = ImageDraw.Draw(page)
        for i, r in enumerate(rows[s * 48:(s + 1) * 48]):
            im = Image.open(base / "crops" / (r["id"] + ".jpg"))
            im.thumbnail((186, 146))
            x, y = i % 8 * 190, i // 8 * 160
            page.paste(im, (x, y + 12))
            dr.text((x + 2, y), str(s * 48 + i), fill="red")
        page.save(out / ("%02d.jpg" % s), quality=85)


def main():
    kind, want = sys.argv[1], int(sys.argv[2])
    base = ROOT / kind
    (base / "crops").mkdir(parents=True, exist_ok=True)
    if kind == "bin":
        (base / "full").mkdir(exist_ok=True)
    index = base / "index.json"
    have = json.loads(index.read_text("utf-8")) if index.exists() else []
    start, seen = len(have), {r["id"] for r in have}
    todo = [r for r in candidates(kind) if r["id"] not in seen]
    print(kind, "ung vien:", len(todo) + start)
    todo = todo[:max(0, int((want - start) * 1.1))]
    with ThreadPoolExecutor(16) as pool:
        ok = list(pool.map(lambda r: fetch(r, base / "crops"), todo))
    have += [r for r, o in zip(todo, ok) if o]
    index.write_text(json.dumps(have, ensure_ascii=False), "utf-8")
    sheets(have, base, start)
    print("co", len(have), "anh cat")


if __name__ == "__main__":
    main()

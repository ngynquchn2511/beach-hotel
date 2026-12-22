"""
Buoc 3 - ghi nhan da xem bang mat va chon anh tiep theo nen xem (active learning).
  python ml/state_label.py bed set gon 2,3,13 bua 35,37      # ghi nhan theo so tren bang anh
  python ml/state_label.py bed next 96 bua                   # bang anh "next" (khong nguoi / thu), uu tien lop dang thieu
  python ml/state_label.py bed next 96 kho                   # anh mo hinh dang phan van nhat
  python ml/state_label.py bed next 240 random               # tap kiem tra doc lap (chi chay 1 lan)
Nhan luu o ml/data/state/<bo>/labels.json {ma anh: lop}. Lop "bo" = khong dung (khong ro, sai vat).
So tren bang luon la vi tri trong index.json nen khong doi khi tai them anh.
"""
import json
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

ML = Path(__file__).resolve().parent
ROOT = ML / "data" / "state"
BAD = {"bed": "bua", "bin": "day", "toilet": "ban", "sink": "ban", "room": "bua"}


def load(p, d):
    return json.loads(p.read_text("utf-8")) if p.exists() else d


def analyse(base, rows):
    """Dac trung anh (YOLO11n-cls huan luyen san) + co nguoi / thu trong anh khong; luu lai de khoi tinh lai"""
    from state_light import light
    threads = light()
    import torch
    from ultralytics import YOLO
    torch.set_num_threads(threads)
    cache = base / "features.npz"
    old = dict(np.load(cache, allow_pickle=False)) if cache.exists() else {"id": np.array([], dtype="U40"), "f": np.zeros((0, 256), "f4"), "busy": np.zeros(0, bool)}
    have = set(old["id"].tolist())
    new = [r["id"] for r in rows if r["id"] not in have]
    if new:
        emb, det = YOLO(str(ML / "runs" / "yolo11n-cls.pt")), YOLO(str(ML / "runs" / "export" / "yolo11n.pt"))
        F, B = [], []
        for s in range(0, len(new), 32):
            paths = [str(base / "crops" / (i + ".jpg")) for i in new[s:s + 32]]
            F += [v.cpu().numpy() for v in emb.embed(paths, imgsz=224, verbose=False)]
            for r in det.predict(paths, imgsz=320, conf=0.35, verbose=False):
                h, w = r.orig_shape
                B.append(any(int(c) in (0, 15, 16, 77) and float((b[2] - b[0]) * (b[3] - b[1])) / (w * h) > 0.03
                             for c, b in zip(r.boxes.cls, r.boxes.xyxy)))
        old = {"id": np.concatenate([old["id"], np.array(new, dtype="U40")]), "f": np.concatenate([old["f"], np.stack(F).astype("f4")]),
               "busy": np.concatenate([old["busy"], np.array(B)])}
        np.savez(cache, **old)
    return {i: (f, bool(b)) for i, f, b in zip(old["id"].tolist(), old["f"], old["busy"])}


def rank(X, y, Z):
    """Hoi quy logistic tren dac trung da chuan hoa -> xac suat lop 1"""
    n = lambda a: a / (np.linalg.norm(a, axis=1, keepdims=True) + 1e-9)
    X, Z = n(X), n(Z)
    mu = X.mean(0)
    X, Z = (X - mu) * 10, (Z - mu) * 10
    w, b = np.zeros(X.shape[1]), 0.0
    sw = np.where(y == 1, 0.5 / max(1, y.sum()), 0.5 / max(1, (1 - y).sum()))
    for _ in range(600):
        g = (1 / (1 + np.exp(-(X @ w + b))) - y) * sw
        w -= 0.5 * (X.T @ g + 1e-3 * w)
        b -= 0.5 * g.sum()
    return 1 / (1 + np.exp(-(Z @ w + b)))


def main():
    kind, cmd = sys.argv[1:3]
    base = ROOT / kind
    rows = load(base / "index.json", [])
    labels = load(base / "labels.json", {})
    if cmd == "set":
        for cls, nums in zip(sys.argv[3::2], sys.argv[4::2]):
            for n in nums.split(","):
                labels[rows[int(n)]["id"]] = cls
        (base / "labels.json").write_text(json.dumps(labels, indent=0), "utf-8")
    else:
        held = set(load(base / "testset.json", []))  # tap kiem tra khong duoc anh huong toi viec chon anh train
        count, want = int(sys.argv[3]), (sys.argv[4] if len(sys.argv) > 4 else None)
        feats = analyse(base, rows)
        pool = [i for i, r in enumerate(rows) if r["id"] not in labels and not feats[r["id"]][1]]
        if want in ("random", "them"):
            # "random" = tap kiem tra doc lap (ghi testset.json, khong bao gio dung de train); "them" = boc ngau nhien de train
            import random
            random.Random(99 if want == "random" else 5).shuffle(pool)
            if want == "random":
                (base / "testset.json").write_text(json.dumps([rows[i]["id"] for i in pool[:count]]), "utf-8")
        elif want:
            known = [(feats[k][0], c == (want if want != "kho" else BAD[kind])) for k, c in labels.items() if c != "bo" and k not in held]
            p = rank(np.stack([k[0] for k in known]).astype("f8"), np.array([k[1] for k in known], float),
                     np.stack([feats[rows[i]["id"]][0] for i in pool]).astype("f8"))
            pool = [pool[j] for j in np.argsort(-p if want != "kho" else np.abs(p - 0.5))]
        pool = pool[:count]
        out = base / "next"
        out.mkdir(exist_ok=True)
        for f in out.glob("*.jpg"):
            f.unlink()
        for s in range(0, len(pool), 48):
            page = Image.new("RGB", (8 * 190, 6 * 160), "white")
            dr = ImageDraw.Draw(page)
            for k, i in enumerate(pool[s:s + 48]):
                im = Image.open(base / "crops" / (rows[i]["id"] + ".jpg"))
                im.thumbnail((186, 146))
                page.paste(im, (k % 8 * 190, k // 8 * 160 + 12))
                dr.text((k % 8 * 190 + 2, k // 8 * 160), str(i), fill="red")
            page.save(out / ("%02d.jpg" % (s // 48)), quality=85)
    print({c: list(labels.values()).count(c) for c in set(labels.values())}, "| tong anh", len(rows))


if __name__ == "__main__":
    main()

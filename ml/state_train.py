"""
Buoc 4 - huan luyen + danh gia mo hinh phan loai trang thai (YOLO11n-cls fine-tune), xuat ONNX cho ung dung Java.
Chay:  ml/.venv/Scripts/python ml/state_train.py bed --base s --size 224 --epochs 40       (hoac bin)
       So nhieu cau hinh thi them --compare: chi in diem VAL, khong dong toi tap test; chon xong moi chay lai khong co --compare.
- Test = testset.json: anh boc NGAU NHIEN, khong dung de train hay chinh. Phan con lai: 80% train / 20% val (chon epoch, chon nguong).
  Anh khong ro gon hay bua da bi loai khoi moi tap (nhan "bo") nen so do la tren anh ro trang thai.
- Can bang lop bang cach lap lai anh lop it hon trong tap train (val / test giu nguyen, khong lap).
- Anh duoc dem thanh hinh vuong vien xam 114 giong YoloOnnx.toTensor cua Java, nen luc train va luc chay thay cung mot kieu anh.
- Bao cao: accuracy, precision / recall tung lop, ma tran nham lan, khoang tin cay 95% (Wilson) -> ml/reports/state-<bo>.json
"""
import argparse
import json
import math
import random
import shutil
from pathlib import Path

ML = Path(__file__).resolve().parent
CLASSES = {"bed": ["bua", "gon"], "bin": ["day", "sach"], "room": ["bua", "gon"], "toilet": ["ban", "sach"], "sink": ["ban", "sach"]}  # lop dau = KHONG DAT
SIZE = 224  # doi bang --size


def square(src, dst):
    from PIL import Image
    im = Image.open(src).convert("RGB")
    s = SIZE / max(im.size)
    im = im.resize((max(1, round(im.width * s)), max(1, round(im.height * s))), Image.BILINEAR)
    page = Image.new("RGB", (SIZE, SIZE), (114, 114, 114))
    page.paste(im, ((SIZE - im.width) // 2, (SIZE - im.height) // 2))
    page.save(dst, quality=95)


def wilson(k, n):
    if not n:
        return [0, 0]
    z, p = 1.96, k / n
    c, h = p + z * z / (2 * n), z * math.sqrt(p * (1 - p) / n + z * z / (4 * n * n))
    return [round((c - h) / (1 + z * z / n), 3), round((c + h) / (1 + z * z / n), 3)]


def score(items, bad, thr):
    """items: (nhan that, xac suat KHONG DAT)"""
    tp = sum(t == bad and p >= thr for t, p in items)
    fn = sum(t == bad and p < thr for t, p in items)
    fp = sum(t != bad and p >= thr for t, p in items)
    tn = sum(t != bad and p < thr for t, p in items)
    n = len(items)
    return {"n": n, "threshold": thr, "accuracy": round((tp + tn) / n, 3), "accuracy_ci95": wilson(tp + tn, n),
            "bad_recall": round(tp / max(1, tp + fn), 3), "bad_recall_ci95": wilson(tp, tp + fn),
            "bad_precision": round(tp / max(1, tp + fp), 3), "good_recall": round(tn / max(1, tn + fp), 3),
            "confusion": {"bad_as_bad": tp, "bad_as_good": fn, "good_as_bad": fp, "good_as_good": tn}}


def main():
    global SIZE
    from state_light import light
    threads = light()
    import torch
    from ultralytics import YOLO
    ap = argparse.ArgumentParser()
    ap.add_argument("kind", choices=list(CLASSES))
    ap.add_argument("--base", default="n", choices=["n", "s"])
    ap.add_argument("--size", type=int, default=224)
    ap.add_argument("--epochs", type=int, default=40)
    ap.add_argument("--lr", type=float, default=0.0005)
    ap.add_argument("--compare", action="store_true")
    args = ap.parse_args()
    torch.set_num_threads(threads)
    kind, epochs, SIZE = args.kind, args.epochs, args.size
    run = f"{kind}-{args.base}{SIZE}"
    base = ML / "data" / "state" / kind
    labels = json.loads((base / "labels.json").read_text("utf-8"))
    bad, good = CLASSES[kind]
    data = base / "dataset"
    shutil.rmtree(data, ignore_errors=True)
    held = set(json.loads((base / "testset.json").read_text("utf-8")))
    split = {}
    for c in (bad, good):
        ids = sorted(k for k, v in labels.items() if v == c)
        random.Random(2026).shuffle(ids)
        rest = [i for i in ids if i not in held]
        a = round(len(rest) * .80)
        split[c] = {"train": rest[:a], "val": rest[a:], "test": [i for i in ids if i in held]}
    most = max(len(split[c]["train"]) for c in split)
    for c in split:
        for part, ids in split[c].items():
            d = data / part / c
            d.mkdir(parents=True)
            for i in ids:
                square(base / "crops" / (i + ".jpg"), d / (i + ".jpg"))
            if part == "train":
                for k in range(most - len(ids)):
                    shutil.copy(d / (ids[k % len(ids)] + ".jpg"), d / (f"{ids[k % len(ids)]}_x{k}.jpg"))
    counts = {c: {p: len(v) for p, v in split[c].items()} for c in split}
    print("So anh:", counts, flush=True)
    model = YOLO(str(ML / "runs" / f"yolo11{args.base}-cls.pt"))
    model.train(data=str(data), epochs=epochs, imgsz=SIZE, batch=16, device="cpu", workers=0, project=str(ML / "runs" / "state"), name=run,
                exist_ok=True, patience=12, seed=0, optimizer="AdamW", lr0=args.lr, dropout=0.2, scale=0.3, fliplr=0.5, flipud=0.0,
                hsv_h=0.015, hsv_s=0.4, hsv_v=0.4, erasing=0.2, plots=True, verbose=False)
    best = YOLO(str(ML / "runs" / "state" / run / "weights" / "best.pt"))
    k = next(i for i, n in best.names.items() if n == bad)

    def predict(part):
        out = []
        for c in (bad, good):
            paths = [str(data / part / c / (i + ".jpg")) for i in split[c][part]]
            for s in range(0, len(paths), 32):
                out += [(c, float(r.probs.data[k])) for r in best.predict(paths[s:s + 32], imgsz=SIZE, device="cpu", verbose=False)]
        return out

    val = predict("val")
    # Nguong chon TREN VAL: diem F2 lon nhat (bo sot phong ban nguy hiem hon bao nham)
    def f2(t):
        m = score(val, bad, t)
        p, r = m["bad_precision"], m["bad_recall"]
        return 5 * p * r / (4 * p + r) if p + r else 0
    thr = max((round(.3 + .05 * i, 2) for i in range(9)), key=lambda t: (round(f2(t), 4), -abs(t - .5)))
    if args.compare:
        auc = sum((a > b) + .5 * (a == b) for t, a in val if t == bad for u, b in val if u != bad)
        auc /= max(1, sum(t == bad for t, _ in val) * sum(t != bad for t, _ in val))
        print("SO SANH", run, "AUC val %.3f" % auc, json.dumps(score(val, bad, thr)))
        return
    report = {"model": f"YOLO11{args.base}-cls {SIZE}px, fine-tune", "classes": [bad, good], "images": counts, "val": score(val, bad, thr), "test": score(predict("test"), bad, thr)}
    onnx = best.export(format="onnx", imgsz=SIZE, opset=17, simplify=True, dynamic=False)
    import onnx as onnxlib
    model = onnxlib.load(onnx)  # nguong di kem mo hinh -> ung dung Java doc tu metadata
    model.metadata_props.add(key="threshold", value="%.2f" % thr)
    onnxlib.save(model, ML / "runs" / "state" / f"room-{kind}-state.onnx")
    (ML / "reports").mkdir(exist_ok=True)
    (ML / "reports" / f"state-{kind}.json").write_text(json.dumps(report, indent=1), "utf-8")
    print(json.dumps(report, indent=1))


if __name__ == "__main__":
    main()

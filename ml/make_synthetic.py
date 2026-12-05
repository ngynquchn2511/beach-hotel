"""
Tao bo anh giuong TONG HOP (ve bang code) kem nhan dang Label Studio - CHI de chay thu tron quy trinh
gan nhan -> chuyen doi -> huan luyen -> xuat ONNX -> ung dung Java doc diem moc, khi chua co anh phong that.
Mo hinh hoc tu anh tong hop KHONG dung de cham phong that.

Chay:  ml/.venv/Scripts/python ml/make_synthetic.py --n 400
Ket qua: ml/data/synthetic/images/*.jpg + ml/data/synthetic/labelstudio.json
"""
import argparse
import json
import math
import random
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parent
OUT = ROOT / "data" / "synthetic"
W, H = 480, 360


def rot(points, cx, cy, deg):
    a = math.radians(deg)
    return [(cx + (x - cx) * math.cos(a) - (y - cy) * math.sin(a), cy + (x - cx) * math.sin(a) + (y - cy) * math.cos(a)) for x, y in points]


def quad_rect(x, y, w, h, deg=0.0):
    pts = [(x, y), (x + w, y), (x + w, y + h), (x, y + h)]
    return rot(pts, x + w / 2, y + h / 2, deg) if deg else pts


def results_for(label, pts):
    xs, ys = [p[0] for p in pts], [p[1] for p in pts]
    x0, y0, x1, y1 = max(0, min(xs)), max(0, min(ys)), min(W, max(xs)), min(H, max(ys))
    out = [{"type": "rectanglelabels", "original_width": W, "original_height": H,
            "value": {"x": x0 / W * 100, "y": y0 / H * 100, "width": (x1 - x0) / W * 100, "height": (y1 - y0) / H * 100,
                      "rotation": 0, "rectanglelabels": [label]}}]
    for name, (px, py) in zip(["tren_trai", "tren_phai", "duoi_phai", "duoi_trai"], pts):
        out.append({"type": "keypointlabels", "original_width": W, "original_height": H,
                    "value": {"x": px / W * 100, "y": py / H * 100, "width": 0.6, "keypointlabels": [name]}})
    return out


def scene(rng, skew=None, pillow_off=None):
    img = Image.new("RGB", (W, H), tuple(rng.randint(150, 215) for _ in range(3)))
    d = ImageDraw.Draw(img)
    res = []
    # dem: hinh thang nhe (phoi canh tu chan giuong)
    bw, bh = rng.randint(220, 300), rng.randint(190, 240)
    bx, by = rng.randint(40, W - bw - 40), rng.randint(40, H - bh - 10)
    shrink = rng.uniform(0, 0.08) * bw
    tilt = rng.uniform(-3, 3)
    mattress = rot([(bx + shrink, by), (bx + bw - shrink, by), (bx + bw, by + bh), (bx, by + bh)], bx + bw / 2, by + bh / 2, tilt)
    d.polygon(mattress, fill=(245, 245, 240), outline=(120, 120, 120))
    res += results_for("dem", mattress)
    # chan gap: dai ngang o nua duoi dem, mep gap co the xeo (gap khong deu)
    fy = by + bh * rng.uniform(0.45, 0.6)
    fh = bh * rng.uniform(0.18, 0.28)
    skew = rng.choice([0, 0, rng.uniform(-9, 9)]) if skew is None else skew
    top = [(bx + 4, fy), (bx + bw - 4, fy)]
    dy = math.tan(math.radians(skew)) * (bw - 8) / 2
    bottom = [(bx + bw - 4, fy + fh + dy), (bx + 4, fy + fh - dy)]
    blanket = rot(top + bottom, bx + bw / 2, by + bh / 2, tilt)
    d.polygon(blanket, fill=tuple(rng.randint(40, 200) for _ in range(3)), outline=(60, 60, 60))
    res += results_for("chan", blanket)
    # 2 goi o dau giuong, co the lech
    pw, ph = bw * rng.uniform(0.3, 0.38), bh * rng.uniform(0.15, 0.2)
    gap = bw * 0.06
    off = rng.choice([0, 0, rng.uniform(-0.12, 0.12) * bw]) if pillow_off is None else pillow_off * bw
    for side in (-1, 1):
        cx = bx + bw / 2 + side * (gap / 2 + pw / 2) + (off if side == 1 else 0)
        cy = by + bh * 0.16 + (rng.uniform(-0.05, 0.05) * bh if off else 0)
        p = rot(quad_rect(cx - pw / 2, cy - ph / 2, pw, ph), bx + bw / 2, by + bh / 2, tilt)
        d.polygon(p, fill=(255, 255, 255), outline=(150, 150, 150))
        res += results_for("goi", p)
    # khan gap (khong phai luc nao cung co)
    if rng.random() < 0.6:
        tw, th = rng.randint(40, 60), rng.randint(28, 40)
        tx = rng.choice([rng.randint(5, max(6, bx - tw - 5)), rng.randint(min(W - tw - 6, bx + bw + 5), W - tw - 5)])
        ty = rng.randint(10, H - th - 10)
        t = quad_rect(tx, ty, tw, th, rng.choice([0, rng.uniform(-12, 12)]))
        d.polygon(t, fill=(250, 250, 255), outline=(90, 90, 140))
        res += results_for("khan", t)
    return img.filter(ImageFilter.GaussianBlur(rng.uniform(0, 0.8))), res


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--n", type=int, default=400)
    ap.add_argument("--seed", type=int, default=7)
    ap.add_argument("--sample", help="Chi ve 1 anh mau (chan gap xeo 9 do, 2 goi deu) ra file nay - dung cho test Java")
    args = ap.parse_args()
    rng = random.Random(args.seed)
    if args.sample:
        img, _ = scene(random.Random(2026), skew=9, pillow_off=0)
        img.save(args.sample, quality=92)
        print("Da ve anh mau:", args.sample)
        return
    (OUT / "images").mkdir(parents=True, exist_ok=True)
    tasks = []
    for i in range(args.n):
        img, res = scene(rng)
        name = f"synthetic_{i:04d}.jpg"
        img.save(OUT / "images" / name, quality=90)
        tasks.append({"id": i + 1, "data": {"image": f"/data/upload/1/ab12cd-{name}"}, "annotations": [{"result": res}]})
    (OUT / "labelstudio.json").write_text(json.dumps(tasks), encoding="utf-8")
    print("Da tao", args.n, "anh:", OUT)


if __name__ == "__main__":
    main()

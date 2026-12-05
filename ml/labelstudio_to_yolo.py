"""
Chuyen file xuat cua Label Studio (JSON) sang dinh dang YOLO-pose de huan luyen mo hinh diem moc phong.

Moi khung (chan / goi / khan / dem) duoc ghep voi 4 diem goc nam trong khung (noi rong 8%):
moi loai goc (tren_trai, tren_phai, duoi_phai, duoi_trai) lay diem gan goc tuong ung cua khung nhat.
Thieu goc nao thi goc do ghi do hien = 0 (mo hinh van hoc duoc, luat se bo qua doi tuong do).

Chay:
  ml/.venv/Scripts/python ml/labelstudio_to_yolo.py --json export.json --images <thu muc anh> [--val 0.2]
Ket qua: ml/data/room-keypoints/{images,labels}/{train,val} + ml/data/room-keypoints/data.yaml
"""
import argparse
import json
import random
import shutil
from pathlib import Path

CLASSES = ["chan", "goi", "khan", "dem"]
CORNERS = ["tren_trai", "tren_phai", "duoi_phai", "duoi_trai"]
ROOT = Path(__file__).resolve().parent
OUT = ROOT / "data" / "room-keypoints"


def find_image(images: Path, ref: str):
    name = Path(ref.split("?")[0]).name
    for cand in (name, name.split("-", 1)[-1]):  # Label Studio them tien to "abc123-" vao ten file tai len
        p = images / cand
        if p.exists():
            return p
    hits = list(images.rglob(name))
    return hits[0] if hits else None


def convert_task(task):
    """Tra ve danh sach dong nhan YOLO-pose cho 1 anh"""
    anns = [a for a in task.get("annotations", []) if not a.get("was_cancelled")]
    if not anns:
        return None
    res = anns[-1].get("result", [])
    boxes, points = [], []
    for r in res:
        v = r.get("value", {})
        if r.get("type") == "rectanglelabels" and v.get("rectanglelabels"):
            label = v["rectanglelabels"][0]
            if label in CLASSES:
                boxes.append((label, v["x"] / 100, v["y"] / 100, v["width"] / 100, v["height"] / 100))
        elif r.get("type") == "keypointlabels" and v.get("keypointlabels"):
            label = v["keypointlabels"][0]
            if label in CORNERS:
                points.append((label, v["x"] / 100, v["y"] / 100))
    lines = []
    for label, x, y, w, h in boxes:
        pad_x, pad_y = w * 0.08, h * 0.08
        corners_ref = [(x, y), (x + w, y), (x + w, y + h), (x, y + h)]
        kpts = []
        for ci, corner in enumerate(CORNERS):
            cands = [(px, py) for (pl, px, py) in points
                     if pl == corner and x - pad_x <= px <= x + w + pad_x and y - pad_y <= py <= y + h + pad_y]
            if cands:
                rx, ry = corners_ref[ci]
                px, py = min(cands, key=lambda p: (p[0] - rx) ** 2 + (p[1] - ry) ** 2)
                kpts += [px, py, 2]
            else:
                kpts += [0, 0, 0]
        cx, cy = x + w / 2, y + h / 2
        vals = [CLASSES.index(label), cx, cy, w, h] + kpts
        lines.append(" ".join(f"{v:.6f}" if isinstance(v, float) else str(v) for v in vals))
    return lines


def write_yaml(out: Path):
    (out / "data.yaml").write_text(
        f"path: {out.as_posix()}\n"
        "train: images/train\nval: images/val\n"
        "kpt_shape: [4, 3]\n"
        "flip_idx: [1, 0, 3, 2]\n"
        "names:\n" + "".join(f"  {i}: {n}\n" for i, n in enumerate(CLASSES)),
        encoding="utf-8")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--json", required=True, help="File JSON xuat tu Label Studio (Export > JSON)")
    ap.add_argument("--images", required=True, help="Thu muc chua anh goc da tai len Label Studio")
    ap.add_argument("--val", type=float, default=0.2, help="Ty le anh de kiem tra (mac dinh 20%%)")
    ap.add_argument("--seed", type=int, default=42)
    args = ap.parse_args()

    tasks = json.loads(Path(args.json).read_text(encoding="utf-8"))
    images = Path(args.images)
    if OUT.exists():
        shutil.rmtree(OUT)
    random.seed(args.seed)
    ok = skipped = 0
    stats = {c: 0 for c in CLASSES}
    for task in tasks:
        lines = convert_task(task)
        img = find_image(images, str(task.get("data", {}).get("image", "")))
        if not lines or img is None:
            skipped += 1
            continue
        split = "val" if random.random() < args.val else "train"
        (OUT / "images" / split).mkdir(parents=True, exist_ok=True)
        (OUT / "labels" / split).mkdir(parents=True, exist_ok=True)
        shutil.copy(img, OUT / "images" / split / img.name)
        (OUT / "labels" / split / (img.stem + ".txt")).write_text("\n".join(lines) + "\n", encoding="utf-8")
        for l in lines:
            stats[CLASSES[int(l.split()[0])]] += 1
        ok += 1
    write_yaml(OUT)
    print(f"Da chuyen {ok} anh (bo qua {skipped} anh chua gan nhan / khong tim thay file). So doi tuong: {stats}")
    print("Du lieu:", OUT / "data.yaml")


if __name__ == "__main__":
    main()

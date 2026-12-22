"""
Buoc 1 - lap danh muc anh cho mo hinh phan loai trang thai (giuong gon / bua, thung rac sach / day).
Nguon (moi anh deu co giay phep + link goc):
  - COCO 2017: anh Flickr giay phep Creative Commons, lop "bed", "toilet", "sink"
  - Open Images V7 (Google): anh CC BY 2.0, lop "Bed" va "Waste container"
Tai file chu thich theo nhieu doan song song, chi giu cac dong can dung -> ml/data/state/meta/ (khong len git).
Chay:  ml/.venv/Scripts/python ml/state_index.py
"""
import io
import json
import time
import urllib.request
import zipfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

META = Path(__file__).resolve().parent / "data" / "state" / "meta"
OI = "https://storage.googleapis.com/openimages/"
CLASSES = (b",/m/03ssj5,", b",/m/0bjyj5,")  # Bed, Waste container
BOXES = {"validation": OI + "v5/validation-annotations-bbox.csv", "test": OI + "v5/test-annotations-bbox.csv",
         "train": OI + "v6/oidv6-train-annotations-bbox.csv"}
IMAGES = {"validation": OI + "2018_04/validation/validation-images-with-rotation.csv",
          "test": OI + "2018_04/test/test-images-with-rotation.csv",
          "train": OI + "2018_04/train/train-images-boxable-with-rotation.csv"}
CHUNK = 6 * 1024 * 1024


def size(url):
    return int(urllib.request.urlopen(urllib.request.Request(url, method="HEAD"), timeout=30).headers["Content-Length"])


def part(url, a, b):
    for attempt in range(5):
        try:
            return urllib.request.urlopen(urllib.request.Request(url, headers={"Range": f"bytes={a}-{b}"}), timeout=90).read()
        except Exception:
            time.sleep(2 * (attempt + 1))
    raise RuntimeError(f"khong tai duoc {url} {a}")


def filtered(url, keep, workers=3):
    """Doc file CSV lon theo doan; dong bi cat giua 2 doan duoc noi lai"""
    n = size(url)
    out, edges = [], {}

    def work(i):
        data = part(url, i * CHUNK, min(n, (i + 1) * CHUNK) - 1)
        lines = data.split(b"\n")
        edges[i] = (lines[0], lines[-1]) if len(lines) > 1 else (data, None)
        return [x for x in lines[1:-1] if keep(x)]

    count = (n + CHUNK - 1) // CHUNK
    with ThreadPoolExecutor(workers) as pool:
        for rows in pool.map(work, range(count)):
            out += rows
    carry = b""
    for i in range(count):
        first, last = edges[i]
        carry += first
        if last is not None:
            if keep(carry):
                out.append(carry)
            carry = last
    if carry and keep(carry):
        out.append(carry)
    return out


def main():
    META.mkdir(parents=True, exist_ok=True)
    wanted = ["bed", "toilet", "sink"]
    if not all((META / f"coco_{n}.json").exists() for n in wanted):
        url = "http://images.cocodataset.org/annotations/annotations_trainval2017.zip"
        n = size(url)
        with ThreadPoolExecutor(3) as pool:
            data = b"".join(pool.map(lambda a: part(url, a, min(n, a + CHUNK) - 1), range(0, n, CHUNK)))
        rows = {n: [] for n in wanted}
        with zipfile.ZipFile(io.BytesIO(data)) as z:
            for split in ("train2017", "val2017"):
                d = json.loads(z.read(f"annotations/instances_{split}.json"))
                cats = {c["id"]: c["name"] for c in d["categories"] if c["name"] in wanted}
                lic = {x["id"]: x for x in d["licenses"]}
                img = {x["id"]: x for x in d["images"]}
                for a in d["annotations"]:
                    if a["category_id"] in cats and not a["iscrowd"]:
                        m = img[a["image_id"]]
                        rows[cats[a["category_id"]]].append({"id": m["id"], "url": m["coco_url"], "source": m["flickr_url"], "w": m["width"], "h": m["height"],
                                     "license": lic[m["license"]]["name"], "license_url": lic[m["license"]]["url"], "box": a["bbox"]})
        for name, found in rows.items():
            path = META / f"coco_{name}.json"
            if not path.exists():
                path.write_text(json.dumps(found), "utf-8")
            print("COCO", name, len(found), "khung", flush=True)
    for split in ("validation", "test", "train"):
        path = META / f"oi_{split}.json"
        if path.exists():
            continue
        boxes = [x.decode().strip().split(",") for x in filtered(BOXES[split], lambda x: any(c in x for c in CLASSES))]
        ids = {b[0].encode() for b in boxes}
        images = [x.decode("utf-8", "replace") for x in filtered(IMAGES[split], lambda x: x[:16] in ids)]
        path.write_text(json.dumps({"boxes": boxes, "images": images}), "utf-8")
        print("Open Images", split, len(boxes), "khung", len(images), "anh", flush=True)


if __name__ == "__main__":
    main()

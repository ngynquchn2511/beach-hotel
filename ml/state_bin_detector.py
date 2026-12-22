"""
Mo hinh tim thung rac (1 lop) - COCO khong co lop nay nen phai tu huan luyen: tinh chinh YOLO11n tren khung cua Open Images.
Anh nen (khong co thung) lay tu anh phong ngu / nha ve sinh de mo hinh khong nhan nham do dac trong phong.
Test = anh trong bin/testset.json + anh phong trong room/testset.json (dem nhan nham), khong dung khi train.
Chay:  ml/.venv/Scripts/python ml/state_bin_detector.py [epochs]
Ra:    ml/runs/state/room-bin-detector.onnx, ml/reports/state-bin-detector.json
"""
import json
import random
import shutil
import sys
from pathlib import Path

ML = Path(__file__).resolve().parent
ROOT = ML / "data" / "state"
SIZE = 320


def boxes():
    out = {}
    for f in (ROOT / "meta").glob("oi_*.json"):
        for b in json.loads(f.read_text("utf-8"))["boxes"]:
            if b[2] == "/m/0bjyj5" and b[10] != "1":
                x1, x2, y1, y2 = map(float, b[4:8])
                out.setdefault("oi" + b[0], []).append(((x1 + x2) / 2, (y1 + y2) / 2, x2 - x1, y2 - y1))
    return out


def main():
    from state_light import light
    threads = light()
    import torch
    from ultralytics import YOLO
    torch.set_num_threads(threads)
    epochs = int(sys.argv[1]) if len(sys.argv) > 1 else 12
    data = ROOT / "bin" / "detect"
    shutil.rmtree(data, ignore_errors=True)
    held = set(json.loads((ROOT / "bin" / "testset.json").read_text("utf-8")))
    ann = boxes()
    pos = sorted(p.stem for p in (ROOT / "bin" / "full").glob("*.jpg") if p.stem in ann)
    rest = [i for i in pos if i not in held]
    random.Random(3).shuffle(rest)
    cut = round(len(rest) * .85)
    room_held = json.loads((ROOT / "room" / "testset.json").read_text("utf-8"))
    neg = sorted(p for k in ("room", "toilet") for p in (ROOT / k / "crops").glob("*.jpg") if p.stem not in room_held and p.stem not in ann)
    random.Random(3).shuffle(neg)
    sets = {"train": ([ROOT / "bin" / "full" / (i + ".jpg") for i in rest[:cut]], neg[:220]),
            "val": ([ROOT / "bin" / "full" / (i + ".jpg") for i in rest[cut:]], neg[220:260]),
            "test": ([ROOT / "bin" / "full" / (i + ".jpg") for i in pos if i in held], [])}
    for s, (p, n) in sets.items():
        for k in ("images", "labels"):
            (data / k / s).mkdir(parents=True)
        for f in p + n:
            shutil.copy(f, data / "images" / s / f.name)
            (data / "labels" / s / (f.stem + ".txt")).write_text("\n".join("0 %.5f %.5f %.5f %.5f" % b for b in ann[f.stem]) if f in p else "")
    (data / "data.yaml").write_text(f"path: {data.as_posix()}\ntrain: images/train\nval: images/val\ntest: images/test\nnames:\n  0: thung_rac\n")
    YOLO(str(ML / "runs" / "export" / "yolo11n.pt")).train(data=str(data / "data.yaml"), epochs=epochs, imgsz=SIZE, batch=8, freeze=10, workers=0,
        device="cpu", optimizer="AdamW", lr0=0.001, patience=8, seed=3, project=str(ML / "runs" / "state"), name="bin-detector", exist_ok=True, plots=False, verbose=False)
    best = YOLO(str(ML / "runs" / "state" / "bin-detector" / "weights" / "best.pt"))
    m = best.val(data=str(data / "data.yaml"), split="test", imgsz=SIZE, device="cpu", workers=0, plots=False, verbose=False)
    rooms = [str(ROOT / "room" / "crops" / (i + ".jpg")) for i in room_held]
    seen = sum(len(r.boxes) > 0 for s in range(0, len(rooms), 8) for r in best.predict(rooms[s:s + 8], imgsz=SIZE, conf=0.4, verbose=False))
    report = {"model": f"YOLO11n {SIZE}px, 1 lop thung_rac", "train": {k: [len(a), len(b)] for k, (a, b) in sets.items()},
              "test_mAP50": round(float(m.box.map50), 3), "test_mAP50_95": round(float(m.box.map), 3), "test_precision": round(float(m.box.mp), 3),
              "test_recall": round(float(m.box.mr), 3), "room_photos": len(rooms), "room_photos_with_bin_found_conf40": seen}
    shutil.copy(best.export(format="onnx", imgsz=SIZE, opset=17, simplify=True, dynamic=False), ML / "runs" / "state" / "room-bin-detector.onnx")
    (ML / "reports" / "state-bin-detector.json").write_text(json.dumps(report, indent=1), "utf-8")
    print(json.dumps(report, indent=1))


if __name__ == "__main__":
    main()

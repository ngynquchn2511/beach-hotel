"""
Xuat mo hinh nhan dien vat the YOLO11n (huan luyen san tren COCO, 80 lop: giuong, bon cau, bon rua, TV, ghe, chai, coc, nguoi...)
sang ONNX de ung dung Java chay bang ONNX Runtime.

Chay:  ml/.venv/Scripts/python ml/export_detector.py
Ket qua: src/main/resources/models/room-detector.onnx (dong goi trong jar, khong can cai them gi khi chay app)
"""
import shutil
from pathlib import Path

from ultralytics import YOLO

ROOT = Path(__file__).resolve().parent
OUT = ROOT.parent / "src" / "main" / "resources" / "models" / "room-detector.onnx"


def main():
    work = ROOT / "runs" / "export"
    work.mkdir(parents=True, exist_ok=True)
    model = YOLO(str(work / "yolo11n.pt"))  # tu tai trong lan dau
    onnx = model.export(format="onnx", imgsz=640, opset=17, simplify=True, dynamic=False)
    OUT.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy(onnx, OUT)
    print("Da xuat:", OUT, round(OUT.stat().st_size / 1e6, 1), "MB")


if __name__ == "__main__":
    main()

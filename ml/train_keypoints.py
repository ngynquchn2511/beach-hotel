"""
Huan luyen mo hinh diem moc (YOLO11n-pose) cho do vat phong khach san roi xuat ONNX cho ung dung Java.

Chay (sau labelstudio_to_yolo.py):
  ml/.venv/Scripts/python ml/train_keypoints.py                       # mac dinh 150 epoch, anh 640
  ml/.venv/Scripts/python ml/train_keypoints.py --epochs 30 --imgsz 480
May khong co GPU thi train rat cham -> nen dung Google Colab (GPU mien phi), xem ml/README.md.

Ket qua:
  ml/runs/pose/room-keypoints/weights/best.pt   (trong so tot nhat)
  ml/models/room-keypoints.onnx                 (ung dung Java tu nap file nay, khoi dong lai app la dung)
In ra cac chi so tren tap kiem tra: mAP50 / mAP50-95 cua khung va cua diem moc (OKS).
"""
import argparse
import shutil
from pathlib import Path

from ultralytics import YOLO

ROOT = Path(__file__).resolve().parent


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--data", default=str(ROOT / "data" / "room-keypoints" / "data.yaml"))
    ap.add_argument("--epochs", type=int, default=150)
    ap.add_argument("--imgsz", type=int, default=640)
    ap.add_argument("--batch", type=int, default=16)
    ap.add_argument("--base", default=str(ROOT / "runs" / "yolo11n-pose.pt"), help="Mo hinh khoi dau (huan luyen san) de fine-tune")
    ap.add_argument("--name", default="room-keypoints")
    ap.add_argument("--out", default=str(ROOT / "models" / "room-keypoints.onnx"))
    ap.add_argument("--device", default=None, help="vd 0 (GPU dau tien) hoac cpu")
    args = ap.parse_args()

    model = YOLO(args.base)
    model.train(data=args.data, epochs=args.epochs, imgsz=args.imgsz, batch=args.batch, device=args.device,
                project=str(ROOT / "runs" / "pose"), name=args.name, exist_ok=True,
                # Anh phong: khong lat doc, xoay it (goc chan / goi la thu ta can do), giu mau that
                fliplr=0.5, flipud=0.0, degrees=2.0, hsv_h=0.01, mosaic=0.5, patience=40)
    best = ROOT / "runs" / "pose" / args.name / "weights" / "best.pt"
    trained = YOLO(str(best))
    metrics = trained.val(data=args.data, imgsz=args.imgsz, device=args.device,
                          project=str(ROOT / "runs" / "pose"), name=args.name + "-val", exist_ok=True)
    print(f"Khung  mAP50={metrics.box.map50:.3f}  mAP50-95={metrics.box.map:.3f}")
    print(f"Diem moc (OKS) mAP50={metrics.pose.map50:.3f}  mAP50-95={metrics.pose.map:.3f}")
    onnx = trained.export(format="onnx", imgsz=args.imgsz, opset=17, simplify=True, dynamic=False)
    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy(onnx, out)
    print("Da xuat mo hinh cho ung dung:", out)


if __name__ == "__main__":
    main()

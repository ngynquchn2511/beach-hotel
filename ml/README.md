# Deep learning kiểm ảnh phòng

Hệ thống chấm ảnh phòng dùng **hai lớp AI kết hợp**:

| Lớp | Mô hình | Làm gì | Trạng thái |
|---|---|---|---|
| Deep learning (thị giác máy tính) | **YOLO11n** nhận diện vật thể, đã huấn luyện sẵn trên COCO (80 lớp) | Thấy giường / bồn cầu / bồn rửa chưa; ảnh có người không (có thì xóa ảnh ngay, không gửi đi đâu); còn chai, cốc, túi xách của khách cũ không | **Đang chạy** (file `src/main/resources/models/room-detector.onnx`, đóng gói trong jar) |
| Deep learning (điểm mốc) | **YOLO11n-pose** tự huấn luyện trên ảnh phòng thật | Tìm 4 góc của chăn gấp, gối, khăn, đệm → đo góc / khoảng cách → luật chấm | **Có sẵn quy trình**. Cần ảnh thật đã gán nhãn để train, xong đặt file vào `ml/models/room-keypoints.onnx` |
| AI ngôn ngữ đa phương thức | Claude | Vết bẩn, rác, tóc, thiếu đồ, đánh giá tổng thể | Đang chạy (cần `ANTHROPIC_API_KEY`) |

Mô hình chạy **ngay trong ứng dụng Java** bằng ONNX Runtime (CPU, khoảng 100–300 ms một ảnh), không cần máy chủ Python.
Python chỉ dùng để huấn luyện và xuất mô hình.

## Luật chấm từ điểm mốc (`RoomGeometryRules.java`)

Mỗi đồ vật có 4 điểm mốc, theo thứ tự nhìn từ máy ảnh: **0 trên-trái, 1 trên-phải, 2 dưới-phải, 3 dưới-trái**.

| Mã | Luật | Cách đo | Ngưỡng mặc định |
|---|---|---|---|
| `CHAN_DEU` | Chăn gấp đều | Góc giữa mép trên (0→1) và mép gấp (3→2) của phần chăn gấp | lệch ≤ **3°** |
| `CHAN_THANG` | Chăn thẳng với giường | Góc giữa mép gấp và mép cuối đệm | lệch ≤ **3°** |
| `GOI_CAN` | Gối cân hai bên | Trục giữa giường = nối trung điểm mép trên và mép dưới đệm; hai gối phải cách trục như nhau và ngang hàng | lệch ≤ **5% bề rộng giường** |
| `KHAN_VUONG` | Khăn gấp vuông | Các cạnh đối của khăn phải song song | lệch ≤ **5°** |

Ngưỡng chỉnh trong `application.properties` (`app.ai.vision.blanket-deg`, `pillow-pct`, `towel-deg`).
Luật nào không đạt thì thành **«Việc cần làm lại»**, có khoanh vùng trên ảnh. Kết luận chuyển thành «Có lỗi», điểm tối đa 79 (dưới ngưỡng tự duyệt).
Điểm mốc bị che (độ hiện < 0,5) thì bỏ qua đồ vật đó, không kết luận bừa.

**Chụp ảnh:** đứng ở chân giường, chụp chính diện, thấy cả đệm. Chụp quá nghiêng thì các đường song song bị hội tụ, số đo kém chính xác.

## Huấn luyện mô hình điểm mốc

### 1. Cài môi trường (một lần)

```powershell
python -m venv ml/.venv
ml/.venv/Scripts/python -m pip install torch torchvision --index-url https://download.pytorch.org/whl/cpu
ml/.venv/Scripts/python -m pip install -r ml/requirements.txt
```

### 2. Thu thập ảnh

- Khoảng **1000 ảnh phòng thật**, gồm cả phòng đạt và phòng lỗi (chăn gấp lệch, gối lệch, khăn gấp xấu), nhiều loại phòng, nhiều góc chụp, nhiều điều kiện ánh sáng.
- Ảnh nhân viên buồng phòng chụp trong app nằm ở `uploads/housekeeping/` và dùng lại được (ảnh có người đã bị xóa tự động).
- Không cần chia ảnh «sạch / bẩn» khi gán nhãn: mô hình chỉ học **vị trí điểm mốc**, còn đạt hay lỗi là do luật đo quyết định.

### 3. Gán nhãn bằng Label Studio

```powershell
ml/.venv/Scripts/python -m pip install label-studio
ml/.venv/Scripts/label-studio start
```

- Tạo project, vào **Settings → Labeling Interface → Code**, dán nội dung `ml/label-studio/room-keypoints.xml`.
- Với mỗi ảnh: vẽ **khung** cho từng đồ vật (`chan`, `goi`, `khan`, `dem`), rồi chấm **4 góc** của nó bằng `tren_trai`, `tren_phai`, `duoi_phai`, `duoi_trai`. Góc bị che thì bỏ qua.
- **Export → JSON**.

### 4. Chuyển sang định dạng YOLO-pose

```powershell
ml/.venv/Scripts/python ml/labelstudio_to_yolo.py --json export.json --images <thư mục ảnh gốc>
```

Script ghép mỗi khung với 4 góc nằm trong khung đó, chia 80% train / 20% val, rồi tạo `ml/data/room-keypoints/data.yaml`.

### 5. Huấn luyện + xuất ONNX

```powershell
ml/.venv/Scripts/python ml/train_keypoints.py --epochs 150
```

- Fine-tune từ `yolo11n-pose.pt` (đã huấn luyện sẵn), in ra **mAP50 / mAP50-95** của khung và của điểm mốc (OKS) trên tập kiểm tra.
- Xuất `ml/models/room-keypoints.onnx`. **Khởi động lại app** là ứng dụng tự nạp mô hình và bật các luật chăn / gối / khăn.
- Máy không có GPU thì train 1000 ảnh mất nhiều giờ. Nên dùng **Google Colab** (GPU miễn phí): tải thư mục `ml/` và `ml/data/room-keypoints/` lên, chạy `pip install ultralytics`, rồi `python ml/train_keypoints.py --device 0`, tải `room-keypoints.onnx` về.

### Chạy thử khi chưa có ảnh thật

```powershell
ml/.venv/Scripts/python ml/make_synthetic.py --n 400
ml/.venv/Scripts/python ml/labelstudio_to_yolo.py --json ml/data/synthetic/labelstudio.json --images ml/data/synthetic/images
ml/.venv/Scripts/python ml/train_keypoints.py --epochs 30 --imgsz 320 --device cpu --name synthetic --out ml/runs/synthetic.onnx
```

Lệnh trên vẽ ảnh giường **tổng hợp** kèm nhãn dạng Label Studio để kiểm tra trọn quy trình. Mô hình học từ ảnh tổng hợp chỉ dùng cho test
(`src/test/resources/vision/synthetic-keypoints.onnx`), **không dùng để chấm phòng thật**.
Mô hình này đạt mAP50-95 điểm mốc 0,993 trên tập kiểm tra tổng hợp, nhưng trên ảnh mẫu chăn xéo khoảng 10° chỉ đo ra 2,7°.
Nghĩa là con số mAP cao chưa đủ: góc nhỏ đòi hỏi điểm mốc rất chính xác, cần nhiều ảnh lỗi thật và train lâu hơn, rồi kiểm lại bằng ảnh đã đo tay.

## Mô hình nhận diện vật thể

```powershell
ml/.venv/Scripts/python ml/export_detector.py
```

Lệnh này tải `yolo11n.pt` rồi xuất `src/main/resources/models/room-detector.onnx`, đã có sẵn trong repo.

## Ghi chú

- Java dùng ONNX Runtime **1.18.0**: bản mới hơn (1.22) lỗi nạp DLL trên Windows với JDK 21 (thư viện C++ đi kèm JDK cũ).
- Trọng số YOLO của Ultralytics theo giấy phép **AGPL-3.0**: dùng cho đồ án / học tập thì được; dùng thương mại cần giấy phép riêng của Ultralytics.
- Tắt deep learning: `AI_VISION_ENABLED=false`. Đổi đường dẫn mô hình: `AI_VISION_DETECTOR`, `AI_VISION_KEYPOINTS`.

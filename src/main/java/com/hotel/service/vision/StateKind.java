package com.hotel.service.vision;

/**
 * Cac trang thai phong do mo hinh tu huan luyen cham (ml/state_train.py), chay tren may khong can mang.
 * Moi loai 1 file models/room-<file>-state.onnx; thieu file thi loai do tu bo qua.
 */
public enum StateKind {
    BED("GIUONG_GON", "bed", "bed", "bua", 0.10, "Giường gọn gàng", "giường gọn", "bừa",
            "Giường gọn, chăn ga phẳng", "Giường chưa gọn: trải lại chăn ga, xếp gối, dọn đồ trên giường"),
    ROOM("PHONG_GON", "room", null, "bua", 0, "Phòng gọn gàng", "phòng gọn", "bừa",
            "Phòng gọn, không thấy đồ bừa", "Phòng còn bừa: dọn đồ trên sàn, bàn ghế"),
    BIN("THUNG_RAC", "bin", "thung_rac", "day", 0.015, "Thùng rác sạch", null, "còn rác",
            null, "Thùng rác còn rác: đổ rác, thay túi mới"),
    TOILET("BON_CAU", "toilet", "toilet", "ban", 0.05, "Bồn cầu sạch", null, "bẩn",
            null, "Bồn cầu chưa sạch: cọ lại bồn cầu, dọn quanh bồn");

    public final String code;
    public final String file;
    /** Lop vat the can cat ra de cham; null = cham ca khung hinh phong (anh co giuong) */
    public final String object;
    public final String badClass;
    /** Vat nho hon ty le nay cua anh thi khong du ro de cham */
    public final double minArea;
    public final String label;
    /** null = chi canh bao: mo hinh con bo sot nhieu (ml/README.md) nen "khong thay ban" KHONG duoc coi la sach */
    public final String goodWord;
    public final String badWord;
    public final String okText;
    public final String fixText;

    StateKind(String code, String file, String object, String badClass, double minArea, String label, String goodWord, String badWord,
              String okText, String fixText) {
        this.code = code;
        this.file = file;
        this.object = object;
        this.badClass = badClass;
        this.minArea = minArea;
        this.label = label;
        this.goodWord = goodWord;
        this.badWord = badWord;
        this.okText = okText;
        this.fixText = fixText;
    }

    public static StateKind of(String code) {
        for (StateKind k : values()) {
            if (k.code.equals(code)) {
                return k;
            }
        }
        return null;
    }
}

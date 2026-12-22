package com.hotel.service.vision;

import java.util.List;

/** Mo hinh deep learning cham anh phong (tach interface de test thay bang ban gia) */
public interface RoomVision {

    boolean active();

    boolean keypointsActive();

    /** null neu mo hinh tat / khong co anh */
    VisionReport analyze(List<byte[]> images);

    /**
     * Cham DAT / KHONG DAT bang mo hinh trang thai tu huan luyen (StateKind), ghi them vao r.
     * Chi goi khi AI ngon ngu khong cham duoc (mat mang, het han muc): co mang thi sach hay ban do AI ngon ngu cham.
     */
    default VisionReport judgeStates(List<byte[]> images, VisionReport r) {
        return r;
    }
}

package com.hotel.service.vision;

import java.util.List;

/** Mo hinh deep learning cham anh phong (tach interface de test thay bang ban gia) */
public interface RoomVision {

    boolean active();

    boolean keypointsActive();

    /** null neu mo hinh tat / khong co anh */
    VisionReport analyze(List<byte[]> images);
}

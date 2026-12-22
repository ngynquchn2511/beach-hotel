package com.hotel.service.vision;

import java.awt.image.BufferedImage;

/**
 * 1 mo hinh phan loai trang thai (StateKind). Cat vung vat the (them le nhu luc train), tra xac suat KHONG DAT.
 * Nguong nam trong metadata "threshold" cua file ONNX - chon tren tap val luc huan luyen.
 */
record StateClassifier(StateKind kind, YoloOnnx model, int badIndex, double threshold) {

    static final double MARGIN = 0.08;

    static StateClassifier of(StateKind kind, YoloOnnx model) {
        int i = model.names().indexOf(kind.badClass);
        if (i < 0 || !"classify".equals(model.task())) {
            throw new IllegalArgumentException("mo hinh " + kind.file + " khong co lop " + kind.badClass + ": " + model.names());
        }
        return new StateClassifier(kind, model, i, model.threshold());
    }

    /** r: khung vat the theo pixel anh; null = ca anh */
    VisionReport.Rule judge(BufferedImage img, YoloOnnx.Raw r, int photo) throws ai.onnxruntime.OrtException {
        int w = img.getWidth(), h = img.getHeight();
        double x = 0, y = 0, bw = w, bh = h, m = 0;
        if (r != null) {
            x = r.x();
            y = r.y();
            bw = r.w();
            bh = r.h();
            m = MARGIN;
        }
        int x1 = (int) Math.max(0, x - bw * m), y1 = (int) Math.max(0, y - bh * m);
        int x2 = (int) Math.min(w, x + bw * (1 + m)), y2 = (int) Math.min(h, y + bh * (1 + m));
        double bad = model.classify(img.getSubimage(x1, y1, Math.max(1, x2 - x1), Math.max(1, y2 - y1)))[badIndex];
        boolean pass = bad < threshold;
        return new VisionReport.Rule(kind.code, kind.label, pass, Math.round(bad * 100), Math.round(threshold * 100), "%",
                (pass ? kind.okText : kind.fixText) + " (ảnh " + photo + ")", photo,
                RoomGeometryRules.norm(x, w), RoomGeometryRules.norm(y, h), RoomGeometryRules.norm(bw, w), RoomGeometryRules.norm(bh, h));
    }
}

package com.hotel.service.vision;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Service;

import jakarta.annotation.PreDestroy;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Deep learning cho kiem anh phong, chay ngay trong ung dung (ONNX Runtime, CPU):
 *  1. Nhan dien vat the: YOLO11n huan luyen san (COCO) - thay giuong / bon cau / bon rua chua, anh co nguoi khong,
 *     con chai / coc / tui xach cua khach cu khong. File: app.ai.vision.detector (mac dinh dong goi trong jar).
 *  2. Diem moc (keypoint): mo hinh YOLO-pose tu huan luyen tren anh phong that (ml/README.md) - do goc chan, do can goi,
 *     do vuong khan (RoomGeometryRules). File: app.ai.vision.keypoints; chua co file thi buoc nay tu bo qua.
 *  3. Trang thai (tu huan luyen, ml/state_train.py), CHI chay khi AI ngon ngu khong cham duoc (judgeStates): giuong, ca phong, thung rac, bon cau DAT hay KHONG DAT (StateKind);
 *     thung rac tim bang mo hinh phat hien tu huan luyen rieng (COCO khong co lop nay). Thu muc: app.ai.vision.states.
 * Nap mo hinh luc dung lan dau; nap loi thi tat (log canh bao), kiem anh van chay bang AI ngon ngu nhu cu.
 */
@Slf4j
@Service
public class RoomVisionService implements RoomVision {

    private final ResourceLoader loader;
    private final boolean enabled;
    private final String detectorPath;
    private final String keypointPath;
    private final float minScore;
    private final RoomGeometryRules.Limits limits;

    private volatile boolean loaded;
    private YoloOnnx detector;
    private YoloOnnx keypoints;
    private YoloOnnx binDetector;
    private final java.util.Map<StateKind, StateClassifier> states = new java.util.EnumMap<>(StateKind.class);

    // Thu muc chua mo hinh trang thai + mo hinh tim thung rac; de trong = tat
    @Value("${app.ai.vision.states:classpath:models/}")
    private String statesDir = "classpath:models/";

    // Giuong chiem gan het anh thi khong thay phong -> khong cham "phong gon"
    private static final double ROOM_MAX_BED = 0.55;
    // Thung rac trong phong khong the to hon the nay; mo hinh doi khi nham ca chiec giuong thanh thung rac
    private static final double BIN_MAX_AREA = 0.35;

    public RoomVisionService(ResourceLoader loader,
                             @Value("${app.ai.vision.enabled:true}") boolean enabled,
                             @Value("${app.ai.vision.detector:classpath:models/room-detector.onnx}") String detectorPath,
                             @Value("${app.ai.vision.keypoints:file:ml/models/room-keypoints.onnx}") String keypointPath,
                             @Value("${app.ai.vision.min-score:0.35}") float minScore,
                             @Value("${app.ai.vision.blanket-deg:3}") double blanketDeg,
                             @Value("${app.ai.vision.pillow-pct:5}") double pillowPct,
                             @Value("${app.ai.vision.towel-deg:5}") double towelDeg) {
        this.loader = loader;
        this.enabled = enabled;
        this.detectorPath = detectorPath;
        this.keypointPath = keypointPath;
        this.minScore = minScore;
        this.limits = new RoomGeometryRules.Limits(blanketDeg, pillowPct, towelDeg);
    }

    private synchronized void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        if (!enabled) {
            return;
        }
        detector = open(detectorPath, "nhan dien vat the");
        keypoints = open(keypointPath, "diem moc");
        if (keypoints != null && keypoints.keypoints() < 4) {
            log.warn("Mo hinh diem moc {} co {} diem moc / doi tuong, can 4 - bo qua", keypointPath, keypoints.keypoints());
            keypoints = null;
        }
        if (detector == null || statesDir == null || statesDir.isBlank()) {
            return;
        }
        String dir = statesDir.endsWith("/") ? statesDir : statesDir + "/";
        for (StateKind k : StateKind.values()) {
            YoloOnnx m = open(dir + "room-" + k.file + "-state.onnx", "trang thai " + k.code);
            if (m == null) {
                continue;
            }
            try {
                states.put(k, StateClassifier.of(k, m));
            } catch (IllegalArgumentException e) {
                log.warn("Deep learning: {} - bo qua", e.getMessage());
            }
        }
        if (states.containsKey(StateKind.BIN)) {
            binDetector = open(dir + "room-bin-detector.onnx", "tim thung rac");
        }
    }

    // Cham trang thai tung vat to nhat trong anh; anh co giuong va thay duoc phong thi cham ca phong
    private void judge(BufferedImage img, List<YoloOnnx.Raw> found, int photo, List<VisionReport.Rule> out) throws ai.onnxruntime.OrtException {
        double area = (double) img.getWidth() * img.getHeight();
        for (StateClassifier c : states.values()) {
            StateKind k = c.kind();
            YoloOnnx.Raw r = found.stream().filter(o -> o.label().equals(k.object == null ? "bed" : k.object))
                    .max(java.util.Comparator.comparingDouble(YoloOnnx.Raw::area)).orElse(null);
            if (r == null || r.area() < k.minArea * area || (k.object == null && r.area() > ROOM_MAX_BED * area)) {
                continue;
            }
            VisionReport.Rule rule = c.judge(img, k.object == null ? null : r, photo);
            if (!rule.pass() || k.goodWord != null) {
                out.add(rule);
            }
        }
    }

    private YoloOnnx open(String path, String what) {
        if (path == null || path.isBlank()) {
            return null;
        }
        Resource res = loader.getResource(path);
        if (!res.exists()) {
            log.info("Deep learning: chua co mo hinh {} ({})", what, path);
            return null;
        }
        try (InputStream in = res.getInputStream()) {
            YoloOnnx m = new YoloOnnx(in.readAllBytes());
            log.info("Deep learning: da nap mo hinh {} ({}, {} lop, {} diem moc)", what, path, m.names().size(), m.keypoints());
            return m;
        } catch (Exception | UnsatisfiedLinkError e) {
            log.warn("Deep learning: khong nap duoc mo hinh {} ({}) - {}", what, path, e.getMessage());
            return null;
        }
    }

    @Override
    public boolean active() {
        load();
        return detector != null || keypoints != null;
    }

    public boolean detectorActive() {
        load();
        return detector != null;
    }

    @Override
    public boolean keypointsActive() {
        load();
        return keypoints != null;
    }

    @Override
    public VisionReport analyze(List<byte[]> images) {
        if (!active() || images == null || images.isEmpty()) {
            return null;
        }
        long t0 = System.currentTimeMillis();
        List<VisionReport.Det> dets = new ArrayList<>();
        List<RoomGeometryRules.Obj> objs = new ArrayList<>();
        int photo = 0;
        for (byte[] bytes : images) {
            photo++;
            BufferedImage img;
            try {
                img = ImageIO.read(new ByteArrayInputStream(bytes));
            } catch (Exception e) {
                img = null;
            }
            if (img == null) {
                continue;
            }
            int w = img.getWidth(), h = img.getHeight();
            try {
                if (detector != null) {
                    List<YoloOnnx.Raw> found = detector.run(img, minScore, 0.5f);
                    for (YoloOnnx.Raw r : found) {
                        if (VisionReport.roomLabel(r.label())) {
                            dets.add(det(r, photo, w, h));
                        }
                    }
                }
                if (keypoints != null) {
                    for (YoloOnnx.Raw r : keypoints.run(img, minScore, 0.5f)) {
                        dets.add(det(r, photo, w, h));
                        List<RoomGeometryRules.Point> ps = new ArrayList<>();
                        for (int k = 0; k + 2 < r.kpts().length; k += 3) {
                            ps.add(new RoomGeometryRules.Point(r.kpts()[k], r.kpts()[k + 1], r.kpts()[k + 2]));
                        }
                        objs.add(new RoomGeometryRules.Obj(r.label(), r.score(), photo, r.x(), r.y(), r.w(), r.h(), ps, w, h));
                    }
                }
            } catch (Exception e) {
                log.warn("Deep learning: loi khi chay mo hinh tren anh {} - {}", photo, e.getMessage());
            }
        }
        List<VisionReport.Rule> rules = keypoints == null ? List.of() : RoomGeometryRules.evaluate(objs, limits);
        String models = (detector != null ? "YOLO11n (COCO)" : "") + (detector != null && keypoints != null ? " + " : "")
                + (keypoints != null ? "YOLO-pose phòng" : "");
        return new VisionReport(models, System.currentTimeMillis() - t0, keypoints != null, dets, rules);
    }

    @Override
    public VisionReport judgeStates(List<byte[]> images, VisionReport r) {
        if (!active() || r == null || states.isEmpty()) {
            return r;
        }
        long t0 = System.currentTimeMillis();
        List<VisionReport.Det> dets = new ArrayList<>(r.detections());
        List<VisionReport.Rule> rules = new ArrayList<>(r.rules());
        int photo = 0;
        for (byte[] bytes : images) {
            photo++;
            try {
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
                if (img == null) {
                    continue;
                }
                List<YoloOnnx.Raw> found = new ArrayList<>(detector.run(img, minScore, 0.5f));
                if (binDetector != null) {
                    for (YoloOnnx.Raw b : binDetector.run(img, 0.4f, 0.5f)) {
                        if (b.area() > BIN_MAX_AREA * img.getWidth() * img.getHeight()) {
                            continue;
                        }
                        dets.add(det(b, photo, img.getWidth(), img.getHeight()));
                        found.add(b);
                    }
                }
                judge(img, found, photo, rules);
            } catch (Exception e) {
                log.warn("Deep learning: loi khi cham trang thai anh {} - {}", photo, e.getMessage());
            }
        }
        return new VisionReport(r.models() + " + trạng thái (tự huấn luyện)", r.millis() + System.currentTimeMillis() - t0, r.keypointModel(), dets, rules);
    }

    private static VisionReport.Det det(YoloOnnx.Raw r, int photo, int w, int h) {
        return new VisionReport.Det(r.label(), Math.round(r.score() * 100), photo,
                RoomGeometryRules.norm(r.x(), w), RoomGeometryRules.norm(r.y(), h), RoomGeometryRules.norm(r.w(), w), RoomGeometryRules.norm(r.h(), h));
    }

    @PreDestroy
    void close() {
        List<YoloOnnx> all = new ArrayList<>(java.util.Arrays.asList(detector, keypoints, binDetector));
        states.values().forEach(s -> all.add(s.model()));
        for (YoloOnnx m : all) {
            if (m != null) {
                try {
                    m.close();
                } catch (Exception ignored) {
                    // dang tat ung dung
                }
            }
        }
    }
}

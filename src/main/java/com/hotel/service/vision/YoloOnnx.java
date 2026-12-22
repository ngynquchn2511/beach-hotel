package com.hotel.service.vision;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.TensorInfo;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chay 1 mo hinh YOLO (Ultralytics, xuat ONNX) ngay trong JVM bang ONNX Runtime - khong can may chu Python.
 * Ho tro 2 loai dau ra:
 *  - nhan dien vat the (detect): [1, 4 + nc, N]          4 = cx, cy, w, h (pixel anh dau vao 640)
 *  - diem moc (pose / keypoint):  [1, 4 + nc + nk*3, N]   moi diem moc: x, y, do hien (0-1)
 * Ten lop (names) va so diem moc (kpt_shape) doc tu metadata Ultralytics ghi trong file ONNX.
 */
public final class YoloOnnx implements AutoCloseable {

    /** 1 doi tuong tim duoc, toa do theo PIXEL ANH GOC (khong phai 640) */
    public record Raw(int cls, String label, float score, float x, float y, float w, float h, float[] kpts) {
        public float area() {
            return w * h;
        }
    }

    /** Thong tin co dan anh goc vao khung vuong (letterbox) de doi toa do nguoc lai */
    record Letterbox(float scale, float padX, float padY, int srcW, int srcH) {
    }

    private final OrtEnvironment env;
    private final OrtSession session;
    private final String inputName;
    private final int size;
    private final List<String> names;
    private final int keypoints;
    private final String task;
    private final double threshold;

    public YoloOnnx(byte[] model) throws OrtException {
        env = OrtEnvironment.getEnvironment();
        OrtSession.SessionOptions opt = new OrtSession.SessionOptions();
        opt.setIntraOpNumThreads(Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2)));
        session = env.createSession(model, opt);
        inputName = session.getInputNames().iterator().next();
        long[] shape = ((TensorInfo) session.getInputInfo().get(inputName).getInfo()).getShape();
        size = shape.length == 4 && shape[3] > 0 ? (int) shape[3] : 640;
        Map<String, String> meta = session.getMetadata().getCustomMetadata();
        names = parseNames(meta.get("names"));
        keypoints = parseKeypoints(meta.get("kpt_shape"));
        task = meta.getOrDefault("task", keypoints > 0 ? "pose" : "detect");
        threshold = parseThreshold(meta.get("threshold"));
    }

    private static double parseThreshold(String s) {
        try {
            double v = s == null ? 0.5 : Double.parseDouble(s.trim());
            return v > 0 && v < 1 ? v : 0.5;
        } catch (NumberFormatException e) {
            return 0.5;
        }
    }

    /** Nguong KHONG DAT ghi trong metadata luc huan luyen (mac dinh 0.5) */
    public double threshold() {
        return threshold;
    }

    public List<String> names() {
        return names;
    }

    public int keypoints() {
        return keypoints;
    }

    public String task() {
        return task;
    }

    public int inputSize() {
        return size;
    }

    /** Chay mo hinh tren 1 anh; giu doi tuong co diem >= minScore, loc trung bang NMS theo tung lop */
    public List<Raw> run(BufferedImage image, float minScore, float iou) throws OrtException {
        Letterbox lb = letterbox(image.getWidth(), image.getHeight(), size);
        float[] input = toTensor(image, lb, size);
        try (OnnxTensor t = OnnxTensor.createTensor(env, FloatBuffer.wrap(input), new long[]{1, 3, size, size});
             OrtSession.Result r = session.run(Map.of(inputName, t))) {
            OnnxTensor out = (OnnxTensor) r.get(0);
            long[] s = out.getInfo().getShape();
            FloatBuffer buf = out.getFloatBuffer();
            float[] data = new float[buf.remaining()];
            buf.get(data);
            return nms(decode(data, (int) s[1], (int) s[2], Math.max(1, names.size()), keypoints, minScore, lb, names), iou);
        }
    }

    /** Mo hinh phan loai (task classify): xac suat tung lop, theo thu tu names() */
    public float[] classify(BufferedImage image) throws OrtException {
        image = shrink(image, size);
        float[] input = toTensor(image, letterbox(image.getWidth(), image.getHeight(), size), size);
        try (OnnxTensor t = OnnxTensor.createTensor(env, FloatBuffer.wrap(input), new long[]{1, 3, size, size});
             OrtSession.Result r = session.run(Map.of(inputName, t))) {
            FloatBuffer buf = ((OnnxTensor) r.get(0)).getFloatBuffer();
            float[] p = new float[buf.remaining()];
            buf.get(p);
            return p;
        }
    }

    static Letterbox letterbox(int w, int h, int size) {
        float scale = Math.min((float) size / w, (float) size / h);
        float nw = w * scale, nh = h * scale;
        return new Letterbox(scale, (size - nw) / 2f, (size - nh) / 2f, w, h);
    }

    /** Anh -> mang float [3][size][size] RGB 0-1, vien xam 114 nhu Ultralytics */
    // Thu nho tung buoc / 2 truoc khi dan vao khung: anh dien thoai 4000 px thu thang ve 224 se bi rang cua, khac anh luc train (PIL)
    static BufferedImage shrink(BufferedImage src, int size) {
        BufferedImage cur = src;
        while (Math.max(cur.getWidth(), cur.getHeight()) >= size * 2) {
            int w = Math.max(1, cur.getWidth() / 2), h = Math.max(1, cur.getHeight() / 2);
            BufferedImage half = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = half.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(cur, 0, 0, w, h, null);
            g.dispose();
            cur = half;
        }
        return cur;
    }

    static float[] toTensor(BufferedImage src, Letterbox lb, int size) {
        BufferedImage canvas = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = canvas.createGraphics();
        g.setColor(new Color(114, 114, 114));
        g.fillRect(0, 0, size, size);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(src, Math.round(lb.padX()), Math.round(lb.padY()),
                Math.round(lb.srcW() * lb.scale()), Math.round(lb.srcH() * lb.scale()), null);
        g.dispose();
        int[] px = canvas.getRGB(0, 0, size, size, null, 0, size);
        int plane = size * size;
        float[] out = new float[3 * plane];
        for (int i = 0; i < plane; i++) {
            int p = px[i];
            out[i] = ((p >> 16) & 0xFF) / 255f;
            out[plane + i] = ((p >> 8) & 0xFF) / 255f;
            out[2 * plane + i] = (p & 0xFF) / 255f;
        }
        return out;
    }

    /**
     * Giai ma dau ra [C][N] (luu lien tiep: data[c * n + a]) thanh danh sach doi tuong theo pixel anh goc.
     * C = 4 + nc + nk*3
     */
    static List<Raw> decode(float[] data, int channels, int n, int nc, int nk, float minScore, Letterbox lb, List<String> names) {
        if (channels < 4 + nc + nk * 3) {
            throw new IllegalArgumentException("Dau ra mo hinh khong khop: " + channels + " kenh, can " + (4 + nc + nk * 3));
        }
        List<Raw> out = new ArrayList<>();
        for (int a = 0; a < n; a++) {
            int best = -1;
            float bestScore = minScore;
            for (int c = 0; c < nc; c++) {
                float s = data[(4 + c) * n + a];
                if (s >= bestScore) {
                    bestScore = s;
                    best = c;
                }
            }
            if (best < 0) {
                continue;
            }
            float cx = data[a], cy = data[n + a], w = data[2 * n + a], h = data[3 * n + a];
            float x = unX(cx - w / 2, lb), y = unY(cy - h / 2, lb);
            float x2 = unX(cx + w / 2, lb), y2 = unY(cy + h / 2, lb);
            float[] k = new float[nk * 3];
            for (int j = 0; j < nk; j++) {
                int base = 4 + nc + j * 3;
                k[j * 3] = unX(data[base * n + a], lb);
                k[j * 3 + 1] = unY(data[(base + 1) * n + a], lb);
                k[j * 3 + 2] = data[(base + 2) * n + a];
            }
            String label = best < names.size() ? names.get(best) : String.valueOf(best);
            out.add(new Raw(best, label, bestScore, x, y, Math.max(0, x2 - x), Math.max(0, y2 - y), k));
        }
        return out;
    }

    private static float unX(float v, Letterbox lb) {
        return Math.max(0, Math.min(lb.srcW(), (v - lb.padX()) / lb.scale()));
    }

    private static float unY(float v, Letterbox lb) {
        return Math.max(0, Math.min(lb.srcH(), (v - lb.padY()) / lb.scale()));
    }

    /** Loc trung: giu doi tuong diem cao nhat, bo doi tuong cung lop trung >= iou */
    static List<Raw> nms(List<Raw> in, float iou) {
        List<Raw> sorted = new ArrayList<>(in);
        sorted.sort(Comparator.comparingDouble(Raw::score).reversed());
        List<Raw> keep = new ArrayList<>();
        for (Raw r : sorted) {
            boolean dup = false;
            for (Raw k : keep) {
                if (k.cls() == r.cls() && iou(k, r) >= iou) {
                    dup = true;
                    break;
                }
            }
            if (!dup) {
                keep.add(r);
            }
            if (keep.size() >= 100) {
                break;
            }
        }
        return keep;
    }

    static float iou(Raw a, Raw b) {
        float ix = Math.max(0, Math.min(a.x() + a.w(), b.x() + b.w()) - Math.max(a.x(), b.x()));
        float iy = Math.max(0, Math.min(a.y() + a.h(), b.y() + b.h()) - Math.max(a.y(), b.y()));
        float inter = ix * iy;
        float union = a.area() + b.area() - inter;
        return union <= 0 ? 0 : inter / union;
    }

    private static final Pattern NAME = Pattern.compile("(\\d+)\\s*:\\s*['\"]([^'\"]*)['\"]");

    /** metadata Ultralytics: "{0: 'person', 1: 'bicycle', ...}" */
    static List<String> parseNames(String s) {
        if (s == null) {
            return List.of();
        }
        Map<Integer, String> m = new LinkedHashMap<>();
        Matcher mt = NAME.matcher(s);
        while (mt.find()) {
            m.put(Integer.parseInt(mt.group(1)), mt.group(2));
        }
        List<String> out = new ArrayList<>();
        for (int i = 0; i < m.size(); i++) {
            out.add(m.getOrDefault(i, String.valueOf(i)));
        }
        return out;
    }

    /** metadata "kpt_shape": "[4, 3]" -> 4 */
    static int parseKeypoints(String s) {
        if (s == null) {
            return 0;
        }
        Matcher m = Pattern.compile("\\[\\s*(\\d+)").matcher(s);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    @Override
    public void close() throws OrtException {
        session.close();
    }
}

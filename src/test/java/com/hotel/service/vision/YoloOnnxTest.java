package com.hotel.service.vision;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

// Giai ma dau ra YOLO: doi toa do tu khung 640 (letterbox) ve anh goc, chon lop diem cao nhat, doc diem moc, loc trung NMS
class YoloOnnxTest {

    @Test
    void decode_mapsLetterboxBackToSourcePixels_andReadsKeypoints() {
        // Anh goc 1280 x 640 -> scale 0,5, anh 640 x 320, vien tren / duoi 160
        YoloOnnx.Letterbox lb = YoloOnnx.letterbox(1280, 640, 640);
        assertThat(lb.scale()).isEqualTo(0.5f);
        assertThat(lb.padY()).isEqualTo(160f);
        int nc = 2, nk = 4, n = 3, ch = 4 + nc + nk * 3;
        float[] d = new float[ch * n];
        // anchor 1: lop 1 diem 0,8, tam (320, 320) rong 100 cao 50
        set(d, n, 1, 320, 320, 100, 50);
        d[(4 + 1) * n + 1] = 0.8f;
        d[4 * n + 1] = 0.3f;
        for (int k = 0; k < nk; k++) {
            int base = 4 + nc + k * 3;
            d[base * n + 1] = 270 + k * 10;
            d[(base + 1) * n + 1] = 300;
            d[(base + 2) * n + 1] = 0.9f;
        }
        // anchor 0, 2: diem thap -> bo
        d[4 * n] = 0.1f;
        List<YoloOnnx.Raw> out = YoloOnnx.decode(d, ch, n, nc, nk, 0.35f, lb, List.of("a", "b"));
        assertThat(out).hasSize(1);
        YoloOnnx.Raw r = out.get(0);
        assertThat(r.label()).isEqualTo("b");
        assertThat(r.score()).isEqualTo(0.8f);
        assertThat(r.x()).isCloseTo(540f, within(0.01f));   // (320 - 50) / 0,5
        assertThat(r.y()).isCloseTo(270f, within(0.01f));   // (295 - 160) / 0,5
        assertThat(r.w()).isCloseTo(200f, within(0.01f));
        assertThat(r.h()).isCloseTo(100f, within(0.01f));
        assertThat(r.kpts()[0]).isCloseTo(540f, within(0.01f));
        assertThat(r.kpts()[1]).isCloseTo(280f, within(0.01f));
        assertThat(r.kpts()[2]).isEqualTo(0.9f);
        assertThat(r.kpts()[9]).isCloseTo(600f, within(0.01f));
    }

    private static void set(float[] d, int n, int a, float cx, float cy, float w, float h) {
        d[a] = cx;
        d[n + a] = cy;
        d[2 * n + a] = w;
        d[3 * n + a] = h;
    }

    @Test
    void nms_keepsBestPerClass_dropsOverlaps() {
        YoloOnnx.Raw a = new YoloOnnx.Raw(0, "bed", 0.9f, 0, 0, 100, 100, new float[0]);
        YoloOnnx.Raw b = new YoloOnnx.Raw(0, "bed", 0.7f, 5, 5, 100, 100, new float[0]);
        YoloOnnx.Raw c = new YoloOnnx.Raw(1, "chair", 0.6f, 5, 5, 100, 100, new float[0]);
        YoloOnnx.Raw e = new YoloOnnx.Raw(0, "bed", 0.5f, 300, 300, 50, 50, new float[0]);
        assertThat(YoloOnnx.nms(List.of(b, c, a, e), 0.5f)).containsExactly(a, c, e);
    }

    @Test
    void metadata_namesAndKeypointShape() {
        assertThat(YoloOnnx.parseNames("{0: 'person', 1: 'bicycle', 2: \"dining table\"}")).containsExactly("person", "bicycle", "dining table");
        assertThat(YoloOnnx.parseKeypoints("[4, 3]")).isEqualTo(4);
        assertThat(YoloOnnx.parseKeypoints(null)).isZero();
    }
}

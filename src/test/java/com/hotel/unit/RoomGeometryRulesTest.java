package com.hotel.unit;

import com.hotel.service.vision.RoomGeometryRules;
import com.hotel.service.vision.RoomGeometryRules.Obj;
import com.hotel.service.vision.RoomGeometryRules.Point;
import com.hotel.service.vision.VisionReport;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// Luat cham tu diem moc: chan gap lech > 3 do la loi, goi phai doi xung qua truc giua giuong, khan gap phai vuong
class RoomGeometryRulesTest {

    private static final RoomGeometryRules.Limits LIM = RoomGeometryRules.Limits.DEFAULT;

    // 4 goc hinh chu nhat, mep duoi xoay `skewDeg` quanh trung diem (mo phong gap khong deu)
    static Obj quad(String label, double x, double y, double w, double h, double skewDeg) {
        double dy = Math.tan(Math.toRadians(skewDeg)) * w / 2;
        List<Point> k = List.of(new Point(x, y, 1), new Point(x + w, y, 1), new Point(x + w, y + h + dy, 1), new Point(x, y + h - dy, 1));
        return new Obj(label, 0.9, 1, x, y, w, h, k, 1000, 800);
    }

    static VisionReport.Rule rule(List<VisionReport.Rule> rs, String code) {
        return rs.stream().filter(r -> r.code().equals(code)).findFirst().orElse(null);
    }

    @Test
    void blanketFold_within3Degrees_passes_over3_fails_withMessage() {
        List<VisionReport.Rule> ok = RoomGeometryRules.evaluate(List.of(quad("chan", 100, 400, 600, 120, 2)), LIM);
        assertThat(rule(ok, "CHAN_DEU").pass()).isTrue();
        assertThat(rule(ok, "CHAN_DEU").value()).isEqualTo(2.0);

        List<VisionReport.Rule> bad = RoomGeometryRules.evaluate(List.of(quad("chan", 100, 400, 600, 120, 5)), LIM);
        VisionReport.Rule r = rule(bad, "CHAN_DEU");
        assertThat(r.pass()).isFalse();
        assertThat(r.value()).isEqualTo(5.0);
        assertThat(r.message()).contains("Chăn gấp không đều").contains("5°").contains("≤ 3°");
        // Khung loi quy ve thang 0-1000 theo kich thuoc anh (1000 x 800)
        assertThat(r.x()).isEqualTo(100);
        assertThat(r.y()).isEqualTo(500);
        // Khong co dem -> khong cham "chan thang voi giuong"
        assertThat(rule(bad, "CHAN_THANG")).isNull();
    }

    @Test
    void blanketVsMattress_crookedBlanketFails() {
        Obj mattress = quad("dem", 100, 100, 600, 600, 0);
        Obj blanket = quad("chan", 100, 400, 600, 120, 0);
        // xoay ca chan 6 do: mep gap van song song nhau nhung xeo so voi dem
        List<Point> k = new ArrayList<>();
        double a = Math.toRadians(6), cx = 400, cy = 460;
        for (Point p : blanket.kpts()) {
            k.add(new Point(cx + (p.x() - cx) * Math.cos(a) - (p.y() - cy) * Math.sin(a), cy + (p.x() - cx) * Math.sin(a) + (p.y() - cy) * Math.cos(a), 1));
        }
        Obj crooked = new Obj("chan", 0.9, 1, 100, 380, 600, 160, k, 1000, 800);
        List<VisionReport.Rule> rs = RoomGeometryRules.evaluate(List.of(mattress, crooked), LIM);
        assertThat(rule(rs, "CHAN_DEU").pass()).isTrue();
        assertThat(rule(rs, "CHAN_THANG").pass()).isFalse();
        assertThat(rule(rs, "CHAN_THANG").value()).isEqualTo(6.0);
    }

    @Test
    void pillows_symmetricPass_shiftedFail_needTwoSides() {
        Obj bed = quad("dem", 100, 100, 600, 600, 0); // truc giua x = 400
        List<VisionReport.Rule> ok = RoomGeometryRules.evaluate(List.of(bed,
                quad("goi", 130, 130, 240, 90, 0), quad("goi", 430, 130, 240, 90, 0)), LIM);
        assertThat(rule(ok, "GOI_CAN").pass()).isTrue();
        assertThat(rule(ok, "GOI_CAN").value()).isEqualTo(0.0);

        // goi phai lech ra ngoai 60px = 10% be rong giuong
        List<VisionReport.Rule> bad = RoomGeometryRules.evaluate(List.of(bed,
                quad("goi", 130, 130, 240, 90, 0), quad("goi", 490, 130, 240, 90, 0)), LIM);
        VisionReport.Rule r = rule(bad, "GOI_CAN");
        assertThat(r.pass()).isFalse();
        assertThat(r.value()).isEqualTo(10.0);
        assertThat(r.message()).contains("gối phải xa trục giữa hơn");

        // goi phai thap hon 48px = 8% -> khong ngang hang
        VisionReport.Rule low = rule(RoomGeometryRules.evaluate(List.of(bed,
                quad("goi", 130, 130, 240, 90, 0), quad("goi", 430, 178, 240, 90, 0)), LIM), "GOI_CAN");
        assertThat(low.pass()).isFalse();
        assertThat(low.message()).contains("không ngang hàng");

        // Ca 2 goi cung 1 ben / chi 1 goi -> khong cham
        assertThat(rule(RoomGeometryRules.evaluate(List.of(bed, quad("goi", 130, 130, 240, 90, 0)), LIM), "GOI_CAN")).isNull();
    }

    @Test
    void towel_square_and_invisibleKeypointsSkipped() {
        assertThat(rule(RoomGeometryRules.evaluate(List.of(quad("khan", 50, 50, 120, 80, 1)), LIM), "KHAN_VUONG").pass()).isTrue();
        assertThat(rule(RoomGeometryRules.evaluate(List.of(quad("khan", 50, 50, 120, 80, 9)), LIM), "KHAN_VUONG").pass()).isFalse();
        // 1 goc bi che (do hien < 0,5) -> bo qua, khong ket luan bua
        Obj hidden = new Obj("chan", 0.9, 1, 0, 0, 100, 50, List.of(new Point(0, 0, 1), new Point(100, 0, 1),
                new Point(100, 60, 0.2), new Point(0, 50, 1)), 1000, 800);
        assertThat(RoomGeometryRules.evaluate(List.of(hidden), LIM)).isEmpty();
    }

    @Test
    void report_roundTripsThroughText_andDetectsPersonLeftovers() {
        VisionReport vr = new VisionReport("YOLO11n (COCO)", 120, true,
                List.of(new VisionReport.Det("bed", 91, 1, 100, 200, 600, 500), new VisionReport.Det("cup", 55, 2, 10, 10, 30, 30),
                        new VisionReport.Det("person", 40, 1, 0, 0, 50, 50)),
                RoomGeometryRules.evaluate(List.of(quad("chan", 100, 400, 600, 120, 5)), LIM));
        VisionReport back = VisionReport.parse(vr.toText());
        assertThat(back.detections()).hasSize(3);
        assertThat(back.rules()).hasSize(1);
        assertThat(back.rules().get(0).message()).isEqualTo(vr.rules().get(0).message());
        assertThat(back.keypointModel()).isTrue();
        assertThat(back.saw("bed")).isTrue();
        assertThat(back.sawBathroom()).isFalse();
        assertThat(back.leftovers()).extracting(VisionReport.Det::vi).containsExactly("Cốc");
        // nguoi mo / nho -> khong tinh la anh co nguoi
        assertThat(back.personFound()).isFalse();
        assertThat(new VisionReport("x", 1, false, List.of(new VisionReport.Det("person", 88, 1, 100, 100, 300, 500)), List.of()).personFound()).isTrue();
        assertThat(vr.toText(120).length()).isLessThanOrEqualTo(120);
    }
}

package com.hotel.service.vision;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Bien diem moc (keypoint) cua mo hinh deep learning thanh luat cham DO DUOC, GIAI THICH DUOC.
 * Moi doi tuong co 4 diem moc theo thu tu nhin tu may anh: 0 tren-trai, 1 tren-phai, 2 duoi-phai, 3 duoi-trai.
 * Lop doi tuong (dat trong Label Studio, xem ml/README.md):
 *   chan - phan chan gap o dau / cuoi giuong (mep tren + mep gap)
 *   goi  - 1 chiec goi
 *   khan - khan tam / khan mat da gap
 *   dem  - mat dem (lay truc giua giuong)
 * Luat (nguong chinh trong application.properties):
 *   CHAN_DEU   chan gap deu: mep tren va mep gap song song, lech <= 3 do
 *   CHAN_THANG chan thang voi giuong: mep gap song song mep cuoi dem, lech <= 3 do
 *   GOI_CAN    2 goi doi xung qua truc giua giuong, lech <= 5% be rong giuong (ngang va doc)
 *   KHAN_VUONG khan gap vuong: cac canh doi song song, lech <= 5 do
 * Anh nen chup chinh dien tu chan giuong; chup qua nghieng thi duong song song bi hoi tu, so do kem chinh xac.
 */
public final class RoomGeometryRules {

    public record Point(double x, double y, double v) {
    }

    /** Doi tuong co diem moc, toa do pixel anh goc */
    public record Obj(String label, double score, int photo, double x, double y, double w, double h, List<Point> kpts, int imgW, int imgH) {
        Point k(int i) {
            return i < kpts.size() ? kpts.get(i) : new Point(0, 0, 0);
        }

        boolean visible(double minV) {
            return kpts.size() >= 4 && kpts.stream().limit(4).allMatch(p -> p.v() >= minV);
        }

        Point center() {
            return new Point((k(0).x() + k(1).x() + k(2).x() + k(3).x()) / 4, (k(0).y() + k(1).y() + k(2).y() + k(3).y()) / 4, 1);
        }
    }

    public record Limits(double blanketDeg, double pillowPct, double towelDeg) {
        public static final Limits DEFAULT = new Limits(3, 5, 5);
    }

    public static final double MIN_VISIBLE = 0.5;

    public static List<VisionReport.Rule> evaluate(List<Obj> objs, Limits lim) {
        List<VisionReport.Rule> out = new ArrayList<>();
        java.util.Map<Integer, List<Obj>> byPhoto = new java.util.TreeMap<>();
        objs.forEach(o -> byPhoto.computeIfAbsent(o.photo(), k -> new ArrayList<>()).add(o));
        for (List<Obj> list : byPhoto.values()) {
            Obj bed = largest(list, "dem");
            for (Obj b : of(list, "chan")) {
                double deg = diff(angle(b.k(0), b.k(1)), angle(b.k(3), b.k(2)));
                out.add(rule("CHAN_DEU", "Chăn gấp đều", deg <= lim.blanketDeg(), deg, lim.blanketDeg(), "°",
                        deg <= lim.blanketDeg() ? "Mép chăn gấp song song, lệch " + fmt(deg) + "°"
                                : "Chăn gấp không đều: mép gấp lệch " + fmt(deg) + "° (cho phép ≤ " + fmt(lim.blanketDeg()) + "°) - gấp lại cho thẳng mép", b));
                if (bed != null) {
                    double d2 = diff(angle(b.k(3), b.k(2)), angle(bed.k(3), bed.k(2)));
                    out.add(rule("CHAN_THANG", "Chăn thẳng với giường", d2 <= lim.blanketDeg(), d2, lim.blanketDeg(), "°",
                            d2 <= lim.blanketDeg() ? "Mép gấp song song với cuối đệm, lệch " + fmt(d2) + "°"
                                    : "Chăn bị xéo so với giường " + fmt(d2) + "° (cho phép ≤ " + fmt(lim.blanketDeg()) + "°) - kéo chăn cho thẳng mép đệm", b));
                }
            }
            Obj ref = bed != null ? bed : largest(list, "chan");
            List<Obj> pillows = of(list, "goi");
            if (ref != null && pillows.size() >= 2) {
                pillowRule(ref, pillows, lim).ifPresent(out::add);
            }
            for (Obj t : of(list, "khan")) {
                double d = Math.max(diff(angle(t.k(0), t.k(1)), angle(t.k(3), t.k(2))), diff(angle(t.k(0), t.k(3)), angle(t.k(1), t.k(2))));
                out.add(rule("KHAN_VUONG", "Khăn gấp vuông", d <= lim.towelDeg(), d, lim.towelDeg(), "°",
                        d <= lim.towelDeg() ? "Khăn gấp vuông vức, lệch " + fmt(d) + "°"
                                : "Khăn gấp chưa vuông: cạnh lệch " + fmt(d) + "° (cho phép ≤ " + fmt(lim.towelDeg()) + "°) - gấp lại khăn", t));
            }
        }
        return out;
    }

    /** Truc giua giuong: noi trung diem mep tren va mep duoi cua dem. Goi trai / phai phai cach truc nhu nhau va ngang hang */
    static java.util.Optional<VisionReport.Rule> pillowRule(Obj bed, List<Obj> pillows, Limits lim) {
        Point top = mid(bed.k(0), bed.k(1)), bottom = mid(bed.k(3), bed.k(2));
        double ax = bottom.x() - top.x(), ay = bottom.y() - top.y();
        double len = Math.hypot(ax, ay);
        double width = (dist(bed.k(0), bed.k(1)) + dist(bed.k(3), bed.k(2))) / 2;
        if (len < 1 || width < 1) {
            return java.util.Optional.empty();
        }
        double ux = ax / len, uy = ay / len;
        Obj left = null, right = null;
        double dl = 0, dr = 0;
        for (Obj p : pillows.stream().sorted(Comparator.comparingDouble((Obj o) -> o.w() * o.h()).reversed()).toList()) {
            Point c = p.center();
            // khoang cach co dau toi truc (am = ben trai anh)
            double s = (c.x() - top.x()) * uy - (c.y() - top.y()) * ux;
            if (s < 0 && left == null) {
                left = p;
                dl = s;
            } else if (s >= 0 && right == null) {
                right = p;
                dr = s;
            }
        }
        if (left == null || right == null) {
            return java.util.Optional.empty();
        }
        double sideways = Math.abs(dl + dr) / width * 100;
        Point cl = left.center(), cr = right.center();
        double along = Math.abs(((cl.x() - top.x()) * ux + (cl.y() - top.y()) * uy) - ((cr.x() - top.x()) * ux + (cr.y() - top.y()) * uy)) / width * 100;
        double v = Math.max(sideways, along);
        boolean ok = v <= lim.pillowPct();
        String why = sideways >= along
                ? (Math.abs(dl) > Math.abs(dr) ? "gối trái xa trục giữa hơn" : "gối phải xa trục giữa hơn")
                : "hai gối không ngang hàng";
        double x = Math.min(left.x(), right.x()), y = Math.min(left.y(), right.y());
        double x2 = Math.max(left.x() + left.w(), right.x() + right.w()), y2 = Math.max(left.y() + left.h(), right.y() + right.h());
        Obj box = new Obj("goi", 1, left.photo(), x, y, x2 - x, y2 - y, List.of(), left.imgW(), left.imgH());
        return java.util.Optional.of(rule("GOI_CAN", "Gối cân hai bên", ok, v, lim.pillowPct(), "%",
                ok ? "Hai gối đối xứng qua trục giữa giường, lệch " + fmt(v) + "% bề rộng giường"
                        : "Gối chưa cân: " + why + " " + fmt(v) + "% bề rộng giường (cho phép ≤ " + fmt(lim.pillowPct()) + "%) - chỉnh gối đều hai bên", box));
    }

    private static VisionReport.Rule rule(String code, String label, boolean pass, double value, double limit, String unit, String msg, Obj o) {
        return new VisionReport.Rule(code, label, pass, Math.round(value * 10) / 10.0, limit, unit, msg, o.photo(),
                norm(o.x(), o.imgW()), norm(o.y(), o.imgH()), norm(o.w(), o.imgW()), norm(o.h(), o.imgH()));
    }

    static int norm(double v, int size) {
        return size <= 0 ? 0 : (int) Math.max(0, Math.min(1000, Math.round(v * 1000 / size)));
    }

    private static List<Obj> of(List<Obj> list, String label) {
        return list.stream().filter(o -> label.equals(o.label()) && o.visible(MIN_VISIBLE)).toList();
    }

    private static Obj largest(List<Obj> list, String label) {
        return of(list, label).stream().max(Comparator.comparingDouble(o -> o.w() * o.h())).orElse(null);
    }

    /** Goc cua duong a -> b, do */
    static double angle(Point a, Point b) {
        return Math.toDegrees(Math.atan2(b.y() - a.y(), b.x() - a.x()));
    }

    /** Do lech giua 2 huong (khong ke chieu), 0-90 do */
    static double diff(double a, double b) {
        double d = Math.abs(a - b) % 180;
        return d > 90 ? 180 - d : d;
    }

    private static Point mid(Point a, Point b) {
        return new Point((a.x() + b.x()) / 2, (a.y() + b.y()) / 2, 1);
    }

    private static double dist(Point a, Point b) {
        return Math.hypot(b.x() - a.x(), b.y() - a.y());
    }

    public static String fmt(double v) {
        return String.format(Locale.ROOT, "%.1f", v).replace('.', ',').replace(",0", "");
    }
}

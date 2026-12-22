package com.hotel.service.vision;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Ket qua mo hinh deep learning tren bo anh phong: vat the nhan dien duoc (YOLO) + ket qua luat diem moc (keypoint).
 * Luu vao cot room_photo_checks.vision, moi dong 1 ban ghi (toa do thang 0-1000 tu goc tren trai):
 *   M|ten mo hinh|so ms|co mo hinh keypoint (1/0)
 *   D|nhan|do tin cay 0-100|anh (tu 1)|x|y|w|h
 *   R|ma luat|1 dat / 0 loi|gia tri|nguong|don vi|ten luat|loi nhan|anh|x|y|w|h
 */
public record VisionReport(String models, long millis, boolean keypointModel, List<Det> detections, List<Rule> rules) {

    public record Det(String label, int conf, int photo, int x, int y, int w, int h) {
        public String vi() {
            return VisionReport.vi(label);
        }

        public String box() {
            return x / 1000.0 + "," + y / 1000.0 + "," + w / 1000.0 + "," + h / 1000.0;
        }
    }

    public record Rule(String code, String label, boolean pass, double value, double limit, String unit, String message,
                       int photo, int x, int y, int w, int h) {
        public String box() {
            return x / 1000.0 + "," + y / 1000.0 + "," + w / 1000.0 + "," + h / 1000.0;
        }

        /** Chu cho trang thai KHONG DAT ("bừa", "bẩn"); null neu la luat do hinh hoc */
        public String badWord() {
            StateKind k = StateKind.of(code);
            return k == null ? null : k.badWord;
        }

        public String valueText() {
            return RoomGeometryRules.fmt(value) + unit;
        }

        public String limitText() {
            return RoomGeometryRules.fmt(limit) + unit;
        }
    }

    /** Nhan COCO lien quan toi phong khach san -> tieng Viet. Nhan khac (o to, ngua...) bo qua */
    static final Map<String, String> VI = new LinkedHashMap<>();

    static {
        String[][] m = {
                {"person", "Người"}, {"bed", "Giường"}, {"toilet", "Bồn cầu"}, {"sink", "Bồn rửa"}, {"tv", "TV"},
                {"chair", "Ghế"}, {"couch", "Sofa"}, {"dining table", "Bàn"}, {"potted plant", "Chậu cây"},
                {"refrigerator", "Tủ lạnh"}, {"microwave", "Lò vi sóng"}, {"clock", "Đồng hồ"}, {"vase", "Bình hoa"},
                {"remote", "Điều khiển"}, {"hair drier", "Máy sấy tóc"}, {"bottle", "Chai"}, {"cup", "Cốc"},
                {"wine glass", "Ly"}, {"bowl", "Bát"}, {"cell phone", "Điện thoại"}, {"laptop", "Laptop"},
                {"handbag", "Túi xách"}, {"backpack", "Ba lô"}, {"suitcase", "Vali"}, {"umbrella", "Ô (dù)"},
                {"book", "Sách"}, {"teddy bear", "Gấu bông"}, {"toothbrush", "Bàn chải"}, {"keyboard", "Bàn phím"},
                {"mouse", "Chuột máy tính"}, {"scissors", "Kéo"}, {"oven", "Lò nướng"}, {"bench", "Ghế dài"}, {"tie", "Cà vạt"},
                {"chan", "Chăn gấp"}, {"goi", "Gối"}, {"khan", "Khăn"}, {"dem", "Đệm"}, {"thung_rac", "Thùng rác"}
        };
        for (String[] p : m) {
            VI.put(p[0], p[1]);
        }
    }

    /** Do dung ca nhan / do an uong: co the cua khach cu con sot lai -> nhac kiem lai (khong tu danh truot) */
    public static final Set<String> LEFTOVER = Set.of("bottle", "cup", "wine glass", "bowl", "cell phone", "laptop", "handbag",
            "backpack", "suitcase", "umbrella", "book", "teddy bear", "toothbrush", "keyboard", "mouse", "scissors", "tie");

    public static boolean roomLabel(String label) {
        return VI.containsKey(label);
    }

    public static String vi(String label) {
        return VI.getOrDefault(label, label);
    }

    public static final int PERSON_CONF = 60;
    public static final int PERSON_MIN_AREA = 15_000; // 1,5% anh (thang 1000 x 1000)

    /** Anh co nguoi ro rang (khong tinh bong nho / tranh xa) -> xoa anh nhu AI ngon ngu bao rieng tu */
    public boolean personFound() {
        return detections.stream().anyMatch(d -> "person".equals(d.label()) && d.conf() >= PERSON_CONF && d.w() * d.h() >= PERSON_MIN_AREA);
    }

    /** Do rieng tu cua khach: khong gui anh ra ngoai, xoa anh nhu khi thay nguoi */
    public static final Set<String> PRIVATE_ITEMS = Set.of("cell phone", "laptop", "handbag", "backpack", "suitcase");
    public static final int PRIVATE_MIN_AREA = 3_000; // 0,3% anh: dien thoai rat nho, qua nho thi khong doc duoc gi

    /** Ten tieng Viet cac do rieng tu thay ro trong anh, rong neu khong co */
    public List<String> privateItems() {
        return detections.stream().filter(d -> PRIVATE_ITEMS.contains(d.label()) && d.conf() >= PERSON_CONF && d.w() * d.h() >= PRIVATE_MIN_AREA)
                .map(d -> VI.get(d.label())).distinct().toList();
    }

    public boolean saw(String label) {
        return detections.stream().anyMatch(d -> label.equals(d.label()));
    }

    /** Do dac chi co trong phong: thay it nhat 1 mon thi moi coi la anh phong (dien thoai, sach, chai... o dau cung co) */
    static final Set<String> ROOM_ANCHOR = Set.of("bed", "toilet", "sink", "couch", "tv", "chair", "dining table",
            "refrigerator", "hair drier", "chan", "goi", "khan", "dem", "thung_rac");

    public boolean looksLikeRoom() {
        return detections.stream().anyMatch(d -> ROOM_ANCHOR.contains(d.label()));
    }

    public boolean sawBathroom() {
        return saw("toilet") || saw("sink");
    }

    /** So luong moi loai do vat (tieng Viet), giu thu tu xuat hien */
    public Map<String, Integer> counts() {
        Map<String, Integer> m = new LinkedHashMap<>();
        detections.stream().filter(d -> !"person".equals(d.label())).forEach(d -> m.merge(d.vi(), 1, Integer::sum));
        return m;
    }

    public List<Det> leftovers() {
        return detections.stream().filter(d -> LEFTOVER.contains(d.label())).toList();
    }

    /** Luat trang thai do mo hinh tu huan luyen cham (chi co khi AI ngon ngu khong chay) */
    public List<Rule> stateRules() {
        return rules.stream().filter(r -> StateKind.of(r.code()) != null).toList();
    }

    public boolean judged(StateKind k) {
        return rules.stream().anyMatch(r -> r.code().equals(k.code));
    }

    /** "giường gọn, bồn cầu sạch" - cac hang muc da cham dat */
    public String goodWords() {
        return stateRules().stream().filter(Rule::pass).map(r -> StateKind.of(r.code()).goodWord)
                .filter(java.util.Objects::nonNull).distinct()
                .collect(java.util.stream.Collectors.joining(", "));
    }

    public List<Rule> failedRules() {
        return rules.stream().filter(r -> !r.pass()).toList();
    }

    public String toText() {
        StringBuilder sb = new StringBuilder("M|").append(clean(models)).append('|').append(millis).append('|').append(keypointModel ? 1 : 0);
        for (Det d : detections) {
            sb.append("\nD|").append(clean(d.label())).append('|').append(d.conf()).append('|').append(d.photo())
                    .append('|').append(d.x()).append('|').append(d.y()).append('|').append(d.w()).append('|').append(d.h());
        }
        for (Rule r : rules) {
            sb.append("\nR|").append(r.code()).append('|').append(r.pass() ? 1 : 0).append('|').append(r.value()).append('|').append(r.limit())
                    .append('|').append(clean(r.unit())).append('|').append(clean(r.label())).append('|').append(clean(r.message()))
                    .append('|').append(r.photo()).append('|').append(r.x()).append('|').append(r.y()).append('|').append(r.w()).append('|').append(r.h());
        }
        return sb.toString();
    }

    /** Cat bot vat the (giu luat) cho vua cot */
    public String toText(int max) {
        VisionReport r = this;
        List<Det> ds = new ArrayList<>(detections);
        while (r.toText().length() > max && !ds.isEmpty()) {
            ds.remove(ds.size() - 1);
            r = new VisionReport(models, millis, keypointModel, List.copyOf(ds), rules);
        }
        String t = r.toText();
        return t.length() > max ? t.substring(0, t.lastIndexOf('\n', max) > 0 ? t.lastIndexOf('\n', max) : max) : t;
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('|', '/').replace('\n', ' ');
    }

    public static VisionReport parse(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String models = "";
        long ms = 0;
        boolean kp = false;
        List<Det> ds = new ArrayList<>();
        List<Rule> rs = new ArrayList<>();
        for (String line : text.split("\n")) {
            String[] p = line.split("[|]", -1);
            try {
                switch (p[0]) {
                    case "M" -> {
                        models = p.length > 1 ? p[1] : "";
                        ms = p.length > 2 ? Long.parseLong(p[2]) : 0;
                        kp = p.length > 3 && "1".equals(p[3]);
                    }
                    case "D" -> {
                        if (p.length == 8) {
                            ds.add(new Det(p[1], i(p[2]), i(p[3]), i(p[4]), i(p[5]), i(p[6]), i(p[7])));
                        }
                    }
                    case "R" -> {
                        if (p.length == 13) {
                            rs.add(new Rule(p[1], p[6], "1".equals(p[2]), Double.parseDouble(p[3]), Double.parseDouble(p[4]), p[5], p[7],
                                    i(p[8]), i(p[9]), i(p[10]), i(p[11]), i(p[12])));
                        }
                    }
                    default -> { }
                }
            } catch (NumberFormatException ignored) {
                // dong hong: bo qua
            }
        }
        return new VisionReport(models, ms, kp, ds, rs);
    }

    private static int i(String s) {
        return Integer.parseInt(s.trim());
    }
}

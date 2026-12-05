package com.hotel.service;

import com.hotel.entity.RoomPhotoCheck;
import com.hotel.util.ReportPeriod;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Thong ke do chinh xac AI cham anh phong: so ket luan cua AI (DAT / CO LOI) voi quyet dinh cua nguoi kiem (Dat / Chua dat).
 * - KHOP: AI dat & nguoi kiem dat, hoac AI co loi & nguoi kiem chua dat
 * - BO_SOT: AI dat nhung nguoi kiem chua dat (nguy hiem: phong ban lot qua)
 * - BAO_NHAM: AI co loi nhung nguoi kiem cho dat
 * - TU_DUYET: AI dat + du dieu kien -> phong sach ngay, khong co nguoi kiem de so
 * - CHUA_SO: AI co ket luan nhung khong co nguoi kiem (nhan vien lam lai roi chup lai, hoac chua kiem)
 * - KHAC: anh chua du (UNSURE), anh co nguoi / giay to (PRIVACY), AI tat / loi (NOT_RUN)
 */
public record AiAccuracyReport(
        int total, int compared, int matched, int missed, int falseAlarm,
        int aiPassHumanPass, int aiIssuesHumanFail, int autoPassed, int notCompared, int other,
        Integer avgScore, List<Band> bands, List<Bucket> trend, Map<String, Integer> filterCounts,
        List<RoomPhotoCheck> rows) {

    public enum Outcome {
        KHOP("khop", "Khớp người kiểm"), BO_SOT("bo-sot", "AI bỏ sót lỗi"), BAO_NHAM("bao-nham", "AI báo nhầm"),
        TU_DUYET("tu-duyet", "AI tự duyệt"), CHUA_SO("chua-so", "Chưa đối chiếu"), KHAC("khac", "Ảnh chưa chấm được");

        private final String param;
        private final String label;

        Outcome(String param, String label) {
            this.param = param;
            this.label = label;
        }

        public String getParam() {
            return param;
        }

        public String getLabel() {
            return label;
        }
    }

    /** Bo loc danh sach: "" (tat ca), "doi-chieu" (da co nguoi kiem so sanh), "sai" (bo sot + bao nham), hoac param cua Outcome */
    public static final List<String> FILTERS = List.of("", "doi-chieu", "sai", "khop", "bo-sot", "bao-nham", "tu-duyet", "chua-so", "khac");

    public static String filterLabel(String f) {
        return switch (f == null ? "" : f) {
            case "" -> "Tất cả";
            case "doi-chieu" -> "Đã đối chiếu";
            case "sai" -> "AI sai";
            default -> {
                for (Outcome o : Outcome.values()) {
                    if (o.param.equals(f)) {
                        yield o.label;
                    }
                }
                yield "Tất cả";
            }
        };
    }

    public static String normalizeFilter(String f) {
        String v = f == null ? "" : f.trim().toLowerCase();
        return FILTERS.contains(v) ? v : "";
    }

    /** Do chinh xac theo khoang diem AI: giup chon nguong tu duyet */
    public record Band(String label, int min, int max, int compared, int matched, int total) {
        public Integer percent() {
            return compared == 0 ? null : (int) Math.round(matched * 100.0 / compared);
        }
    }

    /** 1 o tren bieu do xu huong */
    public record Bucket(String label, String title, String ky, String ngay, int total, int compared, int matched, int missed, int falseAlarm) {
        public Integer percent() {
            return compared == 0 ? null : (int) Math.round(matched * 100.0 / compared);
        }
    }

    public static Outcome outcome(RoomPhotoCheck c) {
        if (c.isAutoPassed()) {
            return Outcome.TU_DUYET;
        }
        RoomPhotoCheck.Verdict v = c.getVerdict();
        if (v != RoomPhotoCheck.Verdict.PASS && v != RoomPhotoCheck.Verdict.ISSUES) {
            return Outcome.KHAC;
        }
        if (c.getDecision() == null) {
            return Outcome.CHUA_SO;
        }
        boolean aiPass = v == RoomPhotoCheck.Verdict.PASS;
        boolean humanPass = c.getDecision() == RoomPhotoCheck.Decision.PASSED;
        if (aiPass == humanPass) {
            return Outcome.KHOP;
        }
        return aiPass ? Outcome.BO_SOT : Outcome.BAO_NHAM;
    }

    public Integer accuracy() {
        return compared == 0 ? null : (int) Math.round(matched * 100.0 / compared);
    }

    /** Ty le bo sot: trong cac phong nguoi kiem cho CHUA DAT, AI lai noi dat bao nhieu % */
    public Integer missRate() {
        int humanFail = missed + aiIssuesHumanFail;
        return humanFail == 0 ? null : (int) Math.round(missed * 100.0 / humanFail);
    }

    /** Ty le bao nham: trong cac phong nguoi kiem cho DAT, AI lai bao loi bao nhieu % */
    public Integer falseAlarmRate() {
        int humanPass = falseAlarm + aiPassHumanPass;
        return humanPass == 0 ? null : (int) Math.round(falseAlarm * 100.0 / humanPass);
    }

    /** Ty le phong AI tu duyet tren tong luot AI cham duoc (PASS / ISSUES) */
    public Integer autoRate() {
        int ran = total - other;
        return ran == 0 ? null : (int) Math.round(autoPassed * 100.0 / ran);
    }

    private static final int[][] BANDS = {{0, 49}, {50, 69}, {70, 84}, {85, 100}};

    /** Cac o cua bieu do xu huong: ngay -> 14 ngay den ngay chon; thang -> tung ngay cua thang; nam -> 12 thang */
    public static List<ReportPeriod> trendCells(ReportPeriod period) {
        List<ReportPeriod> out = new ArrayList<>();
        switch (period.grain()) {
            case DAY -> { for (int i = 13; i >= 0; i--) out.add(period.shift(-i)); }
            case MONTH -> { for (LocalDate d = period.from(); d.isBefore(period.toExclusive()); d = d.plusDays(1)) out.add(ReportPeriod.of(ReportPeriod.Grain.DAY, d)); }
            case YEAR -> { for (int i = 0; i < 12; i++) out.add(ReportPeriod.of(ReportPeriod.Grain.MONTH, period.from().plusMonths(i))); }
        }
        return out;
    }

    /** Ngay bat dau can tai du lieu (bieu do ngay keo ve 13 ngay truoc) */
    public static LocalDate loadFrom(ReportPeriod period) {
        return trendCells(period).get(0).from();
    }

    /**
     * @param checks cac luot tu loadFrom(period) den het ky (moi nhat truoc)
     * @param filter bo loc danh sach (da normalizeFilter)
     */
    public static AiAccuracyReport build(List<RoomPhotoCheck> checks, ReportPeriod period, String filter) {
        List<RoomPhotoCheck> inPeriod = checks.stream().filter(c -> period.contains(c.getCreatedAt().toLocalDate())).toList();
        int matched = 0, missed = 0, falseAlarm = 0, pp = 0, ff = 0, auto = 0, notCompared = 0, other = 0, scoreSum = 0, scoreN = 0;
        Map<String, Integer> counts = new LinkedHashMap<>();
        FILTERS.forEach(f -> counts.put(f, 0));
        List<RoomPhotoCheck> rows = new ArrayList<>();
        for (RoomPhotoCheck c : inPeriod) {
            Outcome o = outcome(c);
            switch (o) {
                case KHOP -> {
                    matched++;
                    if (c.getVerdict() == RoomPhotoCheck.Verdict.PASS) pp++; else ff++;
                }
                case BO_SOT -> missed++;
                case BAO_NHAM -> falseAlarm++;
                case TU_DUYET -> auto++;
                case CHUA_SO -> notCompared++;
                case KHAC -> other++;
            }
            if (c.getScore() != null && o != Outcome.KHAC) {
                scoreSum += c.getScore();
                scoreN++;
            }
            List<String> keys = keys(o);
            keys.forEach(k -> counts.merge(k, 1, Integer::sum));
            if (keys.contains(filter)) {
                rows.add(c);
            }
        }
        List<Band> bands = new ArrayList<>();
        for (int[] b : BANDS) {
            int bc = 0, bm = 0, bt = 0;
            for (RoomPhotoCheck c : inPeriod) {
                if (c.getScore() == null || c.getScore() < b[0] || c.getScore() > b[1]) {
                    continue;
                }
                Outcome o = outcome(c);
                if (o == Outcome.KHAC) {
                    continue;
                }
                bt++;
                if (o == Outcome.KHOP || o == Outcome.BO_SOT || o == Outcome.BAO_NHAM) {
                    bc++;
                    if (o == Outcome.KHOP) bm++;
                }
            }
            bands.add(new Band(b[0] + "–" + b[1], b[0], b[1], bc, bm, bt));
        }
        List<Bucket> trend = new ArrayList<>();
        for (ReportPeriod cell : trendCells(period)) {
            int t = 0, cmp = 0, m = 0, ms = 0, fa = 0;
            for (RoomPhotoCheck c : checks) {
                if (!cell.contains(c.getCreatedAt().toLocalDate())) {
                    continue;
                }
                t++;
                Outcome o = outcome(c);
                if (o == Outcome.KHOP) { cmp++; m++; }
                if (o == Outcome.BO_SOT) { cmp++; ms++; }
                if (o == Outcome.BAO_NHAM) { cmp++; fa++; }
            }
            trend.add(new Bucket(cell.shortLabel(), cell.label(), cell.grain().getParam(), cell.value(), t, cmp, m, ms, fa));
        }
        return new AiAccuracyReport(inPeriod.size(), matched + missed + falseAlarm, matched, missed, falseAlarm, pp, ff, auto,
                notCompared, other, scoreN == 0 ? null : Math.round((float) scoreSum / scoreN), bands, trend, counts, rows);
    }

    private static List<String> keys(Outcome o) {
        List<String> k = new ArrayList<>(List.of("", o.param));
        if (o == Outcome.KHOP || o == Outcome.BO_SOT || o == Outcome.BAO_NHAM) {
            k.add("doi-chieu");
        }
        if (o == Outcome.BO_SOT || o == Outcome.BAO_NHAM) {
            k.add("sai");
        }
        return k;
    }

    /** Mo ta ngan cho cot "Ket qua" */
    public static String outcomeHint(RoomPhotoCheck c) {
        return switch (outcome(c)) {
            case KHOP -> "AI và người kiểm cùng kết luận";
            case BO_SOT -> "AI cho đạt, người kiểm bắt làm lại";
            case BAO_NHAM -> "AI báo lỗi, người kiểm cho đạt";
            case TU_DUYET -> "AI chấm đạt đủ điều kiện, phòng sạch ngay";
            case CHUA_SO -> c.getCreatedAt().isAfter(LocalDateTime.now().minusDays(2)) && c.getVerdict() == RoomPhotoCheck.Verdict.PASS
                    ? "Đang chờ người kiểm" : "Nhân viên làm lại / chụp lại, không có người kiểm";
            case KHAC -> switch (c.getVerdict()) {
                case UNSURE -> "Ảnh chưa đủ để AI kết luận";
                case PRIVACY -> "Ảnh có người / giấy tờ, đã xóa";
                default -> "AI tắt hoặc lỗi khi chấm";
            };
        };
    }
}

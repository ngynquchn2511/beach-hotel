package com.hotel.util;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Ky bao cao dung chung cho moi bieu do trang quan tri: xem theo NGAY / THANG / NAM.
 * Tham so URL: ky=ngay|thang|nam, ngay=2026-12-04 | 2026-12 | 2026 (bo chon ky fragments/period :: picker).
 */
public record ReportPeriod(Grain grain, LocalDate anchor) {

    public enum Grain {
        DAY("ngay", "Ngày"), MONTH("thang", "Tháng"), YEAR("nam", "Năm");

        private final String param;
        private final String label;

        Grain(String param, String label) {
            this.param = param;
            this.label = label;
        }

        public String getParam() {
            return param;
        }

        public String getLabel() {
            return label;
        }

        public static Grain of(String param, Grain fallback) {
            for (Grain g : values()) {
                if (g.param.equalsIgnoreCase(param == null ? "" : param.trim())) {
                    return g;
                }
            }
            return fallback;
        }
    }

    public static final Set<Grain> ALL = EnumSet.allOf(Grain.class);

    private static final DateTimeFormatter DMY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter DM = DateTimeFormatter.ofPattern("dd/MM");

    public ReportPeriod {
        anchor = switch (grain) {
            case DAY -> anchor;
            case MONTH -> anchor.withDayOfMonth(1);
            case YEAR -> anchor.withDayOfYear(1);
        };
    }

    public static ReportPeriod of(Grain grain, LocalDate day) {
        return new ReportPeriod(grain, day);
    }

    public static ReportPeriod month(YearMonth m) {
        return new ReportPeriod(Grain.MONTH, m.atDay(1));
    }

    /** Doc tu tham so URL; gia tri sai / thieu -> ky hien tai cua grain do. Grain khong duoc phep -> fallback. */
    public static ReportPeriod parse(String ky, String value, Grain fallback, Set<Grain> allowed, LocalDate today) {
        Grain g = Grain.of(ky, fallback);
        if (!allowed.contains(g)) {
            g = fallback;
        }
        LocalDate day = today;
        String v = value == null ? "" : value.trim();
        try {
            if (v.matches("\\d{4}-\\d{2}-\\d{2}")) {
                day = LocalDate.parse(v);
            } else if (v.matches("\\d{4}-\\d{2}")) {
                day = YearMonth.parse(v).atDay(1);
            } else if (v.matches("\\d{4}")) {
                int y = Integer.parseInt(v);
                day = y == today.getYear() ? today : LocalDate.of(y, 1, 1);
            }
        } catch (RuntimeException ignored) {
            day = today;
        }
        return new ReportPeriod(g, day);
    }

    public static ReportPeriod parse(String ky, String value, Grain fallback, LocalDate today) {
        return parse(ky, value, fallback, ALL, today);
    }

    public LocalDate from() {
        return anchor;
    }

    public LocalDate toExclusive() {
        return switch (grain) {
            case DAY -> anchor.plusDays(1);
            case MONTH -> anchor.plusMonths(1);
            case YEAR -> anchor.plusYears(1);
        };
    }

    public LocalDate to() {
        return toExclusive().minusDays(1);
    }

    public int days() {
        return (int) java.time.temporal.ChronoUnit.DAYS.between(from(), toExclusive());
    }

    public ReportPeriod previous() {
        return shift(-1);
    }

    public ReportPeriod next() {
        return shift(1);
    }

    public ReportPeriod shift(int n) {
        return new ReportPeriod(grain, switch (grain) {
            case DAY -> anchor.plusDays(n);
            case MONTH -> anchor.plusMonths(n);
            case YEAR -> anchor.plusYears(n);
        });
    }

    public ReportPeriod lastYear() {
        return new ReportPeriod(grain, anchor.minusYears(1));
    }

    /** Doi kieu xem, giu moc gan nhat: 04/12/2026 -> thang 12/2026 -> nam 2026; quay lai ngay -> ngay 1 (hoac hom nay neu cung ky). */
    public ReportPeriod withGrain(Grain g, LocalDate today) {
        if (g == grain) {
            return this;
        }
        ReportPeriod p = new ReportPeriod(g, anchor);
        return !today.isBefore(from()) && today.isBefore(toExclusive()) ? new ReportPeriod(g, today) : p;
    }

    public ReportPeriod withGrain(Grain g) {
        return withGrain(g, LocalDate.now());
    }

    public boolean contains(LocalDate d) {
        return !d.isBefore(from()) && d.isBefore(toExclusive());
    }

    public boolean isCurrent() {
        return contains(LocalDate.now());
    }

    public YearMonth yearMonth() {
        return YearMonth.from(anchor);
    }

    /** Gia tri cho tham so ?ngay= */
    public String value() {
        return switch (grain) {
            case DAY -> anchor.toString();
            case MONTH -> YearMonth.from(anchor).toString();
            case YEAR -> String.valueOf(anchor.getYear());
        };
    }

    public String label() {
        return switch (grain) {
            case DAY -> anchor.format(DMY);
            case MONTH -> "Tháng " + anchor.getMonthValue() + "/" + anchor.getYear();
            case YEAR -> "Năm " + anchor.getYear();
        };
    }

    /** Nhan ngan cho cot / truc bieu do */
    public String shortLabel() {
        return switch (grain) {
            case DAY -> anchor.format(DM);
            case MONTH -> anchor.getMonthValue() + "/" + (anchor.getYear() % 100);
            case YEAR -> String.valueOf(anchor.getYear());
        };
    }

    public String previousName() {
        return switch (grain) {
            case DAY -> "hôm trước";
            case MONTH -> "tháng trước";
            case YEAR -> "năm trước";
        };
    }

    /** "cung ky nam truoc" voi ngay / thang; voi nam thi ky truoc chinh la nam truoc -> so voi 2 nam truoc */
    public ReportPeriod comparePeriod() {
        return grain == Grain.YEAR ? shift(-2) : lastYear();
    }

    public String compareName() {
        return grain == Grain.YEAR ? "2 năm trước" : "cùng kỳ";
    }

    /** Cac o cua bieu do xu huong: ngay -> 30 ngay toi ngay chon; thang -> 12 thang toi thang chon; nam -> 12 thang cua nam */
    public List<ReportPeriod> trend() {
        List<ReportPeriod> out = new ArrayList<>();
        switch (grain) {
            case DAY -> { for (int i = 29; i >= 0; i--) out.add(shift(-i)); }
            case MONTH -> { for (int i = 11; i >= 0; i--) out.add(shift(-i)); }
            case YEAR -> { for (int i = 0; i < 12; i++) out.add(new ReportPeriod(Grain.MONTH, anchor.plusMonths(i))); }
        }
        return out;
    }

    public String trendTitle() {
        return switch (grain) {
            case DAY -> "30 ngày đến " + anchor.format(DM);
            case MONTH -> "12 tháng gần nhất";
            case YEAR -> "Các tháng của năm " + anchor.getYear();
        };
    }

    /** Nam cho o chon nam: 5 nam truoc -> nam sau */
    public List<Integer> yearOptions() {
        int now = LocalDate.now().getYear();
        List<Integer> ys = new ArrayList<>();
        for (int y = Math.min(now, anchor.getYear()) - 5; y <= Math.max(now, anchor.getYear()) + 1; y++) {
            ys.add(y);
        }
        return ys;
    }
}

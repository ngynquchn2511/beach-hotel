package com.hotel.service;

import com.hotel.entity.HousekeepingLog;
import com.hotel.entity.RoomPhotoCheck;
import com.hotel.util.ReportPeriod;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

// Du lieu trang "Lich su don phong" / "Phong toi da don": so lieu ky, bieu do so phong theo ngay (thang), ly do phai lam lai,
// dem theo ket qua (de loc), cac luot nhom theo ngay + chenh lech thoi gian so voi trung binh cung loai phong.
public record HousekeepingHistory(Summary summary, List<Bar> bars, String barsCaption, List<Reason> reasons,
                                  Map<String, Long> counts, List<Day> days, Map<Long, Long> deltaMinutes) {

    // Bo loc ket qua tren trang (tham so kq)
    public static final List<String> FILTERS = List.of("", "lam-lai", "ai", "dat", "thang");

    public record Summary(int cleans, int failed, int autoPassed, int direct, long totalMinutes, Long avgMinutes, Integer avgScore,
                          int workDays) {
        // Ty le dat ngay trong cac luot co kiem (khong tinh "khong qua kiem")
        public Integer passRate() {
            int inspected = cleans - direct;
            return inspected == 0 ? null : (int) Math.round((inspected - failed) * 100.0 / inspected);
        }

        public String totalTime() {
            return totalMinutes < 60 ? totalMinutes + "′" : (totalMinutes / 60) + " giờ " + (totalMinutes % 60) + "′";
        }

        public String perDay() {
            return workDays == 0 ? "0" : String.format(Locale.ROOT, "%.1f", (double) cleans / workDays).replace('.', ',');
        }
    }

    // 1 cot bieu do: so luot dat + chua dat
    public record Bar(String label, String tip, int passed, int failed, boolean today) {
        public int total() {
            return passed + failed;
        }
    }

    // Ly do phai lam lai (ghi chu nguoi kiem), so lan + cac phong
    public record Reason(String note, long count, List<String> rooms) {
    }

    public record Day(LocalDate date, List<HousekeepingLog> logs, long minutes, int failed) {
        public String time() {
            return minutes < 60 ? minutes + "′" : (minutes / 60) + " giờ " + (minutes % 60) + "′";
        }
    }

    public int maxBar() {
        return Math.max(1, bars.stream().mapToInt(Bar::total).max().orElse(1));
    }

    public static HousekeepingHistory build(List<HousekeepingLog> logs, Map<Long, RoomPhotoCheck> checks, ReportPeriod period,
                                            String filter, LocalDate today) {
        Predicate<HousekeepingLog> auto = l -> checks.containsKey(l.getId()) && checks.get(l.getId()).isAutoPassed();

        // So lieu tong
        int failed = count(logs, l -> l.getResult() == HousekeepingLog.Result.FAILED);
        int direct = count(logs, l -> l.getResult() == HousekeepingLog.Result.DIRECT);
        long total = logs.stream().map(HousekeepingLog::getMinutes).filter(Objects::nonNull).mapToLong(Long::longValue).sum();
        long timed = logs.stream().map(HousekeepingLog::getMinutes).filter(Objects::nonNull).count();
        OptionalDouble score = checks.values().stream().map(RoomPhotoCheck::getScore).filter(Objects::nonNull).mapToInt(Integer::intValue).average();
        int workDays = (int) logs.stream().map(l -> l.getFinishedAt().toLocalDate()).distinct().count();
        Summary summary = new Summary(logs.size(), failed, count(logs, auto), direct, total, timed == 0 ? null : Math.round((double) total / timed),
                score.isPresent() ? (int) Math.round(score.getAsDouble()) : null, workDays);

        // Bieu do: ky thang -> tung ngay; ky nam -> tung thang; ky ngay -> khong ve
        List<Bar> bars = new ArrayList<>();
        String caption = null;
        if (period.grain() == ReportPeriod.Grain.MONTH) {
            caption = "Số phòng mỗi ngày";
            for (LocalDate d = period.from(); !d.isAfter(period.to()); d = d.plusDays(1)) {
                LocalDate day = d;
                List<HousekeepingLog> ofDay = logs.stream().filter(l -> l.getFinishedAt().toLocalDate().equals(day)).toList();
                int f = count(ofDay, l -> l.getResult() == HousekeepingLog.Result.FAILED);
                bars.add(new Bar(String.valueOf(d.getDayOfMonth()), String.format("%02d/%02d: %d phòng%s", d.getDayOfMonth(), d.getMonthValue(),
                        ofDay.size(), f > 0 ? ", " + f + " làm lại" : ""), ofDay.size() - f, f, d.equals(today)));
            }
        } else if (period.grain() == ReportPeriod.Grain.YEAR) {
            caption = "Số phòng mỗi tháng";
            for (int m = 1; m <= 12; m++) {
                YearMonth ym = YearMonth.of(period.from().getYear(), m);
                List<HousekeepingLog> ofMonth = logs.stream().filter(l -> YearMonth.from(l.getFinishedAt()).equals(ym)).toList();
                int f = count(ofMonth, l -> l.getResult() == HousekeepingLog.Result.FAILED);
                bars.add(new Bar("T" + m, "Tháng " + m + ": " + ofMonth.size() + " phòng" + (f > 0 ? ", " + f + " làm lại" : ""),
                        ofMonth.size() - f, f, ym.equals(YearMonth.from(today))));
            }
        }

        // Ly do phai lam lai hay gap nhat
        List<Reason> reasons = logs.stream().filter(l -> l.getResult() == HousekeepingLog.Result.FAILED && l.getNote() != null && !l.getNote().isBlank())
                .collect(Collectors.groupingBy(l -> l.getNote().trim(), LinkedHashMap::new, Collectors.toList()))
                .entrySet().stream()
                .map(e -> new Reason(e.getKey(), e.getValue().size(), e.getValue().stream().map(l -> l.getRoom().getRoomNumber()).distinct().toList()))
                .sorted(Comparator.comparingLong(Reason::count).reversed()).limit(5).toList();

        // Dem theo bo loc
        Map<String, Long> counts = new LinkedHashMap<>();
        for (String f : FILTERS) {
            counts.put(f, (long) count(logs, matcher(f, auto)));
        }

        // Thoi gian trung binh tung loai phong (trong ky) -> chenh lech moi luot
        Map<String, Double> typeAvg = logs.stream().filter(l -> l.getMinutes() != null)
                .collect(Collectors.groupingBy(HousekeepingHistory::typeKey, Collectors.averagingLong(HousekeepingLog::getMinutes)));
        Map<String, Long> typeCount = logs.stream().filter(l -> l.getMinutes() != null)
                .collect(Collectors.groupingBy(HousekeepingHistory::typeKey, Collectors.counting()));
        Map<Long, Long> delta = new HashMap<>();
        for (HousekeepingLog l : logs) {
            String k = typeKey(l);
            if (l.getMinutes() != null && typeCount.getOrDefault(k, 0L) >= 3) {
                delta.put(l.getId(), Math.round(l.getMinutes() - typeAvg.get(k)));
            }
        }

        // Cac luot (da loc) nhom theo ngay, moi nhat truoc
        List<Day> days = logs.stream().filter(matcher(filter, auto))
                .collect(Collectors.groupingBy(l -> l.getFinishedAt().toLocalDate(), TreeMap::new, Collectors.toList()))
                .descendingMap().entrySet().stream()
                .map(e -> new Day(e.getKey(), e.getValue(),
                        e.getValue().stream().map(HousekeepingLog::getMinutes).filter(Objects::nonNull).mapToLong(Long::longValue).sum(),
                        count(e.getValue(), l -> l.getResult() == HousekeepingLog.Result.FAILED)))
                .toList();
        return new HousekeepingHistory(summary, bars, caption, reasons, counts, days, delta);
    }

    public static String normalizeFilter(String kq) {
        return kq != null && FILTERS.contains(kq) ? kq : "";
    }

    private static Predicate<HousekeepingLog> matcher(String filter, Predicate<HousekeepingLog> auto) {
        return switch (filter == null ? "" : filter) {
            case "lam-lai" -> l -> l.getResult() == HousekeepingLog.Result.FAILED;
            case "ai" -> auto;
            case "dat" -> l -> l.getResult() == HousekeepingLog.Result.PASSED && !auto.test(l);
            case "thang" -> l -> l.getResult() == HousekeepingLog.Result.DIRECT;
            default -> l -> true;
        };
    }

    private static String typeKey(HousekeepingLog l) {
        return l.getRoom().getRoomType() == null ? "" : String.valueOf(l.getRoom().getRoomType().getId());
    }

    private static int count(List<HousekeepingLog> logs, Predicate<HousekeepingLog> p) {
        return (int) logs.stream().filter(p).count();
    }
}

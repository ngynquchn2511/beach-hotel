package com.hotel.controller;

import com.hotel.entity.ChargeType;
import com.hotel.entity.Expense;
import com.hotel.service.ProfitService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.math.BigDecimal;
import com.hotel.util.ReportPeriod;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

// Bao cao lai lo theo thang + xu huong 12 thang (ADMIN + ACCOUNTANT theo /admin/accounting/**)
@Controller
@RequestMapping("/admin/accounting/pnl")
public class AdminProfitController {

    private final ProfitService profitService;
    private final com.hotel.service.BudgetService budgetService;
    private com.hotel.service.RoomTypePerformanceService roomTypePerformance;

    public AdminProfitController(ProfitService profitService, com.hotel.service.BudgetService budgetService) {
        this.profitService = profitService;
        this.budgetService = budgetService;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setRoomTypePerformance(com.hotel.service.RoomTypePerformanceService roomTypePerformance) {
        this.roomTypePerformance = roomTypePerformance;
    }

    // Xem theo ngay / thang / nam: ?ky=ngay|thang|nam&ngay=... (bo chon ky dung chung). ?month=yyyy-MM giu cho link cu.
    @GetMapping
    public String page(@RequestParam(required = false) String ky, @RequestParam(required = false) String ngay,
                       @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth month, Model model) {
        ReportPeriod period = period(ky, ngay, month);
        ProfitService.PeriodReport report = profitService.periodReport(period);
        model.addAttribute("period", period);
        model.addAttribute("month", period.yearMonth());
        model.addAttribute("report", report);
        model.addAttribute("chargeTypes", ChargeType.values());
        model.addAttribute("expenseCategories", Expense.Category.values());
        model.addAttribute("hasCosts", report.trend().stream().anyMatch(p -> p.totalCost().signum() > 0)
                || report.current().totalCost().signum() > 0);
        // Ke hoach dat theo thang -> chi so sanh khi xem 1 thang
        if (period.grain() == ReportPeriod.Grain.MONTH) {
            budgetService.variance(report.current()).ifPresent(v -> model.addAttribute("variance", v));
        }
        model.addAttribute("roomTypes", roomTypePerformance.range(period.from(), period.toExclusive()));
        return "admin/accounting/pnl";
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> export(@RequestParam(required = false) String ky, @RequestParam(required = false) String ngay,
                                         @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth month) {
        ReportPeriod period = period(ky, ngay, month);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"lai-lo-" + period.value() + ".xlsx\"")
                .body(profitService.excel(period));
    }

    // ===== So sanh cung ky giua cac nam: /admin/accounting/pnl/so-sanh?nam=2026&soVoi=2024&ky=6-dau (hoac ky=tuy-chon&tu=3&den=8) =====

    // Cac kieu ky dung san (gia tri tham so -> nhan)
    public static final java.util.LinkedHashMap<String, String> RANGES = new java.util.LinkedHashMap<>();

    static {
        RANGES.put("luy-ke", "Lũy kế từ đầu năm");
        RANGES.put("ca-nam", "Cả năm");
        RANGES.put("6-dau", "6 tháng đầu năm");
        RANGES.put("6-cuoi", "6 tháng cuối năm");
        RANGES.put("q1", "Quý 1");
        RANGES.put("q2", "Quý 2");
        RANGES.put("q3", "Quý 3");
        RANGES.put("q4", "Quý 4");
        RANGES.put("thang", "1 tháng");
        RANGES.put("tuy-chon", "Tùy chọn");
    }

    public record CompareQuery(int yearA, int yearB, String ky, int fromMonth, int toMonth, String label) {
    }

    static CompareQuery compareQuery(Integer nam, Integer soVoi, String ky, Integer tu, Integer den, List<Integer> years, LocalDate today) {
        int a = nam != null && years.contains(nam) ? nam : today.getYear();
        int b = soVoi != null && years.contains(soVoi) ? soVoi : a - 1;
        String k = ky != null && RANGES.containsKey(ky) ? ky : "luy-ke";
        int cm = today.getMonthValue();
        int f = clampMonth(tu, 1), t = clampMonth(den, 12);
        int[] r = switch (k) {
            case "ca-nam" -> new int[]{1, 12};
            case "6-dau" -> new int[]{1, 6};
            case "6-cuoi" -> new int[]{7, 12};
            case "q1" -> new int[]{1, 3};
            case "q2" -> new int[]{4, 6};
            case "q3" -> new int[]{7, 9};
            case "q4" -> new int[]{10, 12};
            case "thang" -> new int[]{clampMonth(tu, cm), clampMonth(tu, cm)};
            case "tuy-chon" -> new int[]{Math.min(f, t), Math.max(f, t)};
            default -> new int[]{1, a == today.getYear() || b == today.getYear() ? cm : 12};
        };
        String label = switch (k) {
            case "luy-ke" -> "lũy kế tháng 1 - " + r[1];
            case "thang" -> "tháng " + r[0];
            case "tuy-chon" -> r[0] == r[1] ? "tháng " + r[0] : "tháng " + r[0] + " - " + r[1];
            default -> RANGES.get(k).toLowerCase(new java.util.Locale("vi"));
        };
        return new CompareQuery(a, b, k, r[0], r[1], label);
    }

    private static int clampMonth(Integer m, int fallback) {
        return m == null || m < 1 || m > 12 ? fallback : m;
    }

    @GetMapping("/so-sanh")
    public String compare(@RequestParam(required = false) Integer nam, @RequestParam(required = false) Integer soVoi,
                          @RequestParam(required = false) String ky, @RequestParam(required = false) Integer tu,
                          @RequestParam(required = false) Integer den, Model model) {
        LocalDate today = LocalDate.now();
        List<Integer> years = profitService.availableYears(today);
        CompareQuery q = compareQuery(nam, soVoi, ky, tu, den, years, today);
        ProfitService.YearCompare c = profitService.compareYears(q.yearA(), q.yearB(), q.fromMonth(), q.toMonth(), years, today);
        model.addAttribute("q", q);
        model.addAttribute("c", c);
        model.addAttribute("years", years);
        model.addAttribute("ranges", RANGES);
        model.addAttribute("items", ProfitService.lineItems(c.totalA(), c.totalB()));
        return "admin/accounting/pnl-compare";
    }

    @GetMapping("/so-sanh/export")
    public ResponseEntity<byte[]> compareExport(@RequestParam(required = false) Integer nam, @RequestParam(required = false) Integer soVoi,
                                                @RequestParam(required = false) String ky, @RequestParam(required = false) Integer tu,
                                                @RequestParam(required = false) Integer den) {
        LocalDate today = LocalDate.now();
        List<Integer> years = profitService.availableYears(today);
        CompareQuery q = compareQuery(nam, soVoi, ky, tu, den, years, today);
        ProfitService.YearCompare c = profitService.compareYears(q.yearA(), q.yearB(), q.fromMonth(), q.toMonth(), years, today);
        String file = "so-sanh-lai-lo-" + q.yearA() + "-" + q.yearB() + "-thang-" + q.fromMonth() + "-" + q.toMonth() + ".xlsx";
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file + "\"")
                .body(profitService.compareExcel(c, q.label()));
    }

    // % thay doi a so voi b (null = b bang 0)
    public static Double pct(BigDecimal a, BigDecimal b) {
        if (a == null || b == null || b.signum() == 0) {
            return null;
        }
        return a.subtract(b).multiply(BigDecimal.valueOf(100)).divide(b.abs(), 1, java.math.RoundingMode.HALF_UP).doubleValue();
    }

    public static String pctText(Double p) {
        if (p == null) {
            return "—";
        }
        return (p > 0 ? "+" : p < 0 ? "−" : "") + String.format(new java.util.Locale("vi"), "%.1f", Math.abs(p)) + "%";
    }

    private static ReportPeriod period(String ky, String ngay, YearMonth month) {
        if (month != null && ky == null) {
            return ReportPeriod.month(month);
        }
        return ReportPeriod.parse(ky, ngay, ReportPeriod.Grain.MONTH, LocalDate.now());
    }

    // Tien rut gon cho the so lieu: 428.564.350 -> "428,6 tr", 1.360.000.000 -> "1,36 tỷ", -200.345.600 -> "−200,3 tr"
    public static String money(BigDecimal v) {
        if (v == null) {
            return "0";
        }
        double d = v.doubleValue(), a = Math.abs(d);
        String sign = d < 0 ? "−" : "";
        java.text.DecimalFormatSymbols vi = new java.text.DecimalFormatSymbols();
        vi.setDecimalSeparator(',');
        vi.setGroupingSeparator('.');
        if (a >= 1e9) {
            return sign + new java.text.DecimalFormat("#,##0.##", vi).format(a / 1e9) + " tỷ";
        }
        if (a >= 1e6) {
            return sign + new java.text.DecimalFormat("#,##0.#", vi).format(a / 1e6) + " tr";
        }
        return sign + new java.text.DecimalFormat("#,##0", vi).format(a);
    }

    // Chenh lech co dau: "+12,5 tr" / "−213,4 tr"
    public static String signedMoney(BigDecimal v) {
        return v == null ? "0" : (v.signum() > 0 ? "+" : "") + money(v);
    }

    // Lay gia tri theo khoa, khong co thi 0 (dung trong template)
    public static BigDecimal of(java.util.Map<?, BigDecimal> map, Object key) {
        BigDecimal v = map.get(key);
        return v == null ? BigDecimal.ZERO : v;
    }
}

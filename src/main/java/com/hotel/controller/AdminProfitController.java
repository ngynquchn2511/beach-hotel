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

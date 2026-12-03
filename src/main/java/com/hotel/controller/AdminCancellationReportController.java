package com.hotel.controller;

import com.hotel.service.CancellationReportService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.YearMonth;

// Bao cao huy / khong den (ADMIN, STAFF, ACCOUNTANT). Mac dinh 6 thang gan nhat
@Controller
@RequestMapping("/admin/reports/cancellations")
public class AdminCancellationReportController {

    private static final int MAX_MONTHS = 24;

    private final CancellationReportService reportService;

    public AdminCancellationReportController(CancellationReportService reportService) {
        this.reportService = reportService;
    }

    // Xem theo ngay / thang / nam (?ky=&ngay=); link cu ?from=&to= (khoang thang) van dung duoc
    @GetMapping
    public String page(@RequestParam(required = false) String ky, @RequestParam(required = false) String ngay,
                       @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth from,
                       @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth to, Model model) {
        com.hotel.util.ReportPeriod period = com.hotel.util.ReportPeriod.parse(ky, ngay, com.hotel.util.ReportPeriod.Grain.MONTH, java.time.LocalDate.now());
        if (ky == null && (from != null || to != null)) {
            YearMonth[] range = range(from, to);
            model.addAttribute("report", reportService.build(range[0], range[1]));
            period = com.hotel.util.ReportPeriod.month(range[1]);
            model.addAttribute("rangeLabel", range[0].getMonthValue() + "/" + range[0].getYear() + " → " + range[1].getMonthValue() + "/" + range[1].getYear());
        } else {
            model.addAttribute("report", reportService.build(period));
        }
        model.addAttribute("period", period);
        model.addAttribute("lateHours", CancellationReportService.LATE_CANCEL_HOURS);
        return "admin/reports/cancellations";
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> export(@RequestParam(required = false) String ky, @RequestParam(required = false) String ngay,
                                         @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth from,
                                         @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth to) {
        byte[] body;
        String name;
        if (ky == null && (from != null || to != null)) {
            YearMonth[] range = range(from, to);
            body = reportService.excel(range[0], range[1]);
            name = range[0] + "-" + range[1];
        } else {
            com.hotel.util.ReportPeriod period = com.hotel.util.ReportPeriod.parse(ky, ngay, com.hotel.util.ReportPeriod.Grain.MONTH, java.time.LocalDate.now());
            body = reportService.excel(period);
            name = period.value();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"huy-khong-den-" + name + ".xlsx\"")
                .body(body);
    }

    // Dao lai neu nhap nguoc, gioi han toi da 24 thang
    static YearMonth[] range(YearMonth from, YearMonth to) {
        YearMonth t = to != null ? to : YearMonth.now();
        YearMonth f = from != null ? from : t.minusMonths(5);
        if (f.isAfter(t)) {
            YearMonth x = f;
            f = t;
            t = x;
        }
        if (f.plusMonths(MAX_MONTHS - 1).isBefore(t)) {
            f = t.minusMonths(MAX_MONTHS - 1);
        }
        return new YearMonth[]{f, t};
    }
}

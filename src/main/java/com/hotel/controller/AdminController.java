package com.hotel.controller;

import com.hotel.entity.BookingStatus;
import com.hotel.entity.PaymentMethod;
import com.hotel.entity.RoomStatus;
import com.hotel.service.BookingService;
import com.hotel.service.PaymentService;
import com.hotel.service.RevenueExportService;
import com.hotel.service.RoomService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Controller
public class AdminController {

    // So ngay mac dinh khi admin chua chon khoang ngay loc thong ke
    private static final int DEFAULT_RANGE_DAYS = 29;

    private final RoomService roomService;
    private final BookingService bookingService;
    private final PaymentService paymentService;
    private final RevenueExportService revenueExportService;
    private final com.hotel.service.ReportService reportService;

    public AdminController(RoomService roomService, BookingService bookingService, PaymentService paymentService,
                           RevenueExportService revenueExportService, com.hotel.service.ReportService reportService) {
        this.reportService = reportService;
        this.roomService = roomService;
        this.bookingService = bookingService;
        this.paymentService = paymentService;
        this.revenueExportService = revenueExportService;
    }

    private com.hotel.service.PeriodComparisonService periodComparisonService;

    @org.springframework.beans.factory.annotation.Autowired
    void setPeriodComparisonService(com.hotel.service.PeriodComparisonService periodComparisonService) {
        this.periodComparisonService = periodComparisonService;
    }

    private com.hotel.service.StaffShiftService staffShiftService;

    @org.springframework.beans.factory.annotation.Autowired
    void setStaffShiftService(com.hotel.service.StaffShiftService staffShiftService) {
        this.staffShiftService = staffShiftService;
    }

    private com.hotel.service.ExecutiveBoardService executiveBoardService;

    @org.springframework.beans.factory.annotation.Autowired
    void setExecutiveBoardService(com.hotel.service.ExecutiveBoardService executiveBoardService) {
        this.executiveBoardService = executiveBoardService;
    }

    @GetMapping("/admin/dashboard")
    public String dashboard(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) String ky, @RequestParam(required = false) String ngay,
            org.springframework.security.core.Authentication auth,
            Model model) {

        // Bang dieu hanh: viec van hanh cho quan tri / le tan, lai lo + luong cho quan tri / ke toan
        if (executiveBoardService != null) {
            boolean admin = hasRole(auth, "ROLE_ADMIN");
            boolean operations = admin || hasRole(auth, "ROLE_STAFF");
            boolean finance = admin || hasRole(auth, "ROLE_ACCOUNTANT");
            model.addAttribute("board", executiveBoardService.build(java.time.LocalDateTime.now(), operations, finance));
            model.addAttribute("boardOperations", operations);
        }

        // Phan tich theo ky: bo chon chung Ngay / Thang / Nam (mac dinh thang nay); ?fromDate=&toDate= cu van dung
        com.hotel.util.ReportPeriod period = com.hotel.util.ReportPeriod.parse(ky, ngay, com.hotel.util.ReportPeriod.Grain.MONTH, LocalDate.now());
        model.addAttribute("period", period);
        if (ky == null && (fromDate != null || toDate != null)) {
            LocalDate[] range = normalizeRange(fromDate, toDate);
            fromDate = range[0];
            toDate = range[1];
            model.addAttribute("rangeLabel", fromDate.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")) + " – "
                    + toDate.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")));
        } else {
            fromDate = period.from();
            toDate = period.to();
        }
        model.addAttribute("fromDate", fromDate);
        model.addAttribute("toDate", toDate);

        if (staffShiftService != null) {
            model.addAttribute("onDuty", staffShiftService.onDuty(java.time.LocalDateTime.now()));
        }
        model.addAttribute("totalRooms", roomService.findAll().size());
        model.addAttribute("availableRooms", roomService.countByStatus(RoomStatus.AVAILABLE));
        model.addAttribute("occupiedRooms", roomService.countByStatus(RoomStatus.OCCUPIED));
        model.addAttribute("notReadyRooms", roomService.countByStatus(RoomStatus.NOT_READY));
        model.addAttribute("maintenanceRooms", roomService.countByStatus(RoomStatus.MAINTENANCE));

        long pendingBookings = bookingService.findAllBookings().stream()
                .filter(b -> b.getStatus() == BookingStatus.PENDING)
                .count();
        model.addAttribute("pendingBookings", pendingBookings);

        // Bieu do tron: ty le don theo trang thai, trong khoang ngay da chon
        Map<BookingStatus, Long> statusCounts = bookingService.getBookingStatusCounts(fromDate, toDate);
        List<String> bookingStatusLabels = new ArrayList<>();
        List<Long> bookingStatusData = new ArrayList<>();
        statusCounts.forEach((status, count) -> {
            bookingStatusLabels.add(status.getVietnameseLabel());
            bookingStatusData.add(count);
        });
        model.addAttribute("bookingStatusLabels", bookingStatusLabels);
        model.addAttribute("bookingStatusData", bookingStatusData);

        // Bieu do cot: doanh thu theo loai phong, trong khoang ngay da chon
        Map<String, BigDecimal> revenueByRoomType = bookingService.getRevenueByRoomType(fromDate, toDate);
        model.addAttribute("roomTypeLabels", new ArrayList<>(revenueByRoomType.keySet()));
        model.addAttribute("roomTypeRevenueData", new ArrayList<>(revenueByRoomType.values()));

        // Bieu do duong: doanh thu theo ngay/thang trong khoang ngay da chon
        Map<String, BigDecimal> revenueTrend = bookingService.getRevenueTrend(fromDate, toDate);
        model.addAttribute("trendLabels", new ArrayList<>(revenueTrend.keySet()));
        model.addAttribute("trendData", new ArrayList<>(revenueTrend.values()));

        // Tien thuc te da thu khi check-out (theo ngay thanh toan), chia theo phuong thuc
        Map<PaymentMethod, BigDecimal> paidByMethod = paymentService.getPaidRevenueByMethod(fromDate, toDate);
        model.addAttribute("paidTotal", paidByMethod.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add));
        model.addAttribute("paidCash", paidByMethod.get(PaymentMethod.CASH));
        model.addAttribute("paidTransfer", paidByMethod.get(PaymentMethod.BANK_TRANSFER));
        model.addAttribute("paidOnline", paidByMethod.get(PaymentMethod.ONLINE));

        // Huy don & hoan coc: so don cho hoan (hien tai) va tien coc giu lai trong khoang ngay
        model.addAttribute("pendingRefunds", bookingService.countPendingRefunds());
        model.addAttribute("forfeitedDeposits", bookingService.getForfeitedDeposits(fromDate, toDate));

        // Bao cao chi tiet: kenh dat, ma giam gia, huy don, dich vu them (theo ngay tao don)
        model.addAttribute("report", reportService.build(fromDate, toDate));

        // Chi so khach san: cong suat phong, ADR, RevPAR (theo ngay khach o)
        model.addAttribute("kpi", bookingService.getHotelKpi(fromDate, toDate));

        // So voi ky lien truoc (cung so ngay) va cung ky nam truoc
        if (periodComparisonService != null) {
            model.addAttribute("comparison", periodComparisonService.compare(fromDate, toDate));
        }

        return "admin/dashboard";
    }

    // Tai file Excel bao cao doanh thu theo cung khoang ngay dang loc tren dashboard
    @GetMapping("/admin/dashboard/export")
    public ResponseEntity<byte[]> exportRevenue(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) String ky, @RequestParam(required = false) String ngay) {
        LocalDate[] range;
        if (ky == null && (fromDate != null || toDate != null)) {
            range = normalizeRange(fromDate, toDate);
        } else {
            com.hotel.util.ReportPeriod period = com.hotel.util.ReportPeriod.parse(ky, ngay, com.hotel.util.ReportPeriod.Grain.MONTH, LocalDate.now());
            range = new LocalDate[]{period.from(), period.to()};
        }
        byte[] file = revenueExportService.exportRevenue(range[0], range[1]);
        String fileName = "bao-cao-doanh-thu_" + range[0] + "_" + range[1] + ".xlsx";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(fileName).build().toString())
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(file);
    }

    private static boolean hasRole(org.springframework.security.core.Authentication auth, String role) {
        return auth != null && auth.getAuthorities().stream().anyMatch(a -> role.equals(a.getAuthority()));
    }

    // Mac dinh 30 ngay gan nhat; neu chon nguoc (tu ngay > den ngay) thi dao lai
    private LocalDate[] normalizeRange(LocalDate fromDate, LocalDate toDate) {
        LocalDate today = LocalDate.now();
        if (toDate == null) {
            toDate = today;
        }
        if (fromDate == null) {
            fromDate = today.minusDays(DEFAULT_RANGE_DAYS);
        }
        if (fromDate.isAfter(toDate)) {
            return new LocalDate[]{toDate, fromDate};
        }
        return new LocalDate[]{fromDate, toDate};
    }
}

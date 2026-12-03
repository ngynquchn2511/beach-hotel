package com.hotel.controller;

import com.hotel.entity.Booking;
import com.hotel.repository.BookingRepository;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// Danh sach khach coc theo ngay (le tan, ke toan, quan tri):
//  paid    - khach da coc trong ngay (VNPay hoac le tan ghi nhan chuyen khoan / tien mat)
//  arrival - khach nhan phong ngay do co yeu cau coc: da coc chua, bao nhieu
//  due     - don cho coc het han trong ngay (can goi nhac / se tu huy)
@Controller
public class AdminDepositController {

    private final BookingRepository bookingRepository;

    public AdminDepositController(BookingRepository bookingRepository) {
        this.bookingRepository = bookingRepository;
    }

    // Ngay: 3 danh sach (da coc / khach den / het han coc) + bieu do 14 ngay;
    // Thang: khach coc trong thang + bieu do theo ngay; Nam: bang + bieu do theo thang. ?date= giu cho link cu
    @GetMapping("/admin/deposits")
    @Transactional(readOnly = true)
    public String list(@RequestParam(required = false) String ky, @RequestParam(required = false) String ngay,
                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                       @RequestParam(defaultValue = "paid") String view, @RequestParam(defaultValue = "1") int page, Model model) {
        com.hotel.util.ReportPeriod period = date != null && ky == null
                ? com.hotel.util.ReportPeriod.of(com.hotel.util.ReportPeriod.Grain.DAY, date)
                : com.hotel.util.ReportPeriod.parse(ky, ngay, com.hotel.util.ReportPeriod.Grain.DAY, LocalDate.now());
        boolean byDay = period.grain() == com.hotel.util.ReportPeriod.Grain.DAY;
        LocalDate day = period.from();
        String v = byDay ? switch (view) {
            case "arrival", "due" -> view;
            default -> "paid";
        } : "paid";
        List<Booking> list = switch (v) {
            case "arrival" -> bookingRepository.findArrivalsWithDeposit(day);
            case "due" -> bookingRepository.findDepositsDueBetween(day.atStartOfDay(), day.plusDays(1).atStartOfDay());
            default -> bookingRepository.findDepositsPaidBetween(period.from().atStartOfDay(), period.toExclusive().atStartOfDay());
        };
        BigDecimal total = list.stream().map(Booking::getDepositAmount).filter(a -> a != null).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal paidTotal = list.stream().filter(Booking::isDepositPaid).map(Booking::getDepositAmount)
                .filter(a -> a != null).reduce(BigDecimal.ZERO, BigDecimal::add);
        long online = list.stream().filter(Booking::isDepositPaidOnline).count();

        // O bieu do: ngay -> 14 ngay toi ngay dang xem; thang -> cac ngay cua thang; nam -> 12 thang
        List<com.hotel.util.ReportPeriod> cells = new ArrayList<>();
        switch (period.grain()) {
            case DAY -> {
                for (int k = 13; k >= 0; k--) {
                    cells.add(period.shift(-k));
                }
            }
            case MONTH -> {
                for (LocalDate d = period.from(); d.isBefore(period.toExclusive()); d = d.plusDays(1)) {
                    cells.add(com.hotel.util.ReportPeriod.of(com.hotel.util.ReportPeriod.Grain.DAY, d));
                }
            }
            case YEAR -> {
                for (int m = 1; m <= 12; m++) {
                    cells.add(com.hotel.util.ReportPeriod.of(com.hotel.util.ReportPeriod.Grain.MONTH, period.from().withMonth(m)));
                }
            }
        }
        LocalDate from = cells.get(0).from();
        LocalDate toEx = cells.get(cells.size() - 1).toExclusive();
        int[] counts = new int[cells.size()];
        BigDecimal[] amounts = new BigDecimal[cells.size()];
        java.util.Arrays.fill(amounts, BigDecimal.ZERO);
        for (Booking b : bookingRepository.findDepositsPaidBetween(from.atStartOfDay(), toEx.atStartOfDay())) {
            LocalDate d = b.getDepositPaidAt().toLocalDate();
            for (int i = 0; i < cells.size(); i++) {
                if (cells.get(i).contains(d)) {
                    counts[i]++;
                    amounts[i] = amounts[i].add(b.getDepositAmount() != null ? b.getDepositAmount() : BigDecimal.ZERO);
                    break;
                }
            }
        }
        List<DayTotal> days = new ArrayList<>();
        for (int i = 0; i < cells.size(); i++) {
            com.hotel.util.ReportPeriod c = cells.get(i);
            days.add(new DayTotal(c.from(), counts[i], amounts[i], c.shortLabel(), c.label(), c.grain().getParam(), c.value(),
                    byDay ? c.equals(period) : false));
        }

        model.addAttribute("period", period);
        model.addAttribute("byDay", byDay);
        model.addAttribute("day", day);
        model.addAttribute("view", v);
        model.addAttribute("list", period.grain() == com.hotel.util.ReportPeriod.Grain.YEAR ? List.of() : list);
        model.addAttribute("count", list.size());
        model.addAttribute("pager", com.hotel.util.Pager.of(list, page, 30));
        model.addAttribute("total", total);
        model.addAttribute("paidTotal", paidTotal);
        model.addAttribute("onlineCount", online);
        model.addAttribute("days", days);
        return "admin/deposits/index";
    }

    public record DayTotal(LocalDate date, int count, BigDecimal amount, String label, String title, String ky, String ngay, boolean current) {
    }
}

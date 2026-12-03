package com.hotel.controller;

import com.hotel.entity.CashShift;
import com.hotel.exception.BusinessException;
import com.hotel.security.CustomUserDetails;
import com.hotel.service.CashShiftService;
import com.hotel.service.PaymentService;
import com.hotel.util.PaginationUtil;
import com.hotel.util.Pager;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.List;

// So quy ca + ban giao ca cho le tan (ADMIN + STAFF)
@Controller
@RequestMapping("/admin/shifts")
public class AdminCashShiftController {

    private final CashShiftService cashShiftService;

    public AdminCashShiftController(CashShiftService cashShiftService) {
        this.cashShiftService = cashShiftService;
    }

    @GetMapping
    public String index(@RequestParam(defaultValue = "1") int page,
                        @RequestParam(required = false) String ky, @RequestParam(required = false) String ngay, Model model) {
        cashShiftService.current().ifPresentOrElse(shift -> {
            List<PaymentService.LedgerEntry> ledger = cashShiftService.ledger(shift);
            BigDecimal cashIn = PaymentService.totalsByMethod(ledger).get(com.hotel.entity.PaymentMethod.CASH);
            model.addAttribute("current", shift);
            model.addAttribute("ledger", ledger);
            model.addAttribute("totals", PaymentService.totalsByMethod(ledger));
            model.addAttribute("expectedCash", shift.getOpeningCash().add(cashIn));
        }, () -> cashShiftService.lastClosed().ifPresent(last -> model.addAttribute("lastClosed", last)));
        // Ca da dong trong ky (ngay / thang / nam theo gio mo ca); bieu do: tung ca, xem nam thi cong theo thang
        com.hotel.util.ReportPeriod period = com.hotel.util.ReportPeriod.parse(ky, ngay, com.hotel.util.ReportPeriod.Grain.MONTH, java.time.LocalDate.now());
        List<CashShift> inPeriod = cashShiftService.all().stream().filter(s -> !s.isOpen())
                .filter(s -> period.contains(s.getOpenedAt().toLocalDate())).toList();
        List<CashShift> asc = inPeriod.stream().sorted(java.util.Comparator.comparing(CashShift::getOpenedAt)).toList();
        List<String> labels = new java.util.ArrayList<>();
        List<String> titles = new java.util.ArrayList<>();
        List<BigDecimal> shorts = new java.util.ArrayList<>();
        List<BigDecimal> overs = new java.util.ArrayList<>();
        List<BigDecimal> cashIns = new java.util.ArrayList<>();
        java.time.format.DateTimeFormatter dm = java.time.format.DateTimeFormatter.ofPattern("dd/MM");
        java.time.format.DateTimeFormatter full = java.time.format.DateTimeFormatter.ofPattern("HH:mm dd/MM");
        if (period.grain() == com.hotel.util.ReportPeriod.Grain.YEAR) {
            for (int m = 1; m <= 12; m++) {
                int mm = m;
                List<CashShift> ofMonth = asc.stream().filter(s -> s.getOpenedAt().getMonthValue() == mm).toList();
                labels.add("T" + m);
                titles.add("Tháng " + m + " · " + ofMonth.size() + " ca");
                shorts.add(ofMonth.stream().map(CashShift::getCashDifference).filter(d -> d.signum() < 0).reduce(BigDecimal.ZERO, BigDecimal::add));
                overs.add(ofMonth.stream().map(CashShift::getCashDifference).filter(d -> d.signum() > 0).reduce(BigDecimal.ZERO, BigDecimal::add));
                cashIns.add(ofMonth.stream().map(CashShift::getCashIn).reduce(BigDecimal.ZERO, BigDecimal::add));
            }
        } else {
            for (CashShift s : asc) {
                BigDecimal d = s.getCashDifference();
                labels.add(period.grain() == com.hotel.util.ReportPeriod.Grain.DAY ? s.getOpenedAt().getHour() + "h" : s.getOpenedAt().format(dm));
                titles.add(s.getOpenedAt().format(full) + " · " + s.getOpenedBy().getFullName());
                shorts.add(d.signum() < 0 ? d : BigDecimal.ZERO);
                overs.add(d.signum() > 0 ? d : BigDecimal.ZERO);
                cashIns.add(s.getCashIn());
            }
        }
        model.addAttribute("period", period);
        model.addAttribute("chart", java.util.Map.of("labels", labels, "titles", titles, "shorts", shorts, "overs", overs, "cashIn", cashIns));
        model.addAttribute("periodShiftCount", inPeriod.size());
        model.addAttribute("periodShort", inPeriod.stream().map(CashShift::getCashDifference).filter(d -> d.signum() < 0).reduce(BigDecimal.ZERO, BigDecimal::add));
        model.addAttribute("periodOff", inPeriod.stream().filter(s -> s.getCashDifference().signum() != 0).count());
        Pager<CashShift> pager = Pager.of(inPeriod, page, PaginationUtil.DEFAULT_PAGE_SIZE);
        model.addAttribute("pager", pager);
        model.addAttribute("history", pager.items());
        model.addAttribute("noteRequiredDiff", CashShiftService.NOTE_REQUIRED_DIFF);
        return "admin/shifts/index";
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, Model model) {
        CashShift shift = cashShiftService.find(id);
        model.addAttribute("shift", shift);
        model.addAttribute("ledger", cashShiftService.ledger(shift));
        return "admin/shifts/detail";
    }

    @PostMapping("/open")
    public String open(@RequestParam(required = false) BigDecimal openingCash, @AuthenticationPrincipal CustomUserDetails user,
                       RedirectAttributes redirectAttributes) {
        try {
            cashShiftService.open(user.getUser(), openingCash);
            redirectAttributes.addFlashAttribute("successMessage", "Đã nhận ca");
        } catch (BusinessException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/shifts";
    }

    @PostMapping("/{id}/close")
    public String close(@PathVariable Long id, @RequestParam(required = false) BigDecimal countedCash,
                        @RequestParam(required = false) BigDecimal cashToSafe, @RequestParam(required = false) String handoverNote,
                        @AuthenticationPrincipal CustomUserDetails user, RedirectAttributes redirectAttributes) {
        try {
            CashShift shift = cashShiftService.close(id, user.getUser(), countedCash, cashToSafe, handoverNote);
            redirectAttributes.addFlashAttribute("successMessage", "Đã đóng ca #" + shift.getId());
            return "redirect:/admin/shifts/" + shift.getId();
        } catch (BusinessException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            return "redirect:/admin/shifts";
        }
    }
}

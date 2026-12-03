package com.hotel.controller;

import com.hotel.entity.ChargeType;
import com.hotel.entity.Expense;
import com.hotel.exception.BusinessException;
import com.hotel.security.CustomUserDetails;
import com.hotel.service.ExpenseService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

// Chi phi van hanh + gia von dich vu / phi thanh toan (ADMIN + ACCOUNTANT theo /admin/accounting/**)
@Controller
@RequestMapping("/admin/accounting/expenses")
public class AdminExpenseController {

    // Loai phu phi co gia von (dich vu ban kem)
    static final List<ChargeType> COSTED_TYPES = List.of(ChargeType.ROOM_SERVICE, ChargeType.MINIBAR, ChargeType.LAUNDRY,
            ChargeType.SPA, ChargeType.DIVING_TOUR, ChargeType.AIRPORT_TRANSFER, ChargeType.EARLY_CHECKIN, ChargeType.LATE_CHECKOUT,
            ChargeType.DAMAGE, ChargeType.OTHER);

    private final ExpenseService expenseService;

    public AdminExpenseController(ExpenseService expenseService) {
        this.expenseService = expenseService;
    }

    // Xem theo thang / nam (chi phi nhap theo thang -> khong co kieu xem theo ngay). ?month=yyyy-MM giu cho link cu
    @GetMapping
    public String page(@RequestParam(required = false) String ky, @RequestParam(required = false) String ngay,
                       @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth month,
                       @RequestParam(defaultValue = "1") int page, Model model) {
        com.hotel.util.ReportPeriod period = month != null && ky == null ? com.hotel.util.ReportPeriod.month(month)
                : com.hotel.util.ReportPeriod.parse(ky, ngay, com.hotel.util.ReportPeriod.Grain.MONTH,
                java.util.EnumSet.of(com.hotel.util.ReportPeriod.Grain.MONTH, com.hotel.util.ReportPeriod.Grain.YEAR), LocalDate.now());
        boolean year = period.grain() == com.hotel.util.ReportPeriod.Grain.YEAR;
        YearMonth m = year ? (period.isCurrent() ? YearMonth.now() : YearMonth.of(period.from().getYear(), 12)) : period.yearMonth();
        List<Expense> expenses = expenseService.forMonth(m);
        model.addAttribute("period", period);
        model.addAttribute("month", m);
        model.addAttribute("expenses", expenses);
        model.addAttribute("expensePager", com.hotel.util.Pager.of(expenses, page, com.hotel.util.PaginationUtil.DEFAULT_PAGE_SIZE));
        model.addAttribute("categories", Expense.Category.values());
        // Xu huong: 12 thang toi thang dang xem / 12 thang cua nam, theo nhom chi (bieu do cot chong)
        List<String> histMonths = new java.util.ArrayList<>();
        java.util.Map<String, List<BigDecimal>> histByCategory = new java.util.LinkedHashMap<>();
        java.util.Map<String, String> categoryLabels = new java.util.LinkedHashMap<>();
        for (Expense.Category c : Expense.Category.values()) {
            histByCategory.put(c.name(), new java.util.ArrayList<>());
            categoryLabels.put(c.name(), c.getLabel());
        }
        java.util.Map<Expense.Category, BigDecimal> periodTotals = new java.util.EnumMap<>(Expense.Category.class);
        for (com.hotel.util.ReportPeriod b : period.trend()) {
            YearMonth hm = b.yearMonth();
            histMonths.add(b.shortLabel());
            java.util.Map<Expense.Category, BigDecimal> t = expenseService.totalsByCategory(hm);
            if (year || hm.equals(m)) {
                t.forEach((c, v) -> periodTotals.merge(c, v, BigDecimal::add));
            }
            for (Expense.Category c : Expense.Category.values()) {
                histByCategory.get(c.name()).add(t.getOrDefault(c, BigDecimal.ZERO));
            }
        }
        // Ky truoc de so sanh tung nhom: thang truoc / ca nam truoc
        java.util.Map<Expense.Category, BigDecimal> prevTotals = new java.util.EnumMap<>(Expense.Category.class);
        if (year) {
            for (int k = 1; k <= 12; k++) {
                expenseService.totalsByCategory(YearMonth.of(period.from().getYear() - 1, k)).forEach((c, v) -> prevTotals.merge(c, v, BigDecimal::add));
            }
        } else {
            prevTotals.putAll(expenseService.totalsByCategory(m.minusMonths(1)));
        }
        // Xep nhom theo so tien giam dan: danh sach xep hang de doc nhanh hon bieu do tron
        java.util.Map<Expense.Category, BigDecimal> sorted = new java.util.LinkedHashMap<>();
        periodTotals.entrySet().stream().sorted(java.util.Map.Entry.<Expense.Category, BigDecimal>comparingByValue().reversed())
                .forEach(e -> sorted.put(e.getKey(), e.getValue()));
        java.util.Map<String, BigDecimal> prevByName = new java.util.HashMap<>();
        prevTotals.forEach((c, v) -> prevByName.put(c.name(), v));
        model.addAttribute("totals", sorted);
        model.addAttribute("total", periodTotals.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add));
        model.addAttribute("prevTotals", prevByName);
        model.addAttribute("prevTotal", prevTotals.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add));
        // O dang chay (thang hien tai chua het) -> ve nhat hon, khong so sanh nhu thang du
        int running = -1;
        java.util.List<com.hotel.util.ReportPeriod> cells = period.trend();
        for (int i = 0; i < cells.size(); i++) {
            if (cells.get(i).yearMonth().equals(YearMonth.now())) {
                running = i;
            }
        }
        model.addAttribute("runningIndex", running);
        model.addAttribute("selectedIndex", year ? -1 : cells.size() - 1);
        model.addAttribute("histMonths", histMonths);
        model.addAttribute("histByCategory", histByCategory);
        model.addAttribute("categoryLabels", categoryLabels);
        model.addAttribute("costTypes", COSTED_TYPES);
        // Khoa chuoi (ten enum): SpEL khong tra duoc EnumMap bang khoa enum
        Map<String, Integer> rates = new java.util.HashMap<>();
        expenseService.costRates().forEach((k, v) -> rates.put(k.name(), v));
        Map<String, Integer> suggested = new java.util.HashMap<>();
        ExpenseService.SUGGESTED_COST_PERCENT.forEach((k, v) -> suggested.put(k.name(), v));
        model.addAttribute("costRates", rates);
        model.addAttribute("suggested", suggested);
        model.addAttribute("paymentFeePercent", expenseService.paymentFeePercent());
        model.addAttribute("variableCostPerNight", expenseService.variableCostPerNight());
        model.addAttribute("today", LocalDate.now());
        return "admin/accounting/expenses";
    }

    @PostMapping
    public String create(@RequestParam(required = false) Expense.Category category, @RequestParam(required = false) String description,
                         @RequestParam(required = false) BigDecimal amount, @RequestParam(required = false) Expense.Recurrence recurrence,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate expenseDate,
                         @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth startMonth,
                         @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth endMonth,
                         @AuthenticationPrincipal CustomUserDetails user, RedirectAttributes redirectAttributes) {
        YearMonth back = recurrence == Expense.Recurrence.MONTHLY && startMonth != null ? startMonth
                : expenseDate != null ? YearMonth.from(expenseDate) : YearMonth.now();
        try {
            expenseService.create(category, description, amount, recurrence, expenseDate, startMonth, endMonth,
                    user != null ? user.getUser().getFullName() : null);
            redirectAttributes.addFlashAttribute("successMessage", "Đã thêm khoản chi");
        } catch (BusinessException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/accounting/expenses?month=" + back;
    }

    @PostMapping("/{id}/stop")
    public String stop(@PathVariable Long id, @RequestParam @DateTimeFormat(pattern = "yyyy-MM") YearMonth month,
                       RedirectAttributes redirectAttributes) {
        try {
            expenseService.stopMonthly(id, month.minusMonths(1));
            redirectAttributes.addFlashAttribute("successMessage", "Đã dừng khoản chi hàng tháng từ tháng " + month.getMonthValue() + "/" + month.getYear());
        } catch (BusinessException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/accounting/expenses?month=" + month;
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable Long id, @RequestParam @DateTimeFormat(pattern = "yyyy-MM") YearMonth month,
                         RedirectAttributes redirectAttributes) {
        try {
            expenseService.delete(id);
            redirectAttributes.addFlashAttribute("successMessage", "Đã xóa khoản chi");
        } catch (BusinessException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/accounting/expenses?month=" + month;
    }

    // Ty le gia von tung dich vu (cost_<TYPE>), phi cong thanh toan, chi phi bien doi moi phong-dem
    @PostMapping("/cost-settings")
    public String costSettings(@RequestParam Map<String, String> params, @RequestParam(required = false) BigDecimal paymentFeePercent,
                               @RequestParam(required = false) BigDecimal variableCostPerNight,
                               @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth month,
                               RedirectAttributes redirectAttributes) {
        Map<ChargeType, Integer> percents = new EnumMap<>(ChargeType.class);
        try {
            for (ChargeType t : COSTED_TYPES) {
                String v = params.get("cost_" + t.name());
                percents.put(t, v == null || v.isBlank() ? 0 : Integer.valueOf(v.trim()));
            }
            expenseService.updateCostSettings(percents, paymentFeePercent, variableCostPerNight);
            redirectAttributes.addFlashAttribute("successMessage", "Đã lưu giá vốn và chi phí biến đổi");
        } catch (NumberFormatException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", "Tỷ lệ giá vốn phải là số nguyên");
        } catch (BusinessException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/accounting/expenses" + (month != null ? "?month=" + month : "") + "#gia-von";
    }
}

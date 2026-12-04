package com.hotel.service;

import com.hotel.entity.Booking;
import com.hotel.entity.BookingCharge;
import com.hotel.entity.BookingStatus;
import com.hotel.entity.ChargeType;
import com.hotel.entity.Expense;
import com.hotel.entity.PaymentMethod;
import com.hotel.repository.BookingChargeRepository;
import com.hotel.repository.BookingRepository;
import com.hotel.repository.RoomRepository;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.*;

// Lai lo theo thang (don tich): doanh thu phong chia theo dem, dich vu theo ngay phat sinh, coc giu lai theo ngay huy;
// chi phi = gia von dich vu (%) + chi phi bien doi moi phong-dem + phi cong thanh toan + chi phi van hanh ke toan nhap
@Service
public class ProfitService {

    private static final Set<BookingStatus> SOLD = EnumSet.of(BookingStatus.CONFIRMED, BookingStatus.CHECKED_IN, BookingStatus.CHECKED_OUT);
    public static final int TREND_MONTHS = 12;

    private final BookingRepository bookingRepository;
    private final BookingChargeRepository chargeRepository;
    private final RoomRepository roomRepository;
    private final ExpenseService expenseService;
    private final PaymentService paymentService;

    public ProfitService(BookingRepository bookingRepository, BookingChargeRepository chargeRepository, RoomRepository roomRepository,
                         ExpenseService expenseService, PaymentService paymentService) {
        this.bookingRepository = bookingRepository;
        this.chargeRepository = chargeRepository;
        this.roomRepository = roomRepository;
        this.expenseService = expenseService;
        this.paymentService = paymentService;
    }

    public record MonthPnl(YearMonth month,
                           BigDecimal roomRevenue, Map<ChargeType, BigDecimal> serviceRevenue, BigDecimal forfeitedDeposits,
                           Map<ChargeType, BigDecimal> serviceCost, BigDecimal variableRoomCost, BigDecimal paymentFees,
                           Map<Expense.Category, BigDecimal> expenses,
                           long soldRoomNights, long availableRoomNights) {

        public BigDecimal serviceRevenueTotal() {
            return sum(serviceRevenue.values());
        }

        public BigDecimal totalRevenue() {
            return roomRevenue.add(serviceRevenueTotal()).add(forfeitedDeposits);
        }

        public BigDecimal directCost() {
            return sum(serviceCost.values()).add(variableRoomCost).add(paymentFees);
        }

        // Lai gop = doanh thu - chi phi truc tiep (gia von, bien doi, phi thanh toan)
        public BigDecimal grossProfit() {
            return totalRevenue().subtract(directCost());
        }

        public BigDecimal expensesTotal() {
            return sum(expenses.values());
        }

        public BigDecimal totalCost() {
            return directCost().add(expensesTotal());
        }

        // Lai van hanh (GOP) = lai gop - chi phi van hanh
        public BigDecimal operatingProfit() {
            return totalRevenue().subtract(totalCost());
        }

        public double margin() {
            return totalRevenue().signum() == 0 ? 0
                    : operatingProfit().multiply(BigDecimal.valueOf(1000)).divide(totalRevenue(), 0, RoundingMode.HALF_UP).doubleValue() / 10;
        }

        public double occupancy() {
            return availableRoomNights == 0 ? 0 : Math.round(soldRoomNights * 1000.0 / availableRoomNights) / 10.0;
        }

        public BigDecimal adr() {
            return per(roomRevenue, soldRoomNights);
        }

        public BigDecimal revPar() {
            return per(roomRevenue, availableRoomNights);
        }

        // Lai van hanh tren moi phong-dem san co
        public BigDecimal goppar() {
            return per(operatingProfit(), availableRoomNights);
        }

        // Chi phi tren moi phong-dem co khach
        public BigDecimal cpor() {
            return per(totalCost(), soldRoomNights);
        }

        private static BigDecimal per(BigDecimal amount, long n) {
            return n == 0 ? BigDecimal.ZERO : amount.divide(BigDecimal.valueOf(n), 0, RoundingMode.HALF_UP);
        }

        private static BigDecimal sum(Collection<BigDecimal> values) {
            return values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        }
    }

    // % thay doi so voi ky khac (null = ky khac bang 0)
    public record Delta(Double revenue, Double cost, Double profit, double marginPoints, double occupancyPoints) {
    }

    public record Report(MonthPnl current, MonthPnl previous, MonthPnl lastYear, Delta vsPrevious, Delta vsLastYear, List<MonthPnl> trend) {
    }

    @Transactional(readOnly = true)
    public Report report(YearMonth month) {
        // Chi nap du lieu cua cac thang can tinh: xu huong 12 thang + cung ky nam truoc
        YearMonth first = month.minusMonths(Math.max(TREND_MONTHS - 1, 12));
        List<Booking> bookings = periodBookings(first, month);
        List<BookingCharge> charges = periodCharges(first, month);
        long rooms = roomRepository.count();
        MonthPnl current = month(month, bookings, charges, rooms);
        MonthPnl previous = month(month.minusMonths(1), bookings, charges, rooms);
        MonthPnl lastYear = month(month.minusYears(1), bookings, charges, rooms);
        List<MonthPnl> trend = new ArrayList<>();
        for (int i = TREND_MONTHS - 1; i >= 0; i--) {
            YearMonth m = month.minusMonths(i);
            trend.add(m.equals(month) ? current : m.equals(month.minusMonths(1)) ? previous : month(m, bookings, charges, rooms));
        }
        return new Report(current, previous, lastYear, delta(current, previous), delta(current, lastYear), trend);
    }

    // Bao cao theo ky bat ky (ngay / thang / nam): ky nay, ky truoc, ky so sanh (cung ky nam truoc; voi nam = 2 nam truoc),
    // xu huong (30 ngay / 12 thang / cac thang cua nam) kem nhan ngan cho truc bieu do
    public record PeriodReport(com.hotel.util.ReportPeriod period, MonthPnl current, MonthPnl previous, MonthPnl compare,
                               Delta vsPrevious, Delta vsCompare, List<MonthPnl> trend, List<String> trendLabels) {
    }

    @Transactional(readOnly = true)
    public PeriodReport periodReport(com.hotel.util.ReportPeriod period) {
        List<com.hotel.util.ReportPeriod> buckets = period.trend();
        LocalDate from = buckets.get(0).from().isBefore(period.previous().from()) ? buckets.get(0).from() : period.previous().from();
        LocalDate to = period.toExclusive().isAfter(buckets.get(buckets.size() - 1).toExclusive()) ? period.toExclusive()
                : buckets.get(buckets.size() - 1).toExclusive();
        List<Booking> bookings = bookingRepository.findForPeriod(from, to, from.atStartOfDay(), to.atStartOfDay());
        List<BookingCharge> charges = chargeRepository.findCreatedBetween(from.atStartOfDay(), to.atStartOfDay());
        long rooms = roomRepository.count();
        MonthPnl current = range(period.from(), period.toExclusive(), bookings, charges, rooms);
        MonthPnl previous = range(period.previous().from(), period.previous().toExclusive(), bookings, charges, rooms);
        com.hotel.util.ReportPeriod cp = period.comparePeriod();
        List<Booking> cb = bookingRepository.findForPeriod(cp.from(), cp.toExclusive(), cp.from().atStartOfDay(), cp.toExclusive().atStartOfDay());
        List<BookingCharge> cc = chargeRepository.findCreatedBetween(cp.from().atStartOfDay(), cp.toExclusive().atStartOfDay());
        MonthPnl compare = range(cp.from(), cp.toExclusive(), cb, cc, rooms);
        List<MonthPnl> trend = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (com.hotel.util.ReportPeriod b : buckets) {
            trend.add(b.equals(period) ? current : range(b.from(), b.toExclusive(), bookings, charges, rooms));
            labels.add(b.shortLabel());
        }
        return new PeriodReport(period, current, previous, compare, delta(current, previous), delta(current, compare), trend, labels);
    }

    @Transactional(readOnly = true)
    public MonthPnl month(YearMonth month) {
        return month(month, periodBookings(month, month), periodCharges(month, month), roomRepository.count());
    }

    private List<Booking> periodBookings(YearMonth first, YearMonth last) {
        LocalDate from = first.atDay(1);
        LocalDate to = last.plusMonths(1).atDay(1);
        return bookingRepository.findForPeriod(from, to, from.atStartOfDay(), to.atStartOfDay());
    }

    private List<BookingCharge> periodCharges(YearMonth first, YearMonth last) {
        return chargeRepository.findCreatedBetween(first.atDay(1).atStartOfDay(), last.plusMonths(1).atDay(1).atStartOfDay());
    }

    private MonthPnl month(YearMonth month, List<Booking> bookings, List<BookingCharge> charges, long rooms) {
        return range(month.atDay(1), month.plusMonths(1).atDay(1), bookings, charges, rooms);
    }

    // Lai lo cua khoang [from, toExclusive): 1 ngay, 1 thang hoac 1 nam. Chi phi van hanh nhap theo thang ->
    // khoang khong tron thang thi phan bo theo so ngay (vd. 1 ngay cua thang 31 ngay = 1/31 chi phi thang)
    private MonthPnl range(LocalDate from, LocalDate toExclusive, List<Booking> bookings, List<BookingCharge> charges, long rooms) {
        long sold = 0;
        BigDecimal roomRevenue = BigDecimal.ZERO;
        BigDecimal forfeited = BigDecimal.ZERO;
        for (Booking b : bookings) {
            if (SOLD.contains(b.getStatus())) {
                long nights = ChronoUnit.DAYS.between(b.getCheckInDate(), b.getCheckOutDate());
                LocalDate start = b.getCheckInDate().isAfter(from) ? b.getCheckInDate() : from;
                LocalDate end = b.getCheckOutDate().isBefore(toExclusive) ? b.getCheckOutDate() : toExclusive;
                long inMonth = ChronoUnit.DAYS.between(start, end);
                if (nights > 0 && inMonth > 0) {
                    sold += inMonth;
                    roomRevenue = roomRevenue.add(b.getTotalAmount().multiply(BigDecimal.valueOf(inMonth))
                            .divide(BigDecimal.valueOf(nights), 0, RoundingMode.HALF_UP));
                }
            } else if (b.getStatus() == BookingStatus.CANCELLED && b.getCancelledAt() != null
                    && inRange(b.getCancelledAt().toLocalDate(), from, toExclusive)) {
                forfeited = forfeited.add(b.getForfeitedDepositAmount());
            }
        }
        Map<ChargeType, BigDecimal> serviceRevenue = new EnumMap<>(ChargeType.class);
        for (BookingCharge c : charges) {
            if (c.getCreatedAt() != null && inRange(c.getCreatedAt().toLocalDate(), from, toExclusive)
                    && c.getBooking().getStatus() != BookingStatus.CANCELLED) {
                if (c.getType() == ChargeType.EXTENDED_STAY) {
                    // Tien dem o them la doanh thu phong, khong phai dich vu
                    roomRevenue = roomRevenue.add(c.getAmount());
                    continue;
                }
                serviceRevenue.merge(c.getType(), c.getAmount(), BigDecimal::add);
            }
        }
        Map<ChargeType, Integer> rates = expenseService.costRates();
        Map<ChargeType, BigDecimal> serviceCost = new EnumMap<>(ChargeType.class);
        serviceRevenue.forEach((type, amount) -> {
            int pct = rates.getOrDefault(type, 0);
            if (pct > 0) {
                serviceCost.put(type, amount.multiply(BigDecimal.valueOf(pct)).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP));
            }
        });
        BigDecimal online = paymentService.ledger(from.atStartOfDay(), toExclusive.atStartOfDay().minusNanos(1)).stream()
                .filter(e -> e.method() == PaymentMethod.ONLINE && e.amount().signum() > 0)
                .map(PaymentService.LedgerEntry::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal fees = online.multiply(expenseService.paymentFeePercent()).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
        BigDecimal variable = expenseService.variableCostPerNight().multiply(BigDecimal.valueOf(sold));
        return new MonthPnl(YearMonth.from(from), roomRevenue, serviceRevenue, forfeited, serviceCost, variable, fees,
                expenses(from, toExclusive), sold, rooms * ChronoUnit.DAYS.between(from, toExclusive));
    }

    private static boolean inRange(LocalDate d, LocalDate from, LocalDate toExclusive) {
        return !d.isBefore(from) && d.isBefore(toExclusive);
    }

    private Map<Expense.Category, BigDecimal> expenses(LocalDate from, LocalDate toExclusive) {
        Map<Expense.Category, BigDecimal> out = new EnumMap<>(Expense.Category.class);
        for (YearMonth m = YearMonth.from(from); m.atDay(1).isBefore(toExclusive); m = m.plusMonths(1)) {
            LocalDate s = m.atDay(1).isAfter(from) ? m.atDay(1) : from;
            LocalDate e = m.plusMonths(1).atDay(1).isBefore(toExclusive) ? m.plusMonths(1).atDay(1) : toExclusive;
            long days = ChronoUnit.DAYS.between(s, e);
            boolean whole = days == m.lengthOfMonth();
            int len = m.lengthOfMonth();
            expenseService.totalsByCategory(m).forEach((cat, amount) -> out.merge(cat,
                    whole ? amount : amount.multiply(BigDecimal.valueOf(days)).divide(BigDecimal.valueOf(len), 0, RoundingMode.HALF_UP),
                    BigDecimal::add));
        }
        return out;
    }

    static Delta delta(MonthPnl a, MonthPnl b) {
        return new Delta(pct(a.totalRevenue(), b.totalRevenue()), pct(a.totalCost(), b.totalCost()),
                pct(a.operatingProfit(), b.operatingProfit()),
                Math.round((a.margin() - b.margin()) * 10) / 10.0, Math.round((a.occupancy() - b.occupancy()) * 10) / 10.0);
    }

    static Double pct(BigDecimal a, BigDecimal b) {
        if (b == null || b.signum() == 0) {
            return null;
        }
        return a.subtract(b).multiply(BigDecimal.valueOf(100)).divide(b.abs(), 1, RoundingMode.HALF_UP).doubleValue();
    }

    // ===== So sanh nhieu nam (cung ky: ca nam, 6 thang dau, quy, luy ke...) =====

    public static final int MAX_COMPARE_YEARS = 6;

    // Cac nam co the so sanh: tu nam co don dau tien (toi da 6 nam gan nhat) den nam nay
    @Transactional(readOnly = true)
    public List<Integer> availableYears(LocalDate today) {
        LocalDate first = bookingRepository.findFirstCheckIn();
        int from = Math.max(first == null ? today.getYear() : Math.min(first.getYear(), today.getYear()), today.getYear() - MAX_COMPARE_YEARS + 1);
        List<Integer> years = new ArrayList<>();
        for (int y = today.getYear(); y >= from; y--) {
            years.add(y);
        }
        return years;
    }

    // a / b = null: thang chua toi (nam nay)
    public record MonthCompare(int month, MonthPnl a, MonthPnl b) {
    }

    public record YearTotal(int year, LocalDate from, LocalDate toExclusive, MonthPnl total) {
    }

    // cutoff != null: ky co hom nay -> moi nam chi tinh den cung ngay/thang (so cung ky cho cong bang)
    public record YearCompare(int yearA, int yearB, int fromMonth, int toMonth, java.time.MonthDay cutoff,
                              MonthPnl totalA, MonthPnl totalB, Delta delta, List<MonthCompare> months, List<YearTotal> years,
                              YearTotal spanA, YearTotal spanB) {

        public boolean hasA() {
            return spanA != null;
        }

        public boolean hasB() {
            return spanB != null;
        }
    }

    static LocalDate endExclusive(int year, int fromMonth, int toMonth, java.time.MonthDay cutoff) {
        LocalDate natural = LocalDate.of(year, toMonth, 1).plusMonths(1);
        if (cutoff == null) {
            return natural;
        }
        LocalDate cut = cutoff.atYear(year).plusDays(1);
        return cut.isBefore(natural) ? cut : natural;
    }

    // So sanh nam A voi nam B trong cung khoang thang [fromMonth..toMonth]; years = bang cung ky cac nam (nam moi nhat truoc)
    @Transactional(readOnly = true)
    public YearCompare compareYears(int yearA, int yearB, int fromMonth, int toMonth, List<Integer> years, LocalDate today) {
        if (fromMonth > toMonth) {
            int t = fromMonth;
            fromMonth = toMonth;
            toMonth = t;
        }
        // Ky dang chay (co hom nay) cua nam nay -> cat moi nam o cung ngay/thang
        java.time.MonthDay cutoff = null;
        boolean hasCurrent = yearA == today.getYear() || yearB == today.getYear();
        LocalDate curStart = LocalDate.of(today.getYear(), fromMonth, 1);
        LocalDate curEnd = LocalDate.of(today.getYear(), toMonth, 1).plusMonths(1);
        if (hasCurrent && !today.isBefore(curStart) && today.isBefore(curEnd.minusDays(1))) {
            cutoff = java.time.MonthDay.from(today);
        }
        long rooms = roomRepository.count();
        Map<Integer, YearTotal> totals = new HashMap<>();
        Map<Integer, MonthPnl[]> monthly = new HashMap<>();
        Set<Integer> all = new LinkedHashSet<>(years);
        all.add(yearA);
        all.add(yearB);
        for (int y : all) {
            LocalDate start = LocalDate.of(y, fromMonth, 1);
            LocalDate end = endExclusive(y, fromMonth, toMonth, cutoff);
            // Nam nay khong bao gio tinh sang tuong lai (vd. so 2025 voi 2024 thi dong 2026 o bang cac nam tinh den hom nay)
            if (y == today.getYear() && end.isAfter(today.plusDays(1))) {
                end = today.plusDays(1);
            }
            if (y > today.getYear() || !end.isAfter(start)) {
                continue;
            }
            List<Booking> bookings = bookingRepository.findForPeriod(start, end, start.atStartOfDay(), end.atStartOfDay());
            List<BookingCharge> charges = chargeRepository.findCreatedBetween(start.atStartOfDay(), end.atStartOfDay());
            totals.put(y, new YearTotal(y, start, end, range(start, end, bookings, charges, rooms)));
            if (y == yearA || y == yearB) {
                MonthPnl[] ms = new MonthPnl[13];
                for (int m = fromMonth; m <= toMonth; m++) {
                    LocalDate s = LocalDate.of(y, m, 1);
                    LocalDate e = s.plusMonths(1).isBefore(end) ? s.plusMonths(1) : end;
                    if (e.isAfter(s)) {
                        ms[m] = range(s, e, bookings, charges, rooms);
                    }
                }
                monthly.put(y, ms);
            }
        }
        MonthPnl empty = range(LocalDate.of(yearA, fromMonth, 1), LocalDate.of(yearA, fromMonth, 1), List.of(), List.of(), rooms);
        MonthPnl a = totals.containsKey(yearA) ? totals.get(yearA).total() : empty;
        MonthPnl b = totals.containsKey(yearB) ? totals.get(yearB).total() : empty;
        List<MonthCompare> months = new ArrayList<>();
        MonthPnl[] ma = monthly.getOrDefault(yearA, new MonthPnl[13]);
        MonthPnl[] mb = monthly.getOrDefault(yearB, new MonthPnl[13]);
        for (int m = fromMonth; m <= toMonth; m++) {
            months.add(new MonthCompare(m, ma[m], mb[m]));
        }
        List<YearTotal> yt = new ArrayList<>();
        for (int y : years) {
            if (totals.containsKey(y)) {
                yt.add(totals.get(y));
            }
        }
        return new YearCompare(yearA, yearB, fromMonth, toMonth, cutoff, a, b, delta(a, b), months, yt,
                totals.get(yearA), totals.get(yearB));
    }

    // ===== Cac khoan muc lai lo (dung chung cho bang tren trang va Excel) =====

    // kind: REV (doanh thu), COST (chi phi - tang la xau), TOTAL (dong tong)
    public record LineItem(String label, String kind, List<BigDecimal> values) {

        public boolean isTotal() {
            return "TOTAL".equals(kind);
        }

        public boolean isCost() {
            return "COST".equals(kind) || "TOTAL_COST".equals(kind);
        }
    }

    public static List<LineItem> lineItems(MonthPnl... cols) {
        List<LineItem> out = new ArrayList<>();
        java.util.function.Function<java.util.function.Function<MonthPnl, BigDecimal>, List<BigDecimal>> map =
                f -> Arrays.stream(cols).map(f).toList();
        out.add(new LineItem("Doanh thu phòng", "REV", map.apply(MonthPnl::roomRevenue)));
        for (ChargeType t : ChargeType.values()) {
            if (Arrays.stream(cols).anyMatch(p -> p.serviceRevenue().containsKey(t))) {
                out.add(new LineItem("Dịch vụ: " + t.getVietnameseLabel(), "REV", map.apply(p -> p.serviceRevenue().getOrDefault(t, BigDecimal.ZERO))));
            }
        }
        out.add(new LineItem("Cọc giữ lại (khách hủy / không đến)", "REV", map.apply(MonthPnl::forfeitedDeposits)));
        out.add(new LineItem("TỔNG DOANH THU", "TOTAL", map.apply(MonthPnl::totalRevenue)));
        out.add(new LineItem("Giá vốn dịch vụ", "COST", map.apply(p -> p.serviceCost().values().stream().reduce(BigDecimal.ZERO, BigDecimal::add))));
        out.add(new LineItem("Chi phí biến đổi phòng", "COST", map.apply(MonthPnl::variableRoomCost)));
        out.add(new LineItem("Phí cổng thanh toán", "COST", map.apply(MonthPnl::paymentFees)));
        out.add(new LineItem("LÃI GỘP", "TOTAL", map.apply(MonthPnl::grossProfit)));
        for (Expense.Category c : Expense.Category.values()) {
            if (Arrays.stream(cols).anyMatch(p -> p.expenses().containsKey(c))) {
                out.add(new LineItem("Chi phí: " + c.getLabel(), "COST", map.apply(p -> p.expenses().getOrDefault(c, BigDecimal.ZERO))));
            }
        }
        out.add(new LineItem("TỔNG CHI PHÍ", "TOTAL_COST", map.apply(MonthPnl::totalCost)));
        out.add(new LineItem("LÃI VẬN HÀNH (GOP)", "TOTAL", map.apply(MonthPnl::operatingProfit)));
        return out;
    }

    // ===== Chi tiet tung khoan thu / chi trong khoang [from, toExclusive) - cong lai dung bang tong lai lo =====

    public record RevenueLine(LocalDate date, String group, String code, String guest, String note, BigDecimal amount) {
    }

    public record CostLine(LocalDate date, String group, String type, String note, BigDecimal amount) {
    }

    private static final java.time.format.DateTimeFormatter DM = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");

    @Transactional(readOnly = true)
    public List<RevenueLine> revenueLines(LocalDate from, LocalDate toExclusive) {
        List<RevenueLine> out = new ArrayList<>();
        for (Booking b : bookingRepository.findForPeriod(from, toExclusive, from.atStartOfDay(), toExclusive.atStartOfDay())) {
            if (SOLD.contains(b.getStatus())) {
                long nights = ChronoUnit.DAYS.between(b.getCheckInDate(), b.getCheckOutDate());
                LocalDate start = b.getCheckInDate().isAfter(from) ? b.getCheckInDate() : from;
                LocalDate end = b.getCheckOutDate().isBefore(toExclusive) ? b.getCheckOutDate() : toExclusive;
                long in = ChronoUnit.DAYS.between(start, end);
                if (nights > 0 && in > 0) {
                    BigDecimal amount = b.getTotalAmount().multiply(BigDecimal.valueOf(in)).divide(BigDecimal.valueOf(nights), 0, RoundingMode.HALF_UP);
                    String note = "Phòng " + b.getRoom().getRoomNumber() + " (" + b.getRoom().getRoomType().getName() + ") · "
                            + b.getCheckInDate().format(DM) + " - " + b.getCheckOutDate().format(DM)
                            + (in == nights ? " · " + nights + " đêm" : " · " + in + "/" + nights + " đêm trong kỳ");
                    out.add(new RevenueLine(start, "Tiền phòng", b.getCode(), guest(b), note, amount));
                }
            } else if (b.getStatus() == BookingStatus.CANCELLED && b.getCancelledAt() != null
                    && inRange(b.getCancelledAt().toLocalDate(), from, toExclusive) && b.getForfeitedDepositAmount().signum() != 0) {
                out.add(new RevenueLine(b.getCancelledAt().toLocalDate(), "Cọc giữ lại", b.getCode(), guest(b),
                        (Boolean.TRUE.equals(b.getNoShow()) ? "Khách không đến" : "Khách hủy") + " · đơn " + b.getCheckInDate().format(DM)
                                + " - " + b.getCheckOutDate().format(DM), b.getForfeitedDepositAmount()));
            }
        }
        for (BookingCharge c : chargeRepository.findCreatedBetween(from.atStartOfDay(), toExclusive.atStartOfDay())) {
            if (c.getCreatedAt() != null && inRange(c.getCreatedAt().toLocalDate(), from, toExclusive)
                    && c.getBooking().getStatus() != BookingStatus.CANCELLED) {
                boolean extra = c.getType() == ChargeType.EXTENDED_STAY;
                out.add(new RevenueLine(c.getCreatedAt().toLocalDate(), extra ? "Tiền phòng (ở thêm)" : "Dịch vụ: " + c.getType().getVietnameseLabel(),
                        c.getBooking().getCode(), guest(c.getBooking()), c.getDescription() == null ? "" : c.getDescription(), c.getAmount()));
            }
        }
        out.sort(Comparator.comparing(RevenueLine::date).thenComparing(RevenueLine::group).thenComparing(RevenueLine::code));
        return out;
    }

    private static String guest(Booking b) {
        if (b.getGuestName() != null && !b.getGuestName().isBlank()) {
            return b.getGuestName();
        }
        return b.getCustomer() == null ? "" : b.getCustomer().getFullName();
    }

    // Chi phi van hanh: tung khoan ke toan nhap (khoan co dinh hang thang -> 1 dong moi thang);
    // chi phi tinh tu dong (gia von, bien doi, phi cong) -> 1 dong moi loai kem cach tinh
    @Transactional(readOnly = true)
    public List<CostLine> costLines(LocalDate from, LocalDate toExclusive) {
        List<CostLine> out = new ArrayList<>();
        for (YearMonth m = YearMonth.from(from); m.atDay(1).isBefore(toExclusive); m = m.plusMonths(1)) {
            LocalDate s = m.atDay(1).isAfter(from) ? m.atDay(1) : from;
            LocalDate e = m.plusMonths(1).atDay(1).isBefore(toExclusive) ? m.plusMonths(1).atDay(1) : toExclusive;
            long days = ChronoUnit.DAYS.between(s, e);
            boolean whole = days == m.lengthOfMonth();
            for (Expense x : expenseService.forMonth(m)) {
                BigDecimal amount = whole ? x.getAmount()
                        : x.getAmount().multiply(BigDecimal.valueOf(days)).divide(BigDecimal.valueOf(m.lengthOfMonth()), 0, RoundingMode.HALF_UP);
                String note = x.getDescription() + (x.isMonthly() ? " (cố định hằng tháng)" : "")
                        + (whole ? "" : " · " + days + "/" + m.lengthOfMonth() + " ngày");
                out.add(new CostLine(x.isMonthly() ? m.atDay(1) : x.getExpenseDate(), x.getCategory().getLabel(), "Chi phí vận hành", note, amount));
            }
        }
        out.sort(Comparator.comparing(CostLine::date).thenComparing(CostLine::group));
        MonthPnl p = range(from, toExclusive, bookingRepository.findForPeriod(from, toExclusive, from.atStartOfDay(), toExclusive.atStartOfDay()),
                chargeRepository.findCreatedBetween(from.atStartOfDay(), toExclusive.atStartOfDay()), roomRepository.count());
        Map<ChargeType, Integer> rates = expenseService.costRates();
        java.text.NumberFormat nf = java.text.NumberFormat.getInstance(new Locale("vi", "VN"));
        p.serviceCost().forEach((type, amount) -> out.add(new CostLine(from, "Giá vốn dịch vụ", "Tính tự động",
                type.getVietnameseLabel() + ": " + rates.getOrDefault(type, 0) + "% × doanh thu " + nf.format(p.serviceRevenue().get(type)), amount)));
        if (p.variableRoomCost().signum() != 0) {
            out.add(new CostLine(from, "Chi phí biến đổi phòng", "Tính tự động",
                    p.soldRoomNights() + " phòng-đêm × " + nf.format(expenseService.variableCostPerNight()) + " (giặt ủi, đồ dùng, điện nước theo phòng)",
                    p.variableRoomCost()));
        }
        if (p.paymentFees().signum() != 0) {
            out.add(new CostLine(from, "Phí cổng thanh toán", "Tính tự động",
                    nf.format(expenseService.paymentFeePercent()) + "% × tiền thu trực tuyến (VNPay)", p.paymentFees()));
        }
        return out;
    }

    // ===== Excel =====

    @Transactional(readOnly = true)
    public byte[] excel(YearMonth month) {
        return excel(com.hotel.util.ReportPeriod.month(month));
    }

    @Transactional(readOnly = true)
    public byte[] excel(com.hotel.util.ReportPeriod period) {
        PeriodReport r = periodReport(period);
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle bold = wb.createCellStyle();
            Font font = wb.createFont();
            font.setBold(true);
            bold.setFont(font);
            CellStyle money = wb.createCellStyle();
            money.setDataFormat(wb.createDataFormat().getFormat("#,##0"));

            Sheet s = wb.createSheet("Lai lo " + period.value());
            int[] row = {0};
            String[] head = {"Khoản mục", period.label(), period.previous().label(), period.comparePeriod().label()};
            Row h = s.createRow(row[0]++);
            for (int i = 0; i < head.length; i++) {
                Cell c = h.createCell(i);
                c.setCellValue(head[i]);
                c.setCellStyle(bold);
            }
            MonthPnl[] cols = {r.current(), r.previous(), r.compare()};
            for (LineItem li : lineItems(cols)) {
                line(s, row, li.label(), bold, money, li.isTotal() || "TOTAL_COST".equals(li.kind()), li.values().toArray(BigDecimal[]::new));
            }
            row[0]++;
            line(s, row, "ADR", bold, money, false, Arrays.stream(cols).map(MonthPnl::adr).toArray(BigDecimal[]::new));
            line(s, row, "RevPAR", bold, money, false, Arrays.stream(cols).map(MonthPnl::revPar).toArray(BigDecimal[]::new));
            line(s, row, "GOPPAR", bold, money, false, Arrays.stream(cols).map(MonthPnl::goppar).toArray(BigDecimal[]::new));
            line(s, row, "Chi phí / phòng-đêm có khách (CPOR)", bold, money, false, Arrays.stream(cols).map(MonthPnl::cpor).toArray(BigDecimal[]::new));
            Row occ = s.createRow(row[0]++);
            occ.createCell(0).setCellValue("Công suất (%)");
            Row mar = s.createRow(row[0]++);
            mar.createCell(0).setCellValue("Biên lợi nhuận (%)");
            for (int i = 0; i < cols.length; i++) {
                occ.createCell(i + 1).setCellValue(cols[i].occupancy());
                mar.createCell(i + 1).setCellValue(cols[i].margin());
            }
            for (int i = 0; i < 4; i++) {
                s.autoSizeColumn(i);
            }

            Sheet t = wb.createSheet("Xu huong");
            String[] th = {"Kỳ", "Doanh thu", "Chi phí", "Lãi vận hành", "Biên (%)", "Công suất (%)", "ADR"};
            Row tr = t.createRow(0);
            for (int i = 0; i < th.length; i++) {
                Cell c = tr.createCell(i);
                c.setCellValue(th[i]);
                c.setCellStyle(bold);
            }
            int i = 1;
            for (int k = 0; k < r.trend().size(); k++) {
                MonthPnl p = r.trend().get(k);
                Row x = t.createRow(i++);
                x.createCell(0).setCellValue(r.trendLabels().get(k));
                cell(x, 1, p.totalRevenue(), money);
                cell(x, 2, p.totalCost(), money);
                cell(x, 3, p.operatingProfit(), money);
                x.createCell(4).setCellValue(p.margin());
                x.createCell(5).setCellValue(p.occupancy());
                cell(x, 6, p.adr(), money);
            }
            for (int c = 0; c < th.length; c++) {
                t.autoSizeColumn(c);
            }
            detailSheets(wb, "", period.from(), period.toExclusive(), bold, money);
            wb.write(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    // 2 sheet chi tiet: tung khoan thu, tung khoan chi trong ky (dong cuoi TONG = SUM, khop bang lai lo)
    private void detailSheets(Workbook wb, String suffix, LocalDate from, LocalDate toExclusive, CellStyle bold, CellStyle money) {
        CellStyle date = wb.createCellStyle();
        date.setDataFormat(wb.createDataFormat().getFormat("dd/mm/yyyy"));
        Sheet r = wb.createSheet(("Chi tiet thu" + suffix).trim());
        header(r, bold, "Ngày", "Khoản thu", "Mã đơn", "Khách", "Diễn giải", "Số tiền (đ)");
        int i = 1;
        for (RevenueLine l : revenueLines(from, toExclusive)) {
            Row x = r.createRow(i++);
            Cell d = x.createCell(0);
            d.setCellValue(l.date());
            d.setCellStyle(date);
            x.createCell(1).setCellValue(l.group());
            x.createCell(2).setCellValue(l.code());
            x.createCell(3).setCellValue(l.guest());
            x.createCell(4).setCellValue(l.note());
            cell(x, 5, l.amount(), money);
        }
        totalRow(r, i, 5, "TỔNG THU", bold, money);
        r.createFreezePane(0, 1);
        r.setAutoFilter(new org.apache.poi.ss.util.CellRangeAddress(0, Math.max(i - 1, 0), 0, 5));
        for (int c = 0; c < 6; c++) {
            r.autoSizeColumn(c);
        }
        Sheet k = wb.createSheet(("Chi tiet chi" + suffix).trim());
        header(k, bold, "Ngày", "Nhóm chi phí", "Loại", "Diễn giải", "Số tiền (đ)");
        int j = 1;
        for (CostLine l : costLines(from, toExclusive)) {
            Row x = k.createRow(j++);
            Cell d = x.createCell(0);
            d.setCellValue(l.date());
            d.setCellStyle(date);
            x.createCell(1).setCellValue(l.group());
            x.createCell(2).setCellValue(l.type());
            x.createCell(3).setCellValue(l.note());
            cell(x, 4, l.amount(), money);
        }
        totalRow(k, j, 4, "TỔNG CHI", bold, money);
        k.createFreezePane(0, 1);
        k.setAutoFilter(new org.apache.poi.ss.util.CellRangeAddress(0, Math.max(j - 1, 0), 0, 4));
        for (int c = 0; c < 5; c++) {
            k.autoSizeColumn(c);
        }
    }

    private static void header(Sheet s, CellStyle bold, String... names) {
        Row h = s.createRow(0);
        for (int i = 0; i < names.length; i++) {
            Cell c = h.createCell(i);
            c.setCellValue(names[i]);
            c.setCellStyle(bold);
        }
    }

    private static void totalRow(Sheet s, int rowIdx, int col, String label, CellStyle bold, CellStyle money) {
        Row t = s.createRow(rowIdx);
        Cell l = t.createCell(0);
        l.setCellValue(label);
        l.setCellStyle(bold);
        Cell v = t.createCell(col);
        String letter = org.apache.poi.ss.util.CellReference.convertNumToColString(col);
        v.setCellFormula(rowIdx > 1 ? "SUM(" + letter + "2:" + letter + rowIdx + ")" : "0");
        v.setCellStyle(money);
    }

    // Excel so sanh nam: so sanh khoan muc, theo thang, cung ky cac nam + chi tiet thu / chi cua 2 nam
    @Transactional(readOnly = true)
    public byte[] compareExcel(YearCompare c, String rangeLabel) {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle bold = wb.createCellStyle();
            Font font = wb.createFont();
            font.setBold(true);
            bold.setFont(font);
            CellStyle money = wb.createCellStyle();
            money.setDataFormat(wb.createDataFormat().getFormat("#,##0;[Red]-#,##0"));
            CellStyle pct = wb.createCellStyle();
            pct.setDataFormat(wb.createDataFormat().getFormat("+0.0%;[Red]-0.0%;0.0%"));

            String a = String.valueOf(c.yearA()), b = String.valueOf(c.yearB());
            Sheet s = wb.createSheet("So sanh " + a + " - " + b);
            Row title = s.createRow(0);
            Cell tc = title.createCell(0);
            tc.setCellValue("So sánh lãi lỗ " + rangeLabel + ": " + a + " với " + b);
            tc.setCellStyle(bold);
            s.createRow(1).createCell(0).setCellValue(spanText(c.spanA()) + "  |  " + spanText(c.spanB()));
            Row h = s.createRow(3);
            String[] head = {"Khoản mục", a, b, "Chênh lệch", "% thay đổi"};
            for (int i = 0; i < head.length; i++) {
                Cell x = h.createCell(i);
                x.setCellValue(head[i]);
                x.setCellStyle(bold);
            }
            int row = 4;
            for (LineItem li : lineItems(c.totalA(), c.totalB())) {
                Row x = s.createRow(row);
                Cell l = x.createCell(0);
                l.setCellValue(li.label());
                if (li.isTotal() || "TOTAL_COST".equals(li.kind())) {
                    l.setCellStyle(bold);
                }
                cell(x, 1, li.values().get(0), money);
                cell(x, 2, li.values().get(1), money);
                int n = row + 1;
                Cell d = x.createCell(3);
                d.setCellFormula("B" + n + "-C" + n);
                d.setCellStyle(money);
                Cell p = x.createCell(4);
                p.setCellFormula("IF(C" + n + "=0,\"\",(B" + n + "-C" + n + ")/ABS(C" + n + "))");
                p.setCellStyle(pct);
                row++;
            }
            row++;
            String[][] metrics = {{"Công suất (%)"}, {"Biên lợi nhuận (%)"}, {"ADR (giá phòng TB / đêm)"}, {"RevPAR"}, {"Phòng-đêm bán được"}};
            double[][] mv = {{c.totalA().occupancy(), c.totalB().occupancy()}, {c.totalA().margin(), c.totalB().margin()},
                    {c.totalA().adr().doubleValue(), c.totalB().adr().doubleValue()}, {c.totalA().revPar().doubleValue(), c.totalB().revPar().doubleValue()},
                    {c.totalA().soldRoomNights(), c.totalB().soldRoomNights()}};
            for (int i = 0; i < metrics.length; i++) {
                Row x = s.createRow(row++);
                x.createCell(0).setCellValue(metrics[i][0]);
                for (int k = 0; k < 2; k++) {
                    Cell v = x.createCell(k + 1);
                    v.setCellValue(mv[i][k]);
                    if (i >= 2) {
                        v.setCellStyle(money);
                    }
                }
                Cell d = x.createCell(3);
                d.setCellFormula("B" + row + "-C" + row);
                if (i >= 2) {
                    d.setCellStyle(money);
                }
            }
            s.createFreezePane(1, 4);
            for (int i = 0; i < head.length; i++) {
                s.autoSizeColumn(i);
            }

            Sheet m = wb.createSheet("Theo thang");
            String[] mh = {"Tháng", "Doanh thu " + a, "Doanh thu " + b, "% DT", "Chi phí " + a, "Chi phí " + b, "Lãi " + a, "Lãi " + b, "Chênh lệch lãi"};
            Row mr = m.createRow(0);
            for (int i = 0; i < mh.length; i++) {
                Cell x = mr.createCell(i);
                x.setCellValue(mh[i]);
                x.setCellStyle(bold);
            }
            int i = 1;
            for (MonthCompare mc : c.months()) {
                Row x = m.createRow(i++);
                x.createCell(0).setCellValue("Tháng " + mc.month());
                if (mc.a() != null) {
                    cell(x, 1, mc.a().totalRevenue(), money);
                    cell(x, 4, mc.a().totalCost(), money);
                    cell(x, 6, mc.a().operatingProfit(), money);
                }
                if (mc.b() != null) {
                    cell(x, 2, mc.b().totalRevenue(), money);
                    cell(x, 5, mc.b().totalCost(), money);
                    cell(x, 7, mc.b().operatingProfit(), money);
                }
                if (mc.a() != null && mc.b() != null) {
                    Cell p = x.createCell(3);
                    p.setCellFormula("IF(C" + i + "=0,\"\",(B" + i + "-C" + i + ")/ABS(C" + i + "))");
                    p.setCellStyle(pct);
                    Cell d = x.createCell(8);
                    d.setCellFormula("G" + i + "-H" + i);
                    d.setCellStyle(money);
                }
            }
            Row tot = m.createRow(i);
            Cell tl = tot.createCell(0);
            tl.setCellValue("CỘNG");
            tl.setCellStyle(bold);
            for (int col : new int[]{1, 2, 4, 5, 6, 7, 8}) {
                String L = org.apache.poi.ss.util.CellReference.convertNumToColString(col);
                Cell x = tot.createCell(col);
                x.setCellFormula("SUM(" + L + "2:" + L + i + ")");
                x.setCellStyle(money);
            }
            Cell tp = tot.createCell(3);
            tp.setCellFormula("IF(C" + (i + 1) + "=0,\"\",(B" + (i + 1) + "-C" + (i + 1) + ")/ABS(C" + (i + 1) + "))");
            tp.setCellStyle(pct);
            m.createFreezePane(1, 1);
            for (int k = 0; k < mh.length; k++) {
                m.autoSizeColumn(k);
            }

            Sheet y = wb.createSheet("Cung ky cac nam");
            String[] yh = {"Năm", "Từ ngày", "Đến ngày", "Doanh thu", "Chi phí", "Lãi vận hành", "Biên (%)", "Công suất (%)", "ADR"};
            Row yr = y.createRow(0);
            for (int k = 0; k < yh.length; k++) {
                Cell x = yr.createCell(k);
                x.setCellValue(yh[k]);
                x.setCellStyle(bold);
            }
            int j = 1;
            for (YearTotal t : c.years()) {
                Row x = y.createRow(j++);
                x.createCell(0).setCellValue(t.year());
                x.createCell(1).setCellValue(t.from().format(DM));
                x.createCell(2).setCellValue(t.toExclusive().minusDays(1).format(DM));
                cell(x, 3, t.total().totalRevenue(), money);
                cell(x, 4, t.total().totalCost(), money);
                cell(x, 5, t.total().operatingProfit(), money);
                x.createCell(6).setCellValue(t.total().margin());
                x.createCell(7).setCellValue(t.total().occupancy());
                cell(x, 8, t.total().adr(), money);
            }
            for (int k = 0; k < yh.length; k++) {
                y.autoSizeColumn(k);
            }

            if (c.spanA() != null) {
                detailSheets(wb, " " + a, c.spanA().from(), c.spanA().toExclusive(), bold, money);
            }
            if (c.spanB() != null && c.yearB() != c.yearA()) {
                detailSheets(wb, " " + b, c.spanB().from(), c.spanB().toExclusive(), bold, money);
            }
            wb.write(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static String spanText(YearTotal t) {
        return t == null ? "" : t.year() + ": " + t.from().format(DM) + " - " + t.toExclusive().minusDays(1).format(DM);
    }

    private static void line(Sheet s, int[] row, String label, CellStyle bold, CellStyle money, boolean strong, BigDecimal... values) {
        Row r = s.createRow(row[0]++);
        Cell l = r.createCell(0);
        l.setCellValue(label);
        if (strong) {
            l.setCellStyle(bold);
        }
        for (int i = 0; i < values.length; i++) {
            cell(r, i + 1, values[i], money);
        }
    }

    private static void cell(Row r, int col, BigDecimal v, CellStyle money) {
        Cell c = r.createCell(col);
        c.setCellValue(v.doubleValue());
        c.setCellStyle(money);
    }
}

package com.hotel.integration;

import com.hotel.entity.*;
import com.hotel.repository.BookingChargeRepository;
import com.hotel.service.ExpenseService;
import com.hotel.service.ProfitService;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// So sanh lai lo cung ky giua cac nam (6 thang dau 2025 vs 2024) + Excel chi tiet tung khoan thu / chi
class ProfitCompareIT extends ItFixtures {

    @Autowired private ProfitService profitService;
    @Autowired private ExpenseService expenseService;
    @Autowired private BookingChargeRepository chargeRepository;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    private Room room;

    @BeforeEach
    void seed() {
        room = persistRoom(persistRoomType("Hang SS IT", 1_000_000, 2), 1_000_000, RoomStatus.AVAILABLE);
    }

    private Booking stay(LocalDate in, int nights, long total) {
        User guest = persistUser(UserRole.CUSTOMER, CustomerType.NEW);
        return bookingRepository.save(Booking.builder().customer(guest).room(room).checkInDate(in).checkOutDate(in.plusDays(nights))
                .checkInTime(LocalTime.of(14, 0)).checkOutTime(LocalTime.of(12, 0)).numberOfGuests(2)
                .guestName("Khach So Sanh").guestPhone("0900000000").guestEmail(guest.getEmail())
                .totalAmount(BigDecimal.valueOf(total)).discountAmount(BigDecimal.ZERO).status(BookingStatus.CHECKED_OUT).build());
    }

    private void data() {
        Booking b25 = stay(LocalDate.of(2025, 3, 10), 2, 2_000_000);
        stay(LocalDate.of(2024, 3, 10), 2, 1_000_000);
        // Don cuoi thang 6 -> 1/7: chi 1 dem nam trong 6 thang dau
        stay(LocalDate.of(2025, 6, 30), 2, 800_000);
        BookingCharge spa = chargeRepository.save(BookingCharge.builder().booking(b25).type(ChargeType.ROOM_SERVICE)
                .description("Ăn tối").amount(BigDecimal.valueOf(300_000)).build());
        // created_at khong cap nhat qua JPA (updatable = false) -> gan ca tren entity lan trong DB
        spa.setCreatedAt(LocalDateTime.of(2025, 4, 2, 19, 0));
        chargeRepository.flush();
        jdbcTemplate.update("update booking_charges set created_at = ? where id = ?", LocalDateTime.of(2025, 4, 2, 19, 0), spa.getId());
        expenseService.updateCostSettings(Map.of(ChargeType.ROOM_SERVICE, 40), BigDecimal.ZERO, BigDecimal.ZERO);
        expenseService.create(Expense.Category.PAYROLL, "Lương lễ tân", BigDecimal.valueOf(1_000_000), Expense.Recurrence.MONTHLY,
                null, YearMonth.of(2024, 1), null, "test");
        expenseService.create(Expense.Category.MAINTENANCE, "Sửa máy lạnh phòng 101", BigDecimal.valueOf(500_000), Expense.Recurrence.ONE_OFF,
                LocalDate.of(2025, 2, 15), null, null, "test");
    }

    @Test
    void firstHalf_2025_vs_2024_byMonthAndLineItem() {
        data();
        LocalDate today = LocalDate.of(2026, 12, 4);
        List<Integer> years = profitService.availableYears(today);
        assertThat(years).contains(2026, 2025, 2024);
        ProfitService.YearCompare c = profitService.compareYears(2025, 2024, 1, 6, years, today);

        assertThat(c.cutoff()).isNull();
        assertThat(c.spanA().from()).isEqualTo(LocalDate.of(2025, 1, 1));
        assertThat(c.spanA().toExclusive()).isEqualTo(LocalDate.of(2025, 7, 1));
        // 2.000.000 + 1 dem cua don 30/6 (400.000) + dich vu 300.000
        assertThat(c.totalA().roomRevenue()).isEqualByComparingTo("2400000");
        assertThat(c.totalA().totalRevenue()).isEqualByComparingTo("2700000");
        assertThat(c.totalB().totalRevenue()).isEqualByComparingTo("1000000");
        // Chi phi 2025: luong 6 thang + sua may lanh + gia von 40% dich vu
        assertThat(c.totalA().totalCost()).isEqualByComparingTo("6620000");
        assertThat(c.totalB().totalCost()).isEqualByComparingTo("6000000");
        assertThat(c.delta().revenue()).isEqualTo(170.0);

        assertThat(c.months()).hasSize(6);
        assertThat(c.months().get(2).a().totalRevenue()).isEqualByComparingTo("2000000");
        assertThat(c.months().get(2).b().totalRevenue()).isEqualByComparingTo("1000000");
        // Thang cong lai = tong ky
        assertThat(c.months().stream().map(m -> m.a().totalRevenue()).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo(c.totalA().totalRevenue());

        List<ProfitService.LineItem> items = ProfitService.lineItems(c.totalA(), c.totalB());
        assertThat(items).anySatisfy(i -> {
            assertThat(i.label()).isEqualTo("Chi phí: Sửa chữa, bảo trì");
            assertThat(i.values().get(0)).isEqualByComparingTo("500000");
            assertThat(i.values().get(1)).isEqualByComparingTo("0");
        });

        // Chi tiet cong lai dung bang tong
        BigDecimal rev = profitService.revenueLines(c.spanA().from(), c.spanA().toExclusive()).stream()
                .map(ProfitService.RevenueLine::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(rev).isEqualByComparingTo(c.totalA().totalRevenue());
        List<ProfitService.CostLine> costs = profitService.costLines(c.spanA().from(), c.spanA().toExclusive());
        assertThat(costs.stream().map(ProfitService.CostLine::amount).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo(c.totalA().totalCost());
        assertThat(costs).filteredOn(l -> l.note().startsWith("Lương lễ tân")).hasSize(6);
        assertThat(costs).anyMatch(l -> l.group().equals("Giá vốn dịch vụ") && l.amount().compareTo(BigDecimal.valueOf(120_000)) == 0);
    }

    @Test
    void runningPeriod_cutsEveryYearAtSameDay() {
        data();
        LocalDate today = LocalDate.of(2025, 3, 11);
        ProfitService.YearCompare c = profitService.compareYears(2025, 2024, 1, 3, List.of(2025, 2024), today);
        assertThat(c.cutoff()).isNotNull();
        assertThat(c.spanA().toExclusive()).isEqualTo(LocalDate.of(2025, 3, 12));
        assertThat(c.spanB().toExclusive()).isEqualTo(LocalDate.of(2024, 3, 12));
        // Cung 2 dem (10, 11/3) moi nam
        assertThat(c.totalA().roomRevenue()).isEqualByComparingTo("2000000");
        assertThat(c.totalB().roomRevenue()).isEqualByComparingTo("1000000");
        assertThat(c.months().get(2).a()).isNotNull();
    }

    @Test
    void page_andExcel() throws Exception {
        data();
        User accountant = persistUser(UserRole.ACCOUNTANT, null);
        mockMvc.perform(get("/admin/accounting/pnl/so-sanh").with(as(accountant)).param("nam", "2025").param("soVoi", "2024").param("ky", "6-dau"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("6 tháng đầu năm: 2025 với 2024")))
                .andExpect(content().string(containsString("2.700.000")))
                .andExpect(content().string(containsString("+170,0%")))
                .andExpect(content().string(containsString("Chi phí: Sửa chữa, bảo trì")))
                .andExpect(content().string(containsString("id=\"cpMonths\"")));
        mockMvc.perform(get("/admin/accounting/pnl").with(as(accountant)))
                .andExpect(content().string(containsString("/admin/accounting/pnl/so-sanh")));
        // Tuy chon thang 3 - 4
        mockMvc.perform(get("/admin/accounting/pnl/so-sanh").with(as(accountant)).param("nam", "2025").param("soVoi", "2024")
                        .param("ky", "tuy-chon").param("tu", "4").param("den", "3"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("tháng 3 - 4: 2025 với 2024")));

        byte[] xlsx = mockMvc.perform(get("/admin/accounting/pnl/so-sanh/export").with(as(accountant))
                        .param("nam", "2025").param("soVoi", "2024").param("ky", "6-dau"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("so-sanh-lai-lo-2025-2024-thang-1-6.xlsx")))
                .andReturn().getResponse().getContentAsByteArray();
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            assertThat(wb.getSheet("So sanh 2025 - 2024")).isNotNull();
            assertThat(wb.getSheet("Theo thang")).isNotNull();
            assertThat(wb.getSheet("Cung ky cac nam")).isNotNull();
            Sheet thu = wb.getSheet("Chi tiet thu 2025");
            Sheet chi = wb.getSheet("Chi tiet chi 2025");
            assertThat(wb.getSheet("Chi tiet thu 2024")).isNotNull();
            assertThat(wb.getSheet("Chi tiet chi 2024")).isNotNull();
            assertThat(text(thu)).contains("Tiền phòng", "Khach So Sanh", "Dịch vụ: ");
            assertThat(text(chi)).contains("Sửa máy lạnh phòng 101", "Lương lễ tân (cố định hằng tháng)", "TỔNG CHI");
            Row last = chi.getRow(chi.getLastRowNum());
            assertThat(last.getCell(4).getCellFormula()).startsWith("SUM(E2:E");
        }
        mockMvc.perform(get("/admin/accounting/pnl/so-sanh").with(as(persistUser(UserRole.STAFF, null)))).andExpect(status().isForbidden());
    }

    private static String text(Sheet s) {
        StringBuilder b = new StringBuilder();
        for (Row r : s) {
            for (Cell c : r) {
                if (c.getCellType() == org.apache.poi.ss.usermodel.CellType.STRING) {
                    b.append(c.getStringCellValue()).append('|');
                }
            }
        }
        return b.toString();
    }
}

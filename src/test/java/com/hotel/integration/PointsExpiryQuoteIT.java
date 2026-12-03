package com.hotel.integration;

import com.hotel.entity.*;
import com.hotel.repository.PointTransactionRepository;
import com.hotel.service.LoyaltyService;
import com.hotel.service.PricingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Han diem thuong (het han sau N ngay khong tich / dung diem) va bao gia tuc thi tren trang xac nhan dat phong
class PointsExpiryQuoteIT extends ItFixtures {

    @Autowired private PointTransactionRepository transactionRepository;
    @Autowired private LoyaltyService loyaltyService;
    @Autowired private PricingService pricingService;

    private User customer;
    private Room room;

    @BeforeEach
    void seed() {
        pricingService.updatePointsExpiryDays(365);
        customer = persistUser(UserRole.CUSTOMER, CustomerType.NEW);
        room = persistRoom(persistRoomType("Hang Bao Gia IT", 1_000_000, 2), 1_000_000, RoomStatus.AVAILABLE);
    }

    private User fresh() {
        return userRepository.findById(customer.getId()).orElseThrow();
    }

    // Cho khach diem kem 1 giao dich tich diem cach day `daysAgo` ngay
    private void earnedDaysAgo(int points, int daysAgo) {
        User u = fresh();
        u.setLoyaltyPoints(points);
        userRepository.save(u);
        transactionRepository.save(PointTransaction.builder().user(u).type(PointTransaction.Type.EARN)
                .points(points).balanceAfter(points).createdAt(LocalDateTime.now().minusDays(daysAgo)).build());
    }

    @Test
    void pointsExpire_afterInactivity_andActivityExtends() {
        earnedDaysAgo(800, 400);
        LoyaltyService.Expiry e = loyaltyService.expiryOf(customer);
        assertThat(e.date()).isEqualTo(LocalDate.now().minusDays(400).plusDays(365));

        assertThat(loyaltyService.expireDue(LocalDate.now())).isGreaterThanOrEqualTo(1);
        assertThat(fresh().getPointsBalance()).isZero();
        assertThat(transactionRepository.findRecent(customer.getId(), PageRequest.of(0, 1)).get(0).getType())
                .isEqualTo(PointTransaction.Type.EXPIRE);
        // Chay lai khong tru them
        loyaltyService.expireDue(LocalDate.now());
        assertThat(transactionRepository.findRecent(customer.getId(), PageRequest.of(0, 10))).hasSize(2);
    }

    @Test
    void recentActivity_keepsPoints_andReminderListFindsExpiringSoon() {
        earnedDaysAgo(300, 335);
        loyaltyService.expireDue(LocalDate.now());
        assertThat(fresh().getPointsBalance()).isEqualTo(300);
        LoyaltyService.Expiry e = loyaltyService.expiryOf(customer);
        assertThat(e.daysLeft()).isEqualTo(30);
        assertThat(e.soon()).isTrue();
        assertThat(loyaltyService.holdersExpiringOn(LocalDate.now().plusDays(30)))
                .extracting(User::getId).contains(customer.getId());
    }

    @Test
    void zeroDays_disablesExpiry_andAdminValidates() throws Exception {
        earnedDaysAgo(500, 900);
        pricingService.updatePointsExpiryDays(0);
        loyaltyService.expireDue(LocalDate.now());
        assertThat(fresh().getPointsBalance()).isEqualTo(500);
        assertThat(loyaltyService.expiryOf(customer).date()).isNull();

        var admin = persistUser(UserRole.ADMIN, null);
        mockMvc.perform(post("/admin/pricing/points-expiry").with(csrf()).with(as(admin)).param("pointsExpiryDays", "30"))
                .andExpect(flash().attribute("errorMessage", containsString("90")));
        mockMvc.perform(post("/admin/pricing/points-expiry").with(csrf()).with(as(admin)).param("pointsExpiryDays", "730"))
                .andExpect(flash().attribute("successMessage", containsString("730 ngày")));
        assertThat(pricingService.getSettings().getEffectivePointsExpiryDays()).isEqualTo(730);
    }

    @Test
    void quote_showsAmountToPay_withCodeAndPoints_matchingTheRealBooking() throws Exception {
        earnedDaysAgo(1500, 10);
        persistCode("BAOGIA10", DiscountType.PERCENTAGE, 10, null, true);
        LocalDate in = nextWeekday(LocalDate.now().plusDays(70));
        String out = in.plusDays(2).toString();

        // 2 dem x 1.000.000 = 2.000.000; ma -10% = 1.800.000; 300 diem = -300.000 -> 1.500.000
        mockMvc.perform(get("/customer/bookings/quote").with(as(customer)).param("roomId", room.getId().toString())
                        .param("checkIn", in.toString()).param("checkOut", out).param("code", "baogia10").param("points", "300"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value("1.500.000đ"))
                .andExpect(jsonPath("$.code.ok").value(true))
                .andExpect(jsonPath("$.points.ok").value(true))
                .andExpect(jsonPath("$.maxPoints").value(900))
                .andExpect(jsonPath("$.savings").value("Bạn tiết kiệm 500.000đ"));

        // Ma sai / diem vuot tran: bao loi tung o, tong khong tru
        mockMvc.perform(get("/customer/bookings/quote").with(as(customer)).param("roomId", room.getId().toString())
                        .param("checkIn", in.toString()).param("checkOut", out).param("code", "KHONGCO").param("points", "5000"))
                .andExpect(jsonPath("$.total").value("2.000.000đ"))
                .andExpect(jsonPath("$.code.ok").value(false))
                .andExpect(jsonPath("$.points.ok").value(false))
                .andExpect(jsonPath("$.savings").value(nullValue()));

        // Trang xac nhan hien khung tom tat + han diem
        mockMvc.perform(get("/customer/bookings/new").with(as(customer)).param("roomId", room.getId().toString())
                        .param("checkIn", in.toString()).param("checkOut", out))
                .andExpect(content().string(containsString("Tóm tắt thanh toán")))
                .andExpect(content().string(containsString("Còn phải thanh toán")))
                .andExpect(content().string(containsString("Hết hạn ngày " + LocalDate.now().minusDays(10).plusDays(365)
                        .format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")))));

        // Dat that: tong don dung bang bao gia
        mockMvc.perform(post("/customer/bookings/new").with(csrf()).with(as(customer))
                        .param("roomId", room.getId().toString()).param("checkIn", in.toString()).param("checkOut", out)
                        .param("checkInTime", "14:00").param("checkOutTime", "12:00")
                        .param("guestName", customer.getFullName()).param("guestPhone", customer.getPhoneNumber())
                        .param("guestEmail", customer.getEmail()).param("discountCode", "BAOGIA10").param("pointsToUse", "300"))
                .andExpect(status().is3xxRedirection());
        Booking b = bookingRepository.findAll().stream().filter(x -> x.getCustomer().getId().equals(customer.getId()))
                .max(java.util.Comparator.comparing(Booking::getId)).orElseThrow();
        assertThat(b.getTotalAmount()).isEqualByComparingTo("1500000");
    }

    private static LocalDate nextWeekday(LocalDate d) {
        while (d.getDayOfWeek().getValue() >= 4) {
            d = d.plusDays(1);
        }
        return d;
    }
}

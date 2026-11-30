package com.hotel.integration;

import com.hotel.entity.*;
import com.hotel.service.MySuggestionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// "Goi y cua toi": phong da dat (chi khach tung dat) + goi y theo 3 muc gia Tiet kiem / Tieu chuan / Cao cap
class MySuggestionIT extends ItFixtures {

    @Autowired private MySuggestionService service;

    @Test
    void tiers_orderedByPrice_cheapestIsBudget_priciestIsPremium_respectCapacity() {
        RoomType cheap = persistRoomType("Goi Y Re Nhat IT", 1_000, 2);
        RoomType dear = persistRoomType("Goi Y Dat Nhat IT", 99_000_000, 2);
        RoomType tiny = persistRoomType("Goi Y Mot Nguoi IT", 500, 1);
        persistRoom(cheap, 1_000, RoomStatus.AVAILABLE);
        persistRoom(dear, 99_000_000, RoomStatus.AVAILABLE);
        persistRoom(tiny, 500, RoomStatus.AVAILABLE);
        persistRoom(persistRoomType("Goi Y Vua Phai IT", 2_000_000, 3), 2_000_000, RoomStatus.AVAILABLE);

        MySuggestionService.Overview o = service.overview(null, null);
        assertThat(o.hasStays()).isFalse();
        assertThat(o.personalized()).isFalse();
        assertThat(o.guests()).isEqualTo(2);
        List<MySuggestionService.TierBlock> tiers = o.tiers();
        assertThat(tiers).extracting(MySuggestionService.TierBlock::tier).containsExactly(
                MySuggestionService.Tier.BUDGET, MySuggestionService.Tier.STANDARD, MySuggestionService.Tier.PREMIUM);
        for (int i = 1; i < tiers.size(); i++) {
            assertThat(tiers.get(i).minPrice()).isGreaterThanOrEqualTo(tiers.get(i - 1).maxPrice());
        }
        // Loai 1 nguoi re hon nhung khong du cho 2 khach -> khong duoc goi y
        assertThat(tiers).flatExtracting(t -> concat(t)).noneMatch(p -> p.type().getId().equals(tiny.getId()));
        // Re nhat nam o muc Tiet kiem, dat nhat o muc Cao cap
        assertThat(tiers.get(0).minPrice()).isEqualByComparingTo(BigDecimal.valueOf(1_000));
        assertThat(tiers.get(2).maxPrice()).isEqualByComparingTo(BigDecimal.valueOf(99_000_000));
        assertThat(cheap.getId()).isNotNull();
        assertThat(dear.getId()).isNotNull();
        assertThat(o.highlight()).isEqualTo(MySuggestionService.Tier.STANDARD);
    }

    @Test
    void customerWithBookings_seesUpcomingAndPastStays_badges() {
        RoomType type = persistRoomType("Goi Y Phong Cua Toi IT", 1_200_000, 2);
        Room room = persistRoom(type, 1_200_000, RoomStatus.AVAILABLE);
        User me = persistUser(UserRole.CUSTOMER, CustomerType.NEW);
        persistBooking(me, room, BookingStatus.CONFIRMED, 5, 2);
        persistBooking(me, room, BookingStatus.CHECKED_OUT, -10, 3);
        persistBooking(me, room, BookingStatus.CANCELLED, 20, 1);

        MySuggestionService.Overview o = service.overview(me.getId(), null);
        assertThat(o.upcoming()).hasSize(1);
        assertThat(o.upcoming().get(0).daysUntil()).isEqualTo(5);
        assertThat(o.past()).hasSize(1);
        assertThat(o.past().get(0).reviewable()).isTrue();
        assertThat(o.totalStays()).isEqualTo(1);
        assertThat(o.totalNights()).isEqualTo(3);
        assertThat(o.personalized()).isTrue();
        assertThat(o.tiers()).flatExtracting(t -> concat(t))
                .filteredOn(p -> p.type().getId().equals(type.getId())).allMatch(MySuggestionService.Pick::stayedBefore);
    }

    @Test
    void page_showsStaysOnlyForCustomersWhoBooked() throws Exception {
        RoomType type = persistRoomType("Goi Y Trang Cua Toi IT", 1_300_000, 2);
        Room room = persistRoom(type, 1_300_000, RoomStatus.AVAILABLE);

        // Khach vang lai: chi goi y + moi dang nhap
        mockMvc.perform(get("/rooms/suggest")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Gợi ý phòng theo mức giá")))
                .andExpect(content().string(containsString("Đăng nhập để theo dõi phòng đã đặt")))
                .andExpect(content().string(not(containsString("Phòng bạn đã đặt"))))
                .andExpect(content().string(containsString("Gợi ý cho tôi")))
                // Cot phai khi chua bam goi y: tom tat lua chon, chon nhanh, cach chon phong
                .andExpect(content().string(containsString("Lựa chọn của bạn")))
                .andExpect(content().string(containsString("Trăng mật view biển")))
                .andExpect(content().string(containsString("purpose=COUPLE")))
                .andExpect(content().string(containsString("Chúng tôi chọn phòng thế nào?")));
        // Bam chon nhanh -> ra ket qua, khong con cot tom tat
        mockMvc.perform(get("/rooms/suggest").param("guests", "2").param("purpose", "COUPLE").param("view", "SEA")
                        .param("priorities", "BATHTUB", "BALCONY"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Lựa chọn của bạn"))));

        // Da dang nhap, chua dat: chao + goi y, khong co phong da dat
        User fresh = persistUser(UserRole.CUSTOMER, CustomerType.NEW);
        mockMvc.perform(get("/rooms/suggest").with(as(fresh))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Chào")))
                .andExpect(content().string(containsString("Gợi ý phòng theo mức giá")))
                .andExpect(content().string(not(containsString("Phòng bạn đã đặt"))))
                .andExpect(content().string(not(containsString("Đăng nhập để theo dõi"))));

        // Da dat: them phong da dat (sap toi + da o)
        User me = persistUser(UserRole.CUSTOMER, CustomerType.NEW);
        Booking next = persistBooking(me, room, BookingStatus.CONFIRMED, 3, 2);
        persistBooking(me, room, BookingStatus.CHECKED_OUT, -8, 2);
        mockMvc.perform(get("/rooms/suggest").with(as(me))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Phòng bạn đã đặt")))
                .andExpect(content().string(containsString("ngày nữa")))
                .andExpect(content().string(containsString("/customer/bookings/" + next.getId())))
                .andExpect(content().string(containsString("Đặt lại")))
                .andExpect(content().string(containsString("Viết đánh giá")));
    }

    private static List<MySuggestionService.Pick> concat(MySuggestionService.TierBlock t) {
        List<MySuggestionService.Pick> all = new java.util.ArrayList<>();
        all.add(t.top());
        all.addAll(t.others());
        return all;
    }
}

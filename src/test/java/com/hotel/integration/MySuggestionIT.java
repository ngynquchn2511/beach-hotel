package com.hotel.integration;

import com.hotel.entity.*;
import com.hotel.service.MySuggestionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// "Goi y cua toi": phong da dat (chi khach tung dat) o dau trang Goi y phong; cot phai form khi chua bam goi y
class MySuggestionIT extends ItFixtures {

    @Autowired private MySuggestionService service;

    @Test
    void anonymous_hasNoStays() {
        assertThat(service.overview(null).hasStays()).isFalse();
    }

    @Test
    void customerWithBookings_seesUpcomingAndPastStays_cancelledIgnored() {
        RoomType type = persistRoomType("Goi Y Phong Cua Toi IT", 1_200_000, 2);
        Room room = persistRoom(type, 1_200_000, RoomStatus.AVAILABLE);
        User me = persistUser(UserRole.CUSTOMER, CustomerType.NEW);
        persistBooking(me, room, BookingStatus.CONFIRMED, 5, 2);
        persistBooking(me, room, BookingStatus.CHECKED_OUT, -10, 3);
        persistBooking(me, room, BookingStatus.CANCELLED, 20, 1);

        MySuggestionService.Overview o = service.overview(me.getId());
        assertThat(o.upcoming()).hasSize(1);
        assertThat(o.upcoming().get(0).daysUntil()).isEqualTo(5);
        assertThat(o.past()).hasSize(1);
        assertThat(o.past().get(0).reviewable()).isTrue();
        assertThat(o.totalStays()).isEqualTo(1);
        assertThat(o.totalNights()).isEqualTo(3);
        // 2 don khong huy cung loai -> "Hay chon"
        assertThat(o.favouriteType()).isEqualTo(type.getLocalizedName());
    }

    @Test
    void page_showsStaysOnlyForCustomersWhoBooked() throws Exception {
        RoomType type = persistRoomType("Goi Y Trang Cua Toi IT", 1_300_000, 2);
        Room room = persistRoom(type, 1_300_000, RoomStatus.AVAILABLE);

        // Khach vang lai: khong co phong da dat, khong con khoi 3 muc gia; cot phai form co tom tat / chon nhanh
        mockMvc.perform(get("/rooms/suggest")).andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Phòng bạn đã đặt"))))
                .andExpect(content().string(not(containsString("Gợi ý phòng theo mức giá"))))
                .andExpect(content().string(containsString("Gợi ý cho tôi")))
                .andExpect(content().string(not(containsString("Lựa chọn của bạn"))))
                .andExpect(content().string(not(containsString("Chúng tôi chọn phòng thế nào?"))))
                .andExpect(content().string(containsString("Trăng mật view biển")))
                .andExpect(content().string(containsString("purpose=COUPLE")));
        // Bam chon nhanh -> ra ket qua, khong con khoi chon nhanh
        mockMvc.perform(get("/rooms/suggest").param("guests", "2").param("purpose", "COUPLE").param("view", "SEA")
                        .param("priorities", "BATHTUB", "BALCONY"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Trăng mật view biển"))));

        // Da dang nhap, chua dat: chao, khong co phong da dat
        User fresh = persistUser(UserRole.CUSTOMER, CustomerType.NEW);
        mockMvc.perform(get("/rooms/suggest").with(as(fresh))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Chào")))
                .andExpect(content().string(not(containsString("Phòng bạn đã đặt"))));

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
}

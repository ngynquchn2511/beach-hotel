package com.hotel.integration;

import com.hotel.entity.*;
import com.hotel.repository.ReviewRepository;
import com.hotel.service.ExecutiveBoardService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Bang dieu hanh o trang Tong quan: viec can xu ly, so do phong, 14 ngay toi, danh gia, lai lo theo quyen
class ExecutiveBoardIT extends ItFixtures {

    @Autowired ExecutiveBoardService boardService;
    @Autowired ReviewRepository reviewRepository;

    @Test
    void boardShowsAlerts_roomMap_reviews_andFinanceByRole() throws Exception {
        RoomType type = persistRoomType("Hang Dieu Hanh IT", 1_000_000, 2);
        Room overdueRoom = persistRoom(type, 1_000_000, RoomStatus.OCCUPIED);
        Room pendingRoom = persistRoom(type, 1_000_000, RoomStatus.AVAILABLE);
        User guest = persistUser(UserRole.CUSTOMER, CustomerType.NEW);

        // Khach dang o qua ngay tra phong -> viec gap; don cho xac nhan -> viec can lam
        Booking overdue = persistBooking(guest, overdueRoom, BookingStatus.CHECKED_IN, -3, 2);
        overdue.setGuestName("Khách Quá Hạn IT");
        bookingRepository.save(overdue);
        persistBooking(guest, pendingRoom, BookingStatus.PENDING, 5, 2);

        // Danh gia 2 sao chua tra loi
        Booking past = persistBooking(guest, pendingRoom, BookingStatus.CHECKED_OUT, -10, 2);
        Review low = new Review();
        low.setBooking(past);
        low.setCustomer(guest);
        low.setRating(2);
        low.setComment("Phòng ồn quá IT");
        low.setCreatedAt(LocalDateTime.now().minusDays(1));
        reviewRepository.save(low);

        ExecutiveBoardService.Board board = boardService.build(LocalDateTime.now(), true, true);
        assertThat(board.alerts()).anySatisfy(a -> {
            assertThat(a.level()).isEqualTo("danger");
            assertThat(a.label()).contains("quá hạn trả phòng");
        });
        assertThat(board.alerts()).anySatisfy(a -> assertThat(a.link()).isEqualTo("/admin/bookings?status=PENDING"));
        assertThat(board.alerts()).anySatisfy(a -> assertThat(a.link()).isEqualTo("/admin/reviews?replied=false"));
        // Viec gap dung dau danh sach
        assertThat(board.alerts().get(0).level()).isEqualTo("danger");
        assertThat(board.rooms()).anySatisfy(t -> {
            assertThat(t.room().getId()).isEqualTo(overdueRoom.getId());
            assertThat(t.getCss()).isEqualTo("overdue");
            assertThat(t.getState()).isEqualTo("overdue");
            assertThat(t.getOverdueDays()).isPositive();
            assertThat(t.guest().getId()).isEqualTo(overdue.getId());
        });
        assertThat(board.forecast().days()).hasSize(ExecutiveBoardService.FORECAST_DAYS);
        assertThat(board.reviews().low()).isGreaterThanOrEqualTo(1);
        assertThat(board.finance()).isNotNull();
        assertThat(board.finance().pnl().trend()).hasSize(12);

        // Ke toan: thay lai lo, khong thay viec van hanh
        ExecutiveBoardService.Board acc = boardService.build(LocalDateTime.now(), false, true);
        assertThat(acc.alerts()).noneMatch(a -> a.link().startsWith("/admin/bookings"));

        User admin = persistUser(UserRole.ADMIN, null);
        String html = mockMvc.perform(get("/admin/dashboard").with(as(admin)))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        // Bo cuc: dung 1 hang the; moi bieu do nam trong 1 "man" rieng (cao vua man hinh)
        assertThat(html.split("class=\"db-kpis\"", -1)).hasSize(2);
        assertThat(html).doesNotContain("class=\"row g-3 mt-2\"");
        assertThat(html.split("class=\"db-screen\"", -1)).hasSize(5);   // 14 ngay toi, lai lo, doanh thu ky, co cau
        assertThat(html).contains("id=\"doanh-thu-ky\"").contains("id=\"co-cau\"").contains("Đơn hủy chờ hoàn cọc");
        mockMvc.perform(get("/admin/dashboard").with(as(admin)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bảng điều hành")))
                .andExpect(content().string(containsString("Khách quá hạn trả phòng chưa check-out")))
                .andExpect(content().string(containsString("so-do-phong")))
                .andExpect(content().string(containsString("Quá hạn trả")))
                .andExpect(content().string(containsString("Trả phòng hôm nay")))
                .andExpect(content().string(containsString("data-rm-filter=\"overdue\"")))
                .andExpect(content().string(containsString("Công suất 14 ngày tới")))
                .andExpect(content().string(containsString("Phòng ồn quá IT")))
                .andExpect(content().string(containsString("lai-lo-thang")))
                .andExpect(content().string(containsString("<h5 class=\"fw-bold mb-1\">Phân tích · ")));

        // Tong quan chi quan tri xem
        User staff = persistUser(UserRole.STAFF, null);
        mockMvc.perform(get("/admin/dashboard").with(as(staff))).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/dashboard").with(as(persistUser(UserRole.ACCOUNTANT, null)))).andExpect(status().isForbidden());

        // Le tan: viec can xu ly + so do phong o trang Hom nay, khong co lai lo
        mockMvc.perform(get("/admin/today").with(as(staff)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("can-xu-ly")))
                .andExpect(content().string(containsString("Khách quá hạn trả phòng chưa check-out")))
                .andExpect(content().string(containsString("so-do-phong")))
                .andExpect(content().string(containsString("data-rm-filter=\"overdue\"")))
                .andExpect(content().string(not(containsString("id=\"lai-lo-thang\""))));
    }

    @Test
    void roomNumbersSortNumerically() {
        assertThat(ExecutiveBoardService.compareRoomNumber("101", "1001")).isNegative();
        assertThat(ExecutiveBoardService.compareRoomNumber("201", "105")).isPositive();
        assertThat(ExecutiveBoardService.compareRoomNumber("A2", "A1")).isPositive();
    }
}

package com.hotel.integration;

import com.hotel.entity.*;
import com.hotel.repository.SpaPackageRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Trang Dich vu -> nut "Dat lich" (tung goi spa) / "Dat ban" -> don phong dang o (chon san goi + ngay) hoac buoc chon don
class FacilityFromServicesIT extends ItFixtures {

    @Autowired private SpaPackageRepository spaPackageRepository;

    private User customer;
    private Booking booking;
    private SpaPackage facial;

    @BeforeEach
    void seed() {
        customer = persistUser(UserRole.CUSTOMER, CustomerType.NEW);
        Room room = persistRoom(persistRoomType("Hang Spa Dich Vu IT", 900_000, 2), 900_000, RoomStatus.AVAILABLE);
        booking = persistBooking(customer, room, BookingStatus.CONFIRMED, 2, 3);
        facial = spaPackageRepository.findAll().stream().filter(p -> "Facial care".equals(p.getNameEn())).findFirst().orElseThrow();
    }

    @Test
    void servicesPage_hasBookButtons_andCarriesDateFromWeatherPlan() throws Exception {
        LocalDate day = LocalDate.now().plusDays(3);
        mockMvc.perform(get("/services").param("date", day.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/customer/services/facility?kind=SPA&amp;packageId=" + facial.getId() + "&amp;date=" + day)))
                .andExpect(content().string(containsString("/customer/services/facility?kind=RESTAURANT&amp;date=" + day)))
                .andExpect(content().string(containsString("fac-date-note")));
        // Ngay da qua -> bo qua
        mockMvc.perform(get("/services").param("date", LocalDate.now().minusDays(1).toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("fac-date-note"))))
                .andExpect(content().string(containsString("/customer/services/facility?kind=RESTAURANT\"")));
    }

    @Test
    void anonymous_mustLogIn() throws Exception {
        mockMvc.perform(get("/customer/services/facility").param("kind", "SPA").param("packageId", facial.getId().toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("**/login"));
    }

    @Test
    void oneBooking_opensItsSpaForm_withPackageAndDatePicked() throws Exception {
        LocalDate day = booking.getCheckInDate().plusDays(1);
        mockMvc.perform(get("/customer/services/facility").with(as(customer))
                        .param("kind", "SPA").param("packageId", facial.getId().toString()).param("date", day.toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/customer/bookings/" + booking.getId() + "?fac=SPA&spaPackageId=" + facial.getId()
                        + "&facDate=" + day + "#spa-nha-hang"));

        mockMvc.perform(get("/customer/bookings/" + booking.getId()).with(as(customer))
                        .param("fac", "SPA").param("spaPackageId", facial.getId().toString()).param("facDate", day.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(matchesPattern("(?s).*<option value=\"" + facial.getId() + "\"[^>]*selected=\"selected\".*")))
                .andExpect(content().string(containsString("value=\"" + day + "\"")))
                .andExpect(content().string(matchesPattern("(?s).*class=\"col-md-6 fac-form fac-picked\"[^>]*id=\"fac-spa\".*")));

        // Ngay ngoai thoi gian o -> khong dien san
        LocalDate outside = booking.getCheckOutDate().plusDays(5);
        mockMvc.perform(get("/customer/bookings/" + booking.getId()).with(as(customer))
                        .param("fac", "RESTAURANT").param("facDate", outside.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("value=\"" + outside + "\""))))
                .andExpect(content().string(matchesPattern("(?s).*class=\"col-md-6 fac-form fac-picked\"[^>]*id=\"fac-restaurant\".*")));
    }

    @Test
    void severalBookings_askWhichOne_dateNarrowsToCoveringStay() throws Exception {
        Room room2 = persistRoom(persistRoomType("Hang Spa Dich Vu IT 2", 900_000, 2), 900_000, RoomStatus.AVAILABLE);
        Booking later = persistBooking(customer, room2, BookingStatus.CONFIRMED, 20, 2);
        Booking cancelled = persistBooking(customer, room2, BookingStatus.CANCELLED, 30, 2);

        mockMvc.perform(get("/customer/services/facility").with(as(customer)).param("kind", "RESTAURANT"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Đặt bàn nhà hàng")))
                .andExpect(content().string(containsString("/customer/bookings/" + booking.getId() + "?fac=RESTAURANT")))
                .andExpect(content().string(containsString("/customer/bookings/" + later.getId() + "?fac=RESTAURANT")))
                .andExpect(content().string(not(containsString("/customer/bookings/" + cancelled.getId() + "?"))));

        // Ngay nam trong don sau -> vao thang don do
        LocalDate day = later.getCheckInDate();
        mockMvc.perform(get("/customer/services/facility").with(as(customer)).param("kind", "RESTAURANT").param("date", day.toString()))
                .andExpect(redirectedUrl("/customer/bookings/" + later.getId() + "?fac=RESTAURANT&facDate=" + day + "#spa-nha-hang"));
    }

    @Test
    void noActiveBooking_suggestsBookingARoom() throws Exception {
        User fresh = persistUser(UserRole.CUSTOMER, CustomerType.NEW);
        mockMvc.perform(get("/customer/services/facility").with(as(fresh)).param("kind", "SPA").param("packageId", facial.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Đặt lịch spa: " + facial.getName())))
                .andExpect(content().string(containsString("Hãy đặt phòng trước")));
        // Goi khong ton tai -> ve trang dich vu
        mockMvc.perform(get("/customer/services/facility").with(as(fresh)).param("kind", "SPA").param("packageId", "999999"))
                .andExpect(redirectedUrl("/services#spa-nha-hang"));
    }
}

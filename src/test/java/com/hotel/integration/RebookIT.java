package com.hotel.integration;

import com.hotel.entity.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Lich su dat phong -> nut "Dat lai" -> trang phong cu, dien san so khach / combo / so dem, ngay trong gan nhat
class RebookIT extends ItFixtures {

    private User customer;
    private Room room;
    private Booking past;

    @BeforeEach
    void seed() {
        customer = persistUser(UserRole.CUSTOMER, CustomerType.NEW);
        room = persistRoom(persistRoomType("Hang Dat Lai IT", 800_000, 3), 800_000, RoomStatus.AVAILABLE);
        past = persistBooking(customer, room, BookingStatus.CHECKED_OUT, -10, 3);
        past.setNumberOfGuests(2);
        past.setCombo(persistCombo("Combo Dat Lai IT", 300_000, true));
        past = bookingRepository.save(past);
    }

    @Test
    void historyShowsRebookButton() throws Exception {
        mockMvc.perform(get("/customer/bookings").with(as(customer)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/customer/bookings/" + past.getId() + "/rebook")))
                .andExpect(content().string(containsString("Đặt lại")));
    }

    @Test
    void rebook_prefillsGuestsComboNights_fromTomorrow() throws Exception {
        LocalDate in = LocalDate.now().plusDays(1);
        mockMvc.perform(get("/customer/bookings/" + past.getId() + "/rebook").with(as(customer)))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/customer/rooms/" + room.getId() + "?checkIn=" + in + "&checkOut=" + in.plusDays(3)
                        + "&guests=2&comboId=" + past.getCombo().getId() + "#dat-phong"))
                .andExpect(flash().attribute("rebookMessage", containsString("3 đêm")));
    }

    @Test
    void rebook_skipsBusyDays_andInactiveCombo() throws Exception {
        // Phong co khach tu ngay mai 4 dem -> ngay trong gan nhat la sau do
        persistBooking(persistUser(UserRole.CUSTOMER, CustomerType.NEW), room, BookingStatus.CONFIRMED, 1, 4);
        past.getCombo().setActive(false);
        comboRepository.save(past.getCombo());
        LocalDate in = LocalDate.now().plusDays(5);
        mockMvc.perform(get("/customer/bookings/" + past.getId() + "/rebook").with(as(customer)))
                .andExpect(redirectedUrl("/customer/rooms/" + room.getId() + "?checkIn=" + in + "&checkOut=" + in.plusDays(3)
                        + "&guests=2#dat-phong"));
    }

    @Test
    void otherCustomer_cannotRebook() throws Exception {
        User other = persistUser(UserRole.CUSTOMER, CustomerType.NEW);
        mockMvc.perform(get("/customer/bookings/" + past.getId() + "/rebook").with(as(other)))
                .andExpect(redirectedUrl("/customer/bookings"));
    }

    @Test
    void roomPageShowsRebookNotice() throws Exception {
        mockMvc.perform(get("/customer/rooms/" + room.getId()).with(as(customer))
                        .flashAttr("rebookMessage", "Đặt lại theo đơn #X"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("rebook-notice")));
    }
}

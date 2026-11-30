package com.hotel.service;

import com.hotel.entity.Booking;
import com.hotel.entity.BookingStatus;
import com.hotel.entity.Room;
import com.hotel.entity.RoomType;
import com.hotel.repository.BookingRepository;
import com.hotel.repository.ReviewRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

// Dau trang "Goi y phong": phong khach da dat (sap toi / dang o / da o) - chi khi khach da dang nhap va tung dat
@Service
public class MySuggestionService {

    // Toi da so don hien moi nhom
    static final int MAX_UPCOMING = 3;
    static final int MAX_PAST = 3;

    private final BookingRepository bookingRepository;
    private final ReviewRepository reviewRepository;

    public MySuggestionService(BookingRepository bookingRepository, ReviewRepository reviewRepository) {
        this.bookingRepository = bookingRepository;
        this.reviewRepository = reviewRepository;
    }

    // 1 don cua khach (da doc san moi thu template can, khong cham lazy)
    public record Stay(Long bookingId, String bookingCode, BookingStatus status, Long roomId, String roomNumber,
                       RoomType type, String image, LocalDate checkIn, LocalDate checkOut, int nights, int guests,
                       BigDecimal total, long daysUntil, boolean inHouse, boolean reviewable) {
        // Ty le da o (dang o): de ve thanh tien do
        public int progress() {
            if (!inHouse || nights <= 0) {
                return 0;
            }
            long done = ChronoUnit.DAYS.between(checkIn, LocalDate.now());
            return (int) Math.max(5, Math.min(100, done * 100 / nights));
        }

        // Dem thu may (dang o), tinh tu 1
        public int currentNight() {
            return (int) Math.max(1, Math.min(nights, ChronoUnit.DAYS.between(checkIn, LocalDate.now()) + 1));
        }
    }

    public record Overview(List<Stay> upcoming, List<Stay> past, int totalStays, int totalNights, String favouriteType) {
        public boolean hasStays() {
            return !upcoming.isEmpty() || !past.isEmpty();
        }
    }

    @Transactional(readOnly = true)
    public Overview overview(Long customerId) {
        LocalDate today = LocalDate.now();
        List<Booking> mine = customerId == null ? List.of()
                : bookingRepository.findByCustomerIdOrderByCreatedAtDesc(customerId).stream()
                .filter(b -> b.getStatus() != BookingStatus.CANCELLED && b.getRoom() != null).toList();

        List<Stay> upcoming = mine.stream()
                .filter(b -> b.getStatus() != BookingStatus.CHECKED_OUT && !b.getCheckOutDate().isBefore(today))
                .sorted(Comparator.comparing(Booking::getCheckInDate))
                .limit(MAX_UPCOMING).map(b -> stay(b, today)).toList();
        List<Stay> past = mine.stream()
                .filter(b -> b.getStatus() == BookingStatus.CHECKED_OUT)
                .sorted(Comparator.comparing(Booking::getCheckOutDate).reversed())
                .limit(MAX_PAST).map(b -> stay(b, today)).toList();
        List<Booking> stayed = mine.stream().filter(b -> b.getStatus() == BookingStatus.CHECKED_OUT).toList();
        int nights = stayed.stream().mapToInt(b -> (int) ChronoUnit.DAYS.between(b.getCheckInDate(), b.getCheckOutDate())).sum();

        // Loai phong khach hay chon nhat (tu 2 lan)
        Map<Long, Long> typeCount = new HashMap<>();
        mine.forEach(b -> typeCount.merge(b.getRoom().getRoomType().getId(), 1L, Long::sum));
        String favourite = mine.stream().map(b -> b.getRoom().getRoomType())
                .max(Comparator.comparingLong(t -> typeCount.get(t.getId())))
                .filter(t -> typeCount.get(t.getId()) >= 2).map(RoomType::getLocalizedName).orElse(null);
        return new Overview(upcoming, past, stayed.size(), nights, favourite);
    }

    private Stay stay(Booking b, LocalDate today) {
        Room r = b.getRoom();
        int nights = (int) ChronoUnit.DAYS.between(b.getCheckInDate(), b.getCheckOutDate());
        boolean inHouse = b.getStatus() == BookingStatus.CHECKED_IN;
        return new Stay(b.getId(), b.getCode(), b.getStatus(), r.getId(), r.getRoomNumber(), r.getRoomType(),
                r.getCoverImageUrl(), b.getCheckInDate(), b.getCheckOutDate(), nights,
                b.getNumberOfGuests() == null ? 1 : b.getNumberOfGuests(), b.getTotalAmount(),
                ChronoUnit.DAYS.between(today, b.getCheckInDate()), inHouse, b.getStatus() == BookingStatus.CHECKED_OUT
                && !reviewRepository.existsByBookingId(b.getId()));
    }
}

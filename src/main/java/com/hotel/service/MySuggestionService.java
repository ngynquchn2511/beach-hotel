package com.hotel.service;

import com.hotel.entity.Booking;
import com.hotel.entity.BookingStatus;
import com.hotel.entity.GuestPreference;
import com.hotel.entity.Room;
import com.hotel.entity.RoomStatus;
import com.hotel.entity.RoomType;
import com.hotel.repository.BookingRepository;
import com.hotel.repository.ReviewRepository;
import com.hotel.repository.RoomRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

// Dau trang "Goi y phong": (1) phong khach da dat (sap toi / dang o / da o) - chi khi khach da dang nhap va tung dat;
// (2) goi y theo 3 muc gia: Tiet kiem / Tieu chuan / Cao cap. Moi muc chon 1 loai phong hop nhat (du cho so nguoi,
// hop so thich da luu, danh gia cao), kem cac loai khac cung muc. Khach tung o thi danh dau "Ban da o" / "Nang hang".
@Service
public class MySuggestionService {

    public enum Tier { BUDGET, STANDARD, PREMIUM }

    // Toi da so don hien moi nhom
    static final int MAX_UPCOMING = 3;
    static final int MAX_PAST = 3;
    // "Duoc dat nhieu" tinh trong 90 ngay
    static final int POPULAR_DAYS = 90;

    private final BookingRepository bookingRepository;
    private final RoomRepository roomRepository;
    private final ReviewRepository reviewRepository;
    private final RoomSuggestionService suggestionService;

    public MySuggestionService(BookingRepository bookingRepository, RoomRepository roomRepository,
                               ReviewRepository reviewRepository, RoomSuggestionService suggestionService) {
        this.bookingRepository = bookingRepository;
        this.roomRepository = roomRepository;
        this.reviewRepository = reviewRepository;
        this.suggestionService = suggestionService;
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

    // 1 loai phong goi y
    public record Pick(RoomType type, Long roomId, String image, BigDecimal price, int available, int match,
                       Double rating, long reviews, boolean stayedBefore, boolean upgrade, boolean popular,
                       List<String> amenities) {
    }

    public record TierBlock(Tier tier, Pick top, List<Pick> others, BigDecimal minPrice, BigDecimal maxPrice) {
    }

    public record Overview(List<Stay> upcoming, List<Stay> past, int totalStays, int totalNights,
                           String favouriteType, int guests, boolean personalized, boolean hasPreference,
                           List<TierBlock> tiers) {
        public boolean hasStays() {
            return !upcoming.isEmpty() || !past.isEmpty();
        }

        // Muc duoc lam noi: co thong tin khach -> muc co loai hop nhat; chua co -> muc Tieu chuan (can bang)
        public Tier highlight() {
            if (tiers.isEmpty()) {
                return null;
            }
            // Co so thich da luu thi muc % phu hop moi co nghia
            if (hasPreference) {
                return tiers.stream().max(Comparator.comparingInt((TierBlock t) -> t.top().match())
                        .thenComparing(t -> t.tier() == Tier.STANDARD)).map(TierBlock::tier).orElse(null);
            }
            return tiers.stream().anyMatch(t -> t.tier() == Tier.STANDARD) ? Tier.STANDARD : null;
        }
    }

    @Transactional(readOnly = true)
    public Overview overview(Long customerId, GuestPreference pref) {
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

        // Loai phong khach hay o nhat + loai o gan nhat (de goi y nang hang)
        Map<Long, Long> typeCount = new HashMap<>();
        mine.forEach(b -> typeCount.merge(b.getRoom().getRoomType().getId(), 1L, Long::sum));
        String favourite = mine.stream().map(b -> b.getRoom().getRoomType())
                .max(Comparator.comparingLong(t -> typeCount.get(t.getId())))
                .filter(t -> typeCount.get(t.getId()) >= 2).map(RoomType::getLocalizedName).orElse(null);
        BigDecimal lastPrice = mine.isEmpty() ? null : mine.get(0).getRoom().getPrice();

        // So nguoi: so thich da luu > don gan nhat > 2
        int guests = pref != null && pref.getGuests() != null ? pref.getGuests()
                : !mine.isEmpty() && mine.get(0).getNumberOfGuests() != null ? mine.get(0).getNumberOfGuests() : 2;
        RoomSuggestionService.Answers answers = pref != null
                ? new RoomSuggestionService.Answers(guests, pref.getPurpose(), pref.getMaxBudget(), pref.getPreferredView(),
                pref.getPrioritySet(), null, null)
                : new RoomSuggestionService.Answers(guests, null, null, null, Set.of(), null, null);

        List<TierBlock> tiers = tiers(answers, typeCount.keySet(), lastPrice);
        return new Overview(upcoming, past, stayed.size(), nights, favourite, answers.guests(),
                pref != null || !mine.isEmpty(), pref != null, tiers);
    }

    List<TierBlock> tiers(RoomSuggestionService.Answers a, Set<Long> stayedTypes, BigDecimal lastPrice) {
        List<Room> rooms = roomRepository.findAll().stream().filter(r -> r.getStatus() != RoomStatus.MAINTENANCE).toList();
        Map<Long, List<Room>> byType = new LinkedHashMap<>();
        rooms.forEach(r -> byType.computeIfAbsent(r.getRoomType().getId(), k -> new ArrayList<>()).add(r));
        BigDecimal maxPrice = rooms.stream().map(Room::getPrice).max(Comparator.naturalOrder()).orElse(BigDecimal.ONE);

        // Loai phong duoc dat nhieu nhat 90 ngay qua (it nhat 2 don)
        Map<Long, Long> booked = new HashMap<>();
        bookingRepository.findByCreatedAtBetweenOrderByCreatedAtDesc(LocalDateTime.now().minusDays(POPULAR_DAYS), LocalDateTime.now())
                .stream().filter(b -> b.getStatus() != BookingStatus.CANCELLED && b.getRoom() != null)
                .forEach(b -> booked.merge(b.getRoom().getRoomType().getId(), 1L, Long::sum));
        Long popularType = booked.entrySet().stream().filter(e -> e.getValue() >= 2)
                .max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);

        List<Candidate> all = new ArrayList<>();
        for (List<Room> list : byType.values()) {
            Room cheapest = list.stream().min(Comparator.comparing(Room::getPrice)).orElseThrow();
            RoomType t = cheapest.getRoomType();
            Room withImage = list.stream().filter(r -> r.getCoverImageUrl() != null)
                    .min(Comparator.comparing(Room::getPrice)).orElse(cheapest);
            var s = suggestionService.score(a, t, cheapest, list.size(), maxPrice);
            List<Object[]> st = reviewRepository.statsByRoomType(t.getId());
            Double avg = st.isEmpty() || st.get(0)[0] == null ? null : ((Number) st.get(0)[0]).doubleValue();
            long count = st.isEmpty() || st.get(0)[1] == null ? 0 : ((Number) st.get(0)[1]).longValue();
            boolean stayed = stayedTypes.contains(t.getId());
            Pick p = new Pick(t, cheapest.getId(), withImage.getCoverImageUrl(), cheapest.getPrice(), list.size(), s.match(),
                    avg, count, stayed, false, t.getId().equals(popularType), amenities(t));
            boolean fits = t.getMaxGuests() == null || a.guests() <= t.getMaxGuests();
            all.add(new Candidate(p, fits, s.score() + (avg == null ? 0 : (int) Math.round(avg * 3)) + (p.popular() ? 4 : 0)));
        }
        // Chi lay loai du cho so nguoi; khong loai nao du thi lay tat ca (van hon trang trong)
        List<Candidate> fit = all.stream().filter(Candidate::fits).toList();
        List<Candidate> pool = new ArrayList<>(fit.isEmpty() ? all : fit);
        pool.sort(Comparator.comparing(c -> c.pick().price()));
        if (pool.isEmpty()) {
            return List.of();
        }

        // Chia deu theo gia: it hon 3 loai thi moi loai 1 muc (re nhat = Tiet kiem, dat nhat = Cao cap)
        List<List<Candidate>> bands = new ArrayList<>();
        int n = pool.size();
        if (n == 1) {
            bands.add(pool);
        } else if (n == 2) {
            bands.add(List.of(pool.get(0)));
            bands.add(List.of(pool.get(1)));
        } else {
            int a1 = (int) Math.round(n / 3.0);
            int a2 = (int) Math.round(n * 2 / 3.0);
            bands.add(pool.subList(0, Math.max(1, a1)));
            bands.add(pool.subList(Math.max(1, a1), Math.max(a1 + 1, a2)));
            bands.add(pool.subList(Math.max(a1 + 1, a2), n));
        }
        Tier[] names = n == 2 ? new Tier[]{Tier.BUDGET, Tier.PREMIUM} : n == 1 ? new Tier[]{Tier.STANDARD} : Tier.values();
        List<TierBlock> out = new ArrayList<>();
        for (int i = 0; i < bands.size(); i++) {
            List<Candidate> band = bands.get(i);
            Tier tier = names[i];
            // Tiet kiem: diem bang nhau thi lay re hon; Cao cap: lay dat hon
            Comparator<Candidate> best = Comparator.comparingInt(Candidate::rank).reversed()
                    .thenComparing((Candidate c) -> c.pick().price(),
                            tier == Tier.PREMIUM ? Comparator.<BigDecimal>reverseOrder() : Comparator.<BigDecimal>naturalOrder());
            List<Candidate> sorted = band.stream().sorted(best).toList();
            BigDecimal min = band.stream().map(c -> c.pick().price()).min(Comparator.naturalOrder()).orElseThrow();
            BigDecimal max = band.stream().map(c -> c.pick().price()).max(Comparator.naturalOrder()).orElseThrow();
            out.add(new TierBlock(tier, sorted.get(0).pick(), sorted.stream().skip(1).limit(3).map(Candidate::pick).toList(), min, max));
        }
        markUpgrade(out, lastPrice);
        return out;
    }

    // "Nang hang": chi loai dung dau muc ngay tren muc cua phong o gan nhat (khach o Tiet kiem -> goi y Tieu chuan...)
    static void markUpgrade(List<TierBlock> tiers, BigDecimal lastPrice) {
        if (lastPrice == null) {
            return;
        }
        int at = -1;
        for (int i = 0; i < tiers.size(); i++) {
            if (lastPrice.compareTo(tiers.get(i).minPrice()) >= 0) {
                at = i;
            }
        }
        int next = at + 1;
        if (next >= tiers.size()) {
            return;
        }
        TierBlock b = tiers.get(next);
        Pick p = b.top();
        if (p.stayedBefore() || p.price().compareTo(lastPrice) <= 0) {
            return;
        }
        tiers.set(next, new TierBlock(b.tier(), new Pick(p.type(), p.roomId(), p.image(), p.price(), p.available(), p.match(),
                p.rating(), p.reviews(), false, true, p.popular(), p.amenities()), b.others(), b.minPrice(), b.maxPrice()));
    }

    private record Candidate(Pick pick, boolean fits, int rank) {
    }

    // 4 tien nghi dau (tach dau phay) cho the goi y
    static List<String> amenities(RoomType t) {
        String s = t.getLocalizedAmenities();
        if (s == null || s.isBlank()) {
            return List.of();
        }
        return Arrays.stream(s.split("[,;\\n]")).map(String::trim).filter(x -> !x.isEmpty()).limit(4).toList();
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

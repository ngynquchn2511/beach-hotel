package com.hotel.repository;

import com.hotel.entity.Booking;
import com.hotel.entity.BookingStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    List<Booking> findByCustomerIdOrderByCreatedAtDesc(Long customerId);

    // Ma don (MMdd + so thu tu) co the lap lai sau 1 nam - lay don moi nhat
    java.util.Optional<Booking> findFirstByBookingCodeOrderByIdDesc(String bookingCode);

    // Cac don da tru tien bang 1 the qua tang
    List<Booking> findByGiftVoucherCodeIgnoreCaseOrderByCreatedAtDesc(String giftVoucherCode);

    List<Booking> findByStatusOrderByCreatedAtDesc(BookingStatus status);

    // Don da nhan coc trong khoang thoi gian - cong vao thong ke tien thu (coc luon nhan bang chuyen khoan)
    List<Booking> findByDepositPaidAtBetween(java.time.LocalDateTime from, java.time.LocalDateTime to);

    List<Booking> findAllByOrderByCreatedAtDesc();

    long countByNewBookingTrue();

    long countByCustomerIdAndNoShowTrue(Long customerId);

    // Luot dung 1 ma: don le (khong thuoc doan) + so doan (moi doan tinh 1 luot), bo don da huy
    @Query("select count(b) from Booking b where b.discountCode.id = :codeId and b.group is null "
            + "and b.status <> com.hotel.entity.BookingStatus.CANCELLED")
    long countSingleUses(@Param("codeId") Long codeId);

    @Query("select count(distinct b.group.id) from Booking b where b.discountCode.id = :codeId and b.group is not null "
            + "and b.status <> com.hotel.entity.BookingStatus.CANCELLED")
    long countGroupUses(@Param("codeId") Long codeId);

    @Query("select b from Booking b join fetch b.room left join fetch b.customer where b.discountCode.id = :codeId order by b.createdAt desc")
    List<Booking> findByDiscountCodeIdForStats(@Param("codeId") Long codeId);

    List<Booking> findByCancelledAtBetween(java.time.LocalDateTime from, java.time.LocalDateTime to);

    // So lan luu tru hoan tat cua khach (khach than thiet)
    long countByCustomerIdAndStatus(Long customerId, BookingStatus status);

    // [ma khach, trang thai, so don] - thong ke danh sach khach hang va hang khach tu dong
    @Query("select b.customer.id, b.status, count(b) from Booking b where b.customer is not null group by b.customer.id, b.status")
    List<Object[]> countByCustomerAndStatus();

    // [ma khach, ngay tra phong gan nhat] cua cac lan luu tru da hoan tat
    @Query("select b.customer.id, max(b.checkOutDate) from Booking b where b.customer is not null "
            + "and b.status = com.hotel.entity.BookingStatus.CHECKED_OUT group by b.customer.id")
    List<Object[]> lastStayByCustomer();

    // Don da huy, duoc hoan coc (> 0) nhung nhan vien chua chuyen tra
    @Query("SELECT COUNT(b) FROM Booking b WHERE b.status = :status AND b.refundAmount > 0 AND b.refundedAt IS NULL")
    long countPendingRefunds(@Param("status") BookingStatus status);

    List<Booking> findByStatusAndCancelledAtBetween(BookingStatus status, java.time.LocalDateTime from, java.time.LocalDateTime to);

    // Ung vien gui email nhac lich: don da xac nhan, chua nhac, nhan phong trong khoang ngay
    List<Booking> findByStatusAndReminderSentAtIsNullAndCheckInDateBetween(BookingStatus status, LocalDate from, LocalDate to);

    // Ung vien gui email moi danh gia: don da tra phong, chua moi, ngay tra phong trong khoang ngay
    List<Booking> findByStatusAndReviewInviteSentAtIsNullAndCheckOutDateBetween(BookingStatus status, LocalDate from, LocalDate to);

    // Tien coc da chuyen tra lai khach trong khoang thoi gian - tru khoi thong ke tien thu
    List<Booking> findByRefundedAtBetween(java.time.LocalDateTime from, java.time.LocalDateTime to);

    List<Booking> findByRoomIdAndStatusIn(Long roomId, List<BookingStatus> statuses);

    // Moi khach chi duoc dung 1 ma giam gia 1 lan - don da huy (CANCELLED) thi khong tinh, khach dung lai duoc
    boolean existsByCustomerIdAndDiscountCodeIdAndStatusNot(Long customerId, Long discountCodeId, BookingStatus status);

    // Lich phong (timeline): moi don chua huy co luu tru giao voi khoang [from, to) - fetch san phong + khach de tranh N+1
    @Query("""
            SELECT b FROM Booking b JOIN FETCH b.room JOIN FETCH b.customer
            WHERE b.status <> com.hotel.entity.BookingStatus.CANCELLED
            AND b.checkInDate < :to
            AND b.checkOutDate > :from
            ORDER BY b.checkInDate
            """)
    List<Booking> findForCalendar(@Param("from") LocalDate from, @Param("to") LocalDate to);

    // BR-01: kiem tra phong da co booking trung khoang ngay chua (dung khi tao booking moi)
    // Cong thuc trung lich: existing.checkIn < newCheckOut AND existing.checkOut > newCheckIn
    @Query("""
            SELECT COUNT(b) > 0 FROM Booking b
            WHERE b.room.id = :roomId
            AND b.status IN (
                com.hotel.entity.BookingStatus.PENDING,
                com.hotel.entity.BookingStatus.CONFIRMED,
                com.hotel.entity.BookingStatus.CHECKED_IN
            )
            AND b.checkInDate < :checkOutDate
            AND b.checkOutDate > :checkInDate
            """)
    boolean existsOverlappingBooking(
            @Param("roomId") Long roomId,
            @Param("checkInDate") LocalDate checkInDate,
            @Param("checkOutDate") LocalDate checkOutDate
    );

    long countByTimeRequestStatus(com.hotel.entity.StayTimeRequestStatus status);

    List<Booking> findByTimeRequestStatusOrderByTimeRequestedAtAsc(com.hotel.entity.StayTimeRequestStatus status);

    @Query("select b from Booking b join fetch b.room r join fetch r.roomType where b.group.id = :groupId order by r.roomNumber")
    List<Booking> findByGroupId(@Param("groupId") Long groupId);

    // Don cho coc sap het han ma chua nhac
    @Query("select b from Booking b join fetch b.room r join fetch r.roomType where b.status = com.hotel.entity.BookingStatus.PENDING "
            + "and b.depositAmount > 0 and b.depositPaidAt is null and b.depositReminderSentAt is null "
            + "and b.depositDeadline > :now and b.depositDeadline <= :until")
    List<Booking> findDepositDueSoon(@Param("now") java.time.LocalDateTime now, @Param("until") java.time.LocalDateTime until);

    // Danh sach goi nhac khach: don sap den (cho xac nhan / da xac nhan) trong khoang ngay
    @Query("select b from Booking b join fetch b.room r join fetch r.roomType left join fetch b.customer "
            + "where b.status in (com.hotel.entity.BookingStatus.PENDING, com.hotel.entity.BookingStatus.CONFIRMED) "
            + "and b.checkInDate between :from and :to order by b.checkInDate, b.id")
    List<Booking> findArrivalsToCall(@Param("from") LocalDate from, @Param("to") LocalDate to);

    // Danh sach goi nhac khach: don chua chuyen coc, han coc trong khoang (now, until]
    @Query("select b from Booking b join fetch b.room r join fetch r.roomType left join fetch b.customer "
            + "where b.status = com.hotel.entity.BookingStatus.PENDING and b.depositAmount > 0 and b.depositPaidAt is null "
            + "and b.depositDeadline > :now and b.depositDeadline <= :until order by b.depositDeadline, b.id")
    List<Booking> findDepositsToCall(@Param("now") java.time.LocalDateTime now, @Param("until") java.time.LocalDateTime until);

    // Don can xuat hoa don cong ty: chua xuat len dau
    @Query("select b from Booking b join fetch b.room where b.invoiceTaxCode is not null "
            + "order by case when b.eInvoiceIssuedAt is null then 0 else 1 end, b.checkOutDate desc")
    List<Booking> findCompanyInvoices();

    // Ngay nhan phong som nhat (de biet co du lieu tu nam nao - so sanh lai lo nhieu nam)
    @Query("select min(b.checkInDate) from Booking b")
    LocalDate findFirstCheckIn();

    // Bao cao theo ky: don co dem nam trong [from, to) hoac bi huy trong ky (nap san phong + hang phong, tranh N+1)
    @Query("select b from Booking b join fetch b.room r join fetch r.roomType "
            + "where (b.checkInDate < :to and b.checkOutDate > :from) or (b.cancelledAt >= :fromTime and b.cancelledAt < :toTime)")
    List<Booking> findForPeriod(@Param("from") LocalDate from, @Param("to") LocalDate to,
                                @Param("fromTime") java.time.LocalDateTime fromTime, @Param("toTime") java.time.LocalDateTime toTime);

    List<Booking> findByCreatedAtBetweenOrderByCreatedAtDesc(java.time.LocalDateTime from, java.time.LocalDateTime to);

    boolean existsByRoomId(Long roomId);

    // Danh sach khach coc theo ngay: da coc trong khoang gio / nhan phong trong khoang ngay (co yeu cau coc) / cho coc het han trong khoang gio
    @Query("select b from Booking b join fetch b.room r join fetch r.roomType left join fetch b.customer "
            + "where b.depositPaidAt >= :from and b.depositPaidAt < :to order by b.depositPaidAt")
    List<Booking> findDepositsPaidBetween(@org.springframework.data.repository.query.Param("from") java.time.LocalDateTime from,
                                          @org.springframework.data.repository.query.Param("to") java.time.LocalDateTime to);

    @Query("select b from Booking b join fetch b.room r join fetch r.roomType left join fetch b.customer "
            + "where b.checkInDate = :day and b.depositAmount > 0 and b.status <> com.hotel.entity.BookingStatus.CANCELLED order by r.roomNumber")
    List<Booking> findArrivalsWithDeposit(@org.springframework.data.repository.query.Param("day") java.time.LocalDate day);

    @Query("select b from Booking b join fetch b.room r join fetch r.roomType left join fetch b.customer "
            + "where b.status = com.hotel.entity.BookingStatus.PENDING and b.depositAmount > 0 and b.depositPaidAt is null "
            + "and b.depositDeadline >= :from and b.depositDeadline < :to order by b.depositDeadline")
    List<Booking> findDepositsDueBetween(@org.springframework.data.repository.query.Param("from") java.time.LocalDateTime from,
                                         @org.springframework.data.repository.query.Param("to") java.time.LocalDateTime to);
}

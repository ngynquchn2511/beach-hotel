package com.hotel.repository;

import com.hotel.entity.HousekeepingLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface HousekeepingLogRepository extends JpaRepository<HousekeepingLog, Long> {

    @Query("select l from HousekeepingLog l join fetch l.room left join fetch l.cleaner "
            + "where l.finishedAt >= :from and l.finishedAt < :to order by l.finishedAt desc")
    List<HousekeepingLog> findBetween(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    // Lich su don: loc theo nguoi don / so phong (null = tat ca), moi nhat truoc
    @Query("select l from HousekeepingLog l join fetch l.room r left join fetch r.roomType left join fetch l.cleaner c "
            + "where l.finishedAt >= :from and l.finishedAt < :to "
            + "and (:cleanerId is null or c.id = :cleanerId) and (:room is null or r.roomNumber = :room) order by l.finishedAt desc")
    List<HousekeepingLog> history(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to,
                                  @Param("cleanerId") Long cleanerId, @Param("room") String room);

    java.util.Optional<HousekeepingLog> findTopByRoomIdOrderByIdDesc(Long roomId);
}

package com.hotel.repository;

import com.hotel.entity.RoomPhotoCheck;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface RoomPhotoCheckRepository extends JpaRepository<RoomPhotoCheck, Long> {

    Optional<RoomPhotoCheck> findTopByRoomIdOrderByCreatedAtDesc(Long roomId);

    List<RoomPhotoCheck> findByRoomIdInAndCreatedAtGreaterThanEqualOrderByCreatedAtDesc(Collection<Long> roomIds, LocalDateTime from);

    long countByCreatedAtGreaterThanEqualAndVerdictNot(LocalDateTime from, RoomPhotoCheck.Verdict verdict);

    List<RoomPhotoCheck> findByCreatedAtGreaterThanEqualAndDecisionIsNotNull(LocalDateTime from);

    // Thong ke do chinh xac AI: moi luot trong khoang, kem phong + loai phong (moi nhat truoc)
    @org.springframework.data.jpa.repository.Query("select c from RoomPhotoCheck c join fetch c.room r left join fetch r.roomType "
            + "where c.createdAt >= :from and c.createdAt < :to order by c.createdAt desc")
    List<RoomPhotoCheck> findInRange(@org.springframework.data.repository.query.Param("from") LocalDateTime from,
                                     @org.springframework.data.repository.query.Param("to") LocalDateTime to);

    List<RoomPhotoCheck> findByHousekeepingLogIdIn(Collection<Long> logIds);

    // Luot anh cua phong chua gan vao luot don nao (moi nhat truoc)
    List<RoomPhotoCheck> findByRoomIdAndHousekeepingLogIdIsNullAndCreatedAtGreaterThanEqualOrderByCreatedAtDesc(Long roomId, LocalDateTime from);
}

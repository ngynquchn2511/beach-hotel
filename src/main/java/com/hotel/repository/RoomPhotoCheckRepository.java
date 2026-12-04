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

    List<RoomPhotoCheck> findByHousekeepingLogIdIn(Collection<Long> logIds);

    // Luot anh cua phong chua gan vao luot don nao (moi nhat truoc)
    List<RoomPhotoCheck> findByRoomIdAndHousekeepingLogIdIsNullAndCreatedAtGreaterThanEqualOrderByCreatedAtDesc(Long roomId, LocalDateTime from);
}

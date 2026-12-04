package com.hotel.repository;

import com.hotel.entity.AiModerationLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface AiModerationLogRepository extends JpaRepository<AiModerationLog, Long> {

    long countByCreatedAtGreaterThanEqual(LocalDateTime from);

    @Query("select coalesce(sum(l.costMicro), 0) from AiModerationLog l where l.createdAt >= :from")
    long sumCostSince(@Param("from") LocalDateTime from);

    @Query("select l.decision, count(l) from AiModerationLog l where l.createdAt >= :from and l.status = com.hotel.entity.AiModerationLog.Status.AI group by l.decision")
    List<Object[]> countDecisionsSince(@Param("from") LocalDateTime from);

    List<AiModerationLog> findTop50ByOrderByCreatedAtDesc();

    // Noi dung AI chan / giu co chi ra tu vi pham - de goi y them vao tu cam
    List<AiModerationLog> findTop200ByTermsIsNotNullAndDecisionInOrderByCreatedAtDesc(List<String> decisions);

    boolean existsByContentAndStatus(String content, AiModerationLog.Status status);
}

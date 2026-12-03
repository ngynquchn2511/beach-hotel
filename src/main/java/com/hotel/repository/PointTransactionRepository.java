package com.hotel.repository;

import com.hotel.entity.PointTransaction;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface PointTransactionRepository extends JpaRepository<PointTransaction, Long> {

    // Moi nhat len dau, nap san don (neu co) de hien "Don #..."
    @Query("select t from PointTransaction t left join fetch t.booking where t.user.id = :userId order by t.createdAt desc, t.id desc")
    List<PointTransaction> findRecent(@Param("userId") Long userId, Pageable pageable);

    // Lan cuoi khach tich / dung diem (khong tinh het han, thu hoi do quan tri) - moc tinh han diem
    @Query("select max(t.createdAt) from PointTransaction t where t.user.id = :userId and t.type not in :ignored")
    java.time.LocalDateTime lastActivity(@Param("userId") Long userId, @Param("ignored") java.util.Collection<PointTransaction.Type> ignored);

    // Moc hoat dong diem cua moi khach con diem: [userId, lan cuoi tich / dung diem (null = chua co giao dich)]
    @Query("select u.id, u.createdAt, (select max(t.createdAt) from PointTransaction t where t.user = u and t.type not in :ignored)"
            + " from User u where u.loyaltyPoints > 0")
    List<Object[]> activityOfHolders(@Param("ignored") java.util.Collection<PointTransaction.Type> ignored);
}

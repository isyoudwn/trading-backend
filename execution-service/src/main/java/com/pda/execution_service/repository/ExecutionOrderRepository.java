package com.pda.execution_service.repository;

import com.pda.execution_service.domain.ExecutionOrder;
import com.pda.execution_service.domain.ExecutionOrderStatus;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface ExecutionOrderRepository extends JpaRepository<ExecutionOrder, Long> {

    boolean existsByEventId(String eventId);

    boolean existsByOrderId(Long orderId);

    @Query("SELECT o.id FROM ExecutionOrder o WHERE o.status = :status AND o.nextCheckAt <= :now ORDER BY o.nextCheckAt")
    List<Long> findDueIds(@Param("status") ExecutionOrderStatus status, @Param("now") LocalDateTime now, Pageable pageable);

    @Transactional
    @Modifying
    @Query("UPDATE ExecutionOrder o SET o.status = com.pda.execution_service.domain.ExecutionOrderStatus.EXPIRED"
            + " WHERE o.status = com.pda.execution_service.domain.ExecutionOrderStatus.WAITING AND o.acceptedAt < :startOfToday")
    int expireAcceptedBefore(@Param("startOfToday") LocalDateTime startOfToday);
}

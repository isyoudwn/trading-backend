package com.pda.execution_service.repository;

import com.pda.execution_service.domain.ExecutionOrder;
import com.pda.execution_service.domain.ExecutionOrderStatus;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ExecutionOrderRepository extends JpaRepository<ExecutionOrder, Long> {

    boolean existsByEventId(String eventId);

    boolean existsByOrderId(Long orderId);

    /** 체결 대기 주문이 있는 회원. 이 회원들만 체결통보를 구독한다. */
    @Query("SELECT DISTINCT o.memberId FROM ExecutionOrder o WHERE o.status = :status")
    List<Long> findMemberIdsByStatus(@Param("status") ExecutionOrderStatus status);

    @Query("SELECT o.id FROM ExecutionOrder o WHERE o.memberId = :memberId AND o.status = :status")
    List<Long> findIdsByMemberIdAndStatus(@Param("memberId") Long memberId, @Param("status") ExecutionOrderStatus status);

    @Query("SELECT o.id FROM ExecutionOrder o WHERE o.status = :status AND o.nextCheckAt <= :now ORDER BY o.nextCheckAt")
    List<Long> findDueIds(@Param("status") ExecutionOrderStatus status, @Param("now") LocalDateTime now, Pageable pageable);

    @Query("SELECT o.id FROM ExecutionOrder o WHERE o.status = :status AND o.acceptedAt < :before ORDER BY o.id")
    List<Long> findIdsAcceptedBefore(@Param("status") ExecutionOrderStatus status, @Param("before") LocalDateTime before);
}

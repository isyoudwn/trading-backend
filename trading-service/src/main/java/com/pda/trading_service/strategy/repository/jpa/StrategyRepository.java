package com.pda.trading_service.strategy.repository.jpa;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.pda.common_service.user.domain.Member;
import com.pda.trading_service.strategy.domain.Strategy;
import com.pda.trading_service.strategy.domain.StrategyExistedStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StrategyRepository extends JpaRepository<Strategy, Long> {
    List<Strategy> findAllByMember(Member member);

    /** 주문 접수용: 전략 주인(회원)과 종목을 함께 읽는다. */
    @Query("SELECT s FROM Strategy s JOIN FETCH s.member JOIN FETCH s.stock WHERE s.id = :id")
    Optional<Strategy> findWithMemberAndStockById(@Param("id") Long id);
    List<Strategy> findAllByMemberId(Long memberId);
    List<Strategy> findAllByMemberAndStrategyExistedStatus(Member member, StrategyExistedStatus status);
    Optional<Strategy> findByIdAndStrategyExistedStatus(Long strategyId, StrategyExistedStatus status);
    List<Strategy> findAllByMemberAndStrategyExistedStatusOrderByCreatedAtDesc(Member member,
                                                                               StrategyExistedStatus status);
}

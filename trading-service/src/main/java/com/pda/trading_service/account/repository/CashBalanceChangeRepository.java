package com.pda.trading_service.account.repository;

import com.pda.trading_service.account.domain.AccountPosting;
import com.pda.trading_service.account.domain.CashBalanceChange;
import com.pda.trading_service.account.domain.CashBucket;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CashBalanceChangeRepository extends JpaRepository<CashBalanceChange, Long> {

    Optional<CashBalanceChange> findByPostingAndCashBucket(AccountPosting posting, CashBucket cashBucket);

    List<CashBalanceChange> findAllByPostingIdInOrderByIdAsc(Collection<Long> postingIds);

    /** 대사용: 계좌의 현금 항목별 변화량 합계 */
    @Query("SELECT COALESCE(SUM(c.deltaAmount), 0) FROM CashBalanceChange c"
            + " WHERE c.posting.accountId = :accountId AND c.cashBucket = :bucket")
    BigDecimal sumDelta(@Param("accountId") Long accountId, @Param("bucket") CashBucket bucket);
}

package com.pda.trading_service.account.repository;

import com.pda.trading_service.account.domain.AccountPosting;
import com.pda.trading_service.account.domain.PositionBucket;
import com.pda.trading_service.account.domain.StockPositionChange;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StockPositionChangeRepository extends JpaRepository<StockPositionChange, Long> {

    Optional<StockPositionChange> findByPostingAndStockCodeAndPositionBucket(AccountPosting posting, String stockCode,
                                                                            PositionBucket positionBucket);

    List<StockPositionChange> findAllByPostingIdInOrderByIdAsc(Collection<Long> postingIds);

    /** 대사용: 계좌의 종목 수량 항목별 변화량 합계 */
    @Query("SELECT COALESCE(SUM(c.deltaQuantity), 0) FROM StockPositionChange c"
            + " WHERE c.posting.accountId = :accountId AND c.stockCode = :stockCode AND c.positionBucket = :bucket")
    Long sumDelta(@Param("accountId") Long accountId, @Param("stockCode") String stockCode,
                  @Param("bucket") PositionBucket bucket);
}

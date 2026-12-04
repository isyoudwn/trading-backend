package com.pda.trading_service.account.repository;

import com.pda.trading_service.account.domain.AccountLedger;
import com.pda.trading_service.account.domain.LedgerEntryType;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountLedgerRepository extends JpaRepository<AccountLedger, Long> {

    boolean existsBySourceKey(String sourceKey);

    Optional<AccountLedger> findBySourceKey(String sourceKey);

    boolean existsByOrderIdAndEntryTypeIn(Long orderId, Collection<LedgerEntryType> entryTypes);

    Page<AccountLedger> findAllByAccountIdOrderByIdDesc(Long accountId, Pageable pageable);

    /** 대사용: 원장의 예수금 변화량 합계 */
    @Query("SELECT COALESCE(SUM(l.cashDelta), 0) FROM AccountLedger l WHERE l.accountId = :accountId")
    BigDecimal sumCashDelta(@Param("accountId") Long accountId);

    /** 대사용: 원장의 묶인 금액 변화량 합계 */
    @Query("SELECT COALESCE(SUM(l.reservedCashDelta), 0) FROM AccountLedger l WHERE l.accountId = :accountId")
    BigDecimal sumReservedCashDelta(@Param("accountId") Long accountId);

    /** 대사용: 원장의 종목 수량 변화량 합계 */
    @Query("SELECT COALESCE(SUM(l.quantityDelta), 0) FROM AccountLedger l"
            + " WHERE l.accountId = :accountId AND l.stockCode = :stockCode")
    Long sumQuantityDelta(@Param("accountId") Long accountId, @Param("stockCode") String stockCode);

    /** 대사용: 원장의 종목 묶인 수량 변화량 합계 */
    @Query("SELECT COALESCE(SUM(l.reservedQuantityDelta), 0) FROM AccountLedger l"
            + " WHERE l.accountId = :accountId AND l.stockCode = :stockCode")
    Long sumReservedQuantityDelta(@Param("accountId") Long accountId, @Param("stockCode") String stockCode);
}

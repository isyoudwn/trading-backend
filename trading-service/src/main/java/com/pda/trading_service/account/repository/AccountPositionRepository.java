package com.pda.trading_service.account.repository;

import com.pda.trading_service.account.domain.AccountPosition;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** 보유 종목 행은 항상 계좌 행을 먼저 잠근 뒤에 읽고 바꾼다(계좌 락이 곧 포지션 락). */
public interface AccountPositionRepository extends JpaRepository<AccountPosition, Long> {

    Optional<AccountPosition> findByAccountIdAndStockCode(Long accountId, String stockCode);

    List<AccountPosition> findAllByAccountId(Long accountId);
}

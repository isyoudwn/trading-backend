package com.pda.trading_service.strategy.repository.jpa;

import com.pda.trading_service.strategy.domain.StrategyProfitSummary;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StrategyProfitSummaryRepository extends JpaRepository<StrategyProfitSummary, Long> {
}

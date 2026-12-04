package com.pda.trading_service.strategy.repository.jpa;

import com.pda.trading_service.strategy.domain.Strategy;
import com.pda.trading_service.strategy.domain.StrategyCodeSummary;
import org.springframework.data.jpa.repository.JpaRepository;

public interface    StrategyCodeSummaryRepository extends JpaRepository<StrategyCodeSummary, Long> {
    StrategyCodeSummary findByStrategy(Strategy strategy);
}

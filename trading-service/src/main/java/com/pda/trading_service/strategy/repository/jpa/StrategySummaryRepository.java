package com.pda.trading_service.strategy.repository.jpa;

import com.pda.trading_service.strategy.domain.Strategy;
import com.pda.trading_service.strategy.domain.StrategySummary;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StrategySummaryRepository extends JpaRepository<StrategySummary, Long> {
    StrategySummary findByStrategy(Strategy strategy);
}
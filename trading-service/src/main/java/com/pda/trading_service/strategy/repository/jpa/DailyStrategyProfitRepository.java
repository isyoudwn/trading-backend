package com.pda.trading_service.strategy.repository.jpa;

import com.pda.trading_service.strategy.domain.DailyStrategyProfit;
import com.pda.trading_service.strategy.domain.Strategy;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DailyStrategyProfitRepository extends JpaRepository<DailyStrategyProfit, Long> {
    List<DailyStrategyProfit> findAllByStrategy(Strategy strategy);
}

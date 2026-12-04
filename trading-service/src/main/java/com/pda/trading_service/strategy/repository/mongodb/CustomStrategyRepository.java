package com.pda.trading_service.strategy.repository.mongodb;

import com.pda.trading_service.strategy.domain.mongodb.CustomStrategy;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface CustomStrategyRepository extends MongoRepository<CustomStrategy, String> {
    CustomStrategy findByStrategyId(Long strategyId);
    void deleteByStrategyId(Long strategyId);
}

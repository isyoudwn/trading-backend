package com.pda.trading_service.strategy.domain.dto;

import com.pda.trading_service.strategy.domain.StrategyActivatedStatus;

public record SimpleStrategy(Long id, String strategyName, StrategyActivatedStatus strategyActivatedStatus) {
}

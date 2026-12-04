package com.pda.trading_service.execution.domain.dto;

import com.pda.trading_service.order.domain.TradeSide;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public record TradeExecutionDto(
        Long id,
        TradeSide tradeExecutionType,
        Integer tradeExecutionQuantity,
        BigDecimal tradeExecutionPrice,
        LocalDateTime executionTime
) {
}

package com.pda.common_service.messaging;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 체결 완료 이벤트.
 *
 * @param orderId          stock_order.id
 * @param tradeId          KIS 주문번호
 * @param tradeExecutionId trade_execution.id
 * @param status           FILLED (부분체결은 아직 다루지 않는다)
 */
public record TradeFilledMessage(
        Long orderId,
        String tradeId,
        Long tradeExecutionId,
        Long strategyId,
        String stockCode,
        String tradeSide,
        Integer filledQuantity,
        BigDecimal filledPrice,
        String status,
        LocalDateTime executedAt
) {
}

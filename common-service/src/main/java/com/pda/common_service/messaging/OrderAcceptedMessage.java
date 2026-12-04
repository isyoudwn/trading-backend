package com.pda.common_service.messaging;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * KIS 주문 접수 성공 이벤트. 체결계가 주문계를 되부르지 않고 체결 확인을 할 수 있을 만큼 담는다.
 *
 * @param orderId   stock_order.id
 * @param tradeId   KIS 주문번호
 * @param tradeSide BUY / SELL
 */
public record OrderAcceptedMessage(
        Long orderId,
        String tradeId,
        Long memberId,
        Long strategyId,
        String stockCode,
        String tradeSide,
        Integer orderQuantity,
        BigDecimal orderPrice,
        LocalDateTime acceptedAt
) {
}

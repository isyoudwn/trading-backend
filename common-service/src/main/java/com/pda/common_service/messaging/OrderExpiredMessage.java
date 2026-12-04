package com.pda.common_service.messaging;

import java.time.LocalDateTime;

/**
 * 미체결 만료 이벤트.
 *
 * @param orderId stock_order.id
 * @param tradeId KIS 주문번호
 */
public record OrderExpiredMessage(
        Long orderId,
        String tradeId,
        LocalDateTime expiredAt
) {
}

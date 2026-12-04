package com.pda.trading_service.order.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pda.common_service.messaging.OrderAcceptedMessage;
import com.pda.common_service.messaging.TradingTopics;
import com.pda.common_service.outbox.OutboxAfterCommitPublisher;
import com.pda.trading_service.order.domain.StockOrder;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * KIS 주문 접수 성공을 체결계에 알린다. 주문 상태 변경과 같은 트랜잭션에 아웃박스를 기록하고, 커밋 후 발행한다.
 * (예전에는 메모리 큐 TradeExecutionQueue에 넣었다.)
 */
@Component
@RequiredArgsConstructor
public class OrderAcceptedOutbox {

    static final String EVENT_TYPE_ORDER_ACCEPTED = "ORDER_ACCEPTED";

    private final OrderOutboxEventRepository orderOutboxEventRepository;
    private final OutboxAfterCommitPublisher orderOutboxAfterCommitPublisher;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Transactional(propagation = Propagation.MANDATORY)
    public void append(StockOrder order, Long memberId, String stockCode) {
        LocalDateTime now = LocalDateTime.now(clock);
        OrderAcceptedMessage message = new OrderAcceptedMessage(
                order.getId(),
                order.getTradeId(),
                memberId,
                order.getStrategyId(),
                stockCode,
                order.getTradeSide().name(),
                order.getOrderQuantity(),
                order.getOrderPrice(),
                now);

        OrderOutboxEvent outbox = orderOutboxEventRepository.save(new OrderOutboxEvent(
                EVENT_TYPE_ORDER_ACCEPTED, TradingTopics.ORDER_ACCEPTED, String.valueOf(order.getId()), toJson(message), now));
        orderOutboxAfterCommitPublisher.publishAfterCommit(outbox.toMessage());
    }

    private String toJson(OrderAcceptedMessage message) {
        try {
            return objectMapper.writeValueAsString(message);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("ORDER_ACCEPTED 직렬화 실패", e);
        }
    }
}

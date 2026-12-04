package com.pda.execution_service.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pda.common_service.messaging.OrderExpiredMessage;
import com.pda.common_service.messaging.TradeFilledMessage;
import com.pda.common_service.messaging.TradingTopics;
import com.pda.common_service.outbox.OutboxAfterCommitPublisher;
import com.pda.execution_service.domain.ExecutionOrder;
import com.pda.execution_service.domain.ExecutionOrderStatus;
import com.pda.execution_service.domain.ExecutionOutboxEvent;
import com.pda.execution_service.domain.TradeExecution;
import com.pda.execution_service.kis.KisDailyExecutionClient.KisFill;
import com.pda.execution_service.repository.ExecutionOrderRepository;
import com.pda.execution_service.repository.ExecutionOutboxEventRepository;
import com.pda.execution_service.repository.TradeExecutionRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 체결 확인 결과를 한 트랜잭션으로 반영한다: 체결 내역 저장 + 주문 상태 변경 + TRADE_FILLED 아웃박스 기록.
 * 커밋 후 바로 발행하고, 실패하면 아웃박스 릴레이가 다시 보낸다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExecutionRecorder {

    static final String EVENT_TYPE_TRADE_FILLED = "TRADE_FILLED";
    static final String EVENT_TYPE_ORDER_EXPIRED = "ORDER_EXPIRED";

    private final ExecutionOrderRepository executionOrderRepository;
    private final TradeExecutionRepository tradeExecutionRepository;
    private final ExecutionOutboxEventRepository outboxEventRepository;
    private final OutboxAfterCommitPublisher executionOutboxAfterCommitPublisher;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Transactional
    public void recordFill(Long executionOrderId, KisFill fill) {
        ExecutionOrder order = executionOrderRepository.findById(executionOrderId).orElseThrow();
        if (order.getStatus() != ExecutionOrderStatus.WAITING) {
            return;
        }
        if (tradeExecutionRepository.existsByStockOrderId(order.getOrderId())) {
            // 예전 경로(분리 전 trading-service)가 이미 저장한 체결. 이벤트를 새로 만들지 않는다.
            log.warn("[체결계] 주문({})의 체결 내역이 이미 있음 → 상태만 FILLED", order.getTradeId());
            order.markFilled();
            return;
        }

        LocalDateTime now = LocalDateTime.now(clock);
        TradeExecution execution = tradeExecutionRepository.save(
                TradeExecution.filled(order, fill.filledQuantity(), fill.avgPrice(), now));
        order.markFilled();

        TradeFilledMessage message = new TradeFilledMessage(
                order.getOrderId(),
                order.getTradeId(),
                execution.getId(),
                order.getStrategyId(),
                order.getStockCode(),
                order.getTradeSide().name(),
                execution.getQuantity(),
                execution.getPrice(),
                execution.getStatus().name(),
                execution.getExecutionTime());

        ExecutionOutboxEvent outbox = outboxEventRepository.save(new ExecutionOutboxEvent(
                EVENT_TYPE_TRADE_FILLED, TradingTopics.TRADE_FILLED, String.valueOf(order.getOrderId()), toJson(message), now));
        executionOutboxAfterCommitPublisher.publishAfterCommit(outbox.toMessage());

        log.info("[체결계] 체결 저장. orderId={}, tradeId={}, qty={}, price={}",
                order.getOrderId(), order.getTradeId(), execution.getQuantity(), execution.getPrice());
    }

    /** 접수일이 지나도록 체결되지 않았다. 확인을 멈추고 주문계가 묶음을 풀 수 있게 ORDER_EXPIRED를 기록한다. */
    @Transactional
    public void recordExpired(Long executionOrderId) {
        ExecutionOrder order = executionOrderRepository.findById(executionOrderId).orElseThrow();
        if (order.getStatus() != ExecutionOrderStatus.WAITING) {
            return;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        order.markExpired();
        OrderExpiredMessage message = new OrderExpiredMessage(order.getOrderId(), order.getTradeId(), now);
        ExecutionOutboxEvent outbox = outboxEventRepository.save(new ExecutionOutboxEvent(
                EVENT_TYPE_ORDER_EXPIRED, TradingTopics.ORDER_EXPIRED, String.valueOf(order.getOrderId()),
                toJson(message), now));
        executionOutboxAfterCommitPublisher.publishAfterCommit(outbox.toMessage());
        log.info("[체결계] 미체결 만료. orderId={}, tradeId={}", order.getOrderId(), order.getTradeId());
    }

    @Transactional
    public void recordNotFilled(Long executionOrderId) {
        executionOrderRepository.findById(executionOrderId)
                .filter(order -> order.getStatus() == ExecutionOrderStatus.WAITING)
                .ifPresent(order -> order.scheduleNextCheck(LocalDateTime.now(clock)));
    }

    private String toJson(Object message) {
        try {
            return objectMapper.writeValueAsString(message);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("이벤트 직렬화 실패: " + message.getClass().getSimpleName(), e);
        }
    }
}

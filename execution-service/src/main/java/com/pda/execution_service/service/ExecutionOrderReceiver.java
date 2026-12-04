package com.pda.execution_service.service;

import com.pda.common_service.messaging.OrderAcceptedMessage;
import com.pda.execution_service.domain.ExecutionOrder;
import com.pda.execution_service.repository.ExecutionOrderRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class ExecutionOrderReceiver {

    private final ExecutionOrderRepository executionOrderRepository;
    private final Clock clock;

    /** 주문 접수 이벤트를 체결 확인 대기열에 넣는다. 이미 받은 이벤트·주문이면 무시한다. */
    @Transactional
    public boolean receive(String eventId, OrderAcceptedMessage message) {
        if (executionOrderRepository.existsByEventId(eventId) || executionOrderRepository.existsByOrderId(message.orderId())) {
            log.info("[체결계] 이미 받은 주문 접수 이벤트 → 무시. eventId={}, orderId={}", eventId, message.orderId());
            return false;
        }
        executionOrderRepository.save(ExecutionOrder.receive(eventId, message, LocalDateTime.now(clock)));
        log.info("[체결계] 주문 접수 수신. orderId={}, tradeId={}", message.orderId(), message.tradeId());
        return true;
    }
}

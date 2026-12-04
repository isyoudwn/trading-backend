package com.pda.trading_service.order.messaging;

import com.pda.common_service.messaging.TradeFilledMessage;
import com.pda.trading_service.account.service.AccountService;
import com.pda.trading_service.order.domain.OrderStatus;
import com.pda.trading_service.order.domain.StockOrder;
import com.pda.trading_service.order.repository.StockOrderRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * TRADE_FILLED 반영. 인박스 기록과 주문 상태 변경을 한 트랜잭션으로 한다.
 * 같은 트랜잭션에서 자체 계좌계에 체결을 반영한다(묶음 해제, 예수금·보유 수량 변경, 원장 기록).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TradeFilledHandler {

    static final String EVENT_TYPE_TRADE_FILLED = "TRADE_FILLED";

    private final OrderInboxEventRepository orderInboxEventRepository;
    private final StockOrderRepository stockOrderRepository;
    private final AccountService accountService;
    private final Clock clock;

    @Transactional
    public boolean handle(String eventId, TradeFilledMessage message) {
        if (orderInboxEventRepository.existsById(eventId)) {
            log.info("[주문계] 이미 반영한 체결 이벤트 → 무시. eventId={}, orderId={}", eventId, message.orderId());
            return false;
        }
        // 동시에 같은 이벤트가 들어오면 기본키 충돌로 한쪽이 롤백되고, 재시도 때 위에서 걸러진다.
        orderInboxEventRepository.save(new OrderInboxEvent(eventId, EVENT_TYPE_TRADE_FILLED, message.orderId(),
                LocalDateTime.now(clock)));

        StockOrder order = stockOrderRepository.findById(message.orderId())
                .orElseThrow(() -> new IllegalStateException("체결 이벤트의 주문이 없음. orderId=" + message.orderId()));
        if (order.getOrderStatus() != OrderStatus.FILLED) {
            order.updateStatus(OrderStatus.FILLED);
        }
        accountService.applyFill(eventId, message);
        log.info("[주문계] 체결 반영. orderId={}, tradeId={}, qty={}, price={}",
                message.orderId(), message.tradeId(), message.filledQuantity(), message.filledPrice());
        return true;
    }
}

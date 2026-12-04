package com.pda.trading_service.order.messaging;

import com.pda.common_service.messaging.OrderExpiredMessage;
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

/** ORDER_EXPIRED 반영: 주문을 EXPIRED로 바꾸고 묶은 돈·주식을 푼다. 인박스로 한 번만 반영한다. */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderExpiredHandler {

    static final String EVENT_TYPE_ORDER_EXPIRED = "ORDER_EXPIRED";

    private final OrderInboxEventRepository orderInboxEventRepository;
    private final StockOrderRepository stockOrderRepository;
    private final AccountService accountService;
    private final Clock clock;

    @Transactional
    public boolean handle(String eventId, OrderExpiredMessage message) {
        if (orderInboxEventRepository.existsById(eventId)) {
            return false;
        }
        orderInboxEventRepository.save(new OrderInboxEvent(eventId, EVENT_TYPE_ORDER_EXPIRED, message.orderId(),
                LocalDateTime.now(clock)));

        StockOrder order = stockOrderRepository.findById(message.orderId())
                .orElseThrow(() -> new IllegalStateException("만료 이벤트의 주문이 없음. orderId=" + message.orderId()));
        if (order.getOrderStatus() == OrderStatus.FILLED) {
            log.warn("[주문계] 이미 체결된 주문에 만료 이벤트 → 무시. orderId={}", message.orderId());
            return false;
        }
        order.updateStatus(OrderStatus.EXPIRED);
        accountService.releaseForOrder(message.orderId(), "미체결 만료");
        log.info("[주문계] 미체결 만료 반영. orderId={}, tradeId={}", message.orderId(), message.tradeId());
        return true;
    }
}

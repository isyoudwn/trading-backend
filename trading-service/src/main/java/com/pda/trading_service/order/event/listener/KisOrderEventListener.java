package com.pda.trading_service.order.event.listener;

import com.pda.common_service.exception.ResourceNotFound;
import com.pda.common_service.repository.KisTokenReader;
import com.pda.common_service.response.ResponseMessage;
import com.pda.trading_service.order.domain.OrderStatus;
import com.pda.trading_service.order.domain.StockOrder;
import com.pda.trading_service.order.event.OrderCreatedEvent;
import com.pda.trading_service.account.service.AccountService;
import com.pda.trading_service.order.outbox.OrderAcceptedOutbox;
import com.pda.trading_service.order.repository.StockOrderRepository;
import com.pda.trading_service.order.service.dto.OrderEventDto;
import com.pda.trading_service.order.service.kis.KisOrderService;
import com.pda.trading_service.order.service.kis.dto.KisOrderResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
@Slf4j
public class KisOrderEventListener {

    private final KisOrderService kisOrderService;
    private final StockOrderRepository stockOrderRepository;
    private final OrderAcceptedOutbox orderAcceptedOutbox;
    private final AccountService accountService;

    /**
     * 주문과 계좌 묶음이 커밋된 뒤 KIS로 주문한다. 계좌 락을 잡은 채 KIS를 기다리지 않기 위해서다.
     * KIS가 거부하거나 예외가 나면 주문을 FAIL로 바꾸고 묶은 돈·주식을 푼다.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void handleOrderCreatedEvent(OrderCreatedEvent event) {
        OrderEventDto dto = event.getOrderDto();
        StockOrder order = stockOrderRepository.findById(dto.orderId())
                .orElseThrow(() -> new ResourceNotFound(ResponseMessage.ORDER_NOT_FOUND));

        try {
            KisOrderResponse response = switch (dto.tradeSide()) {
                case BUY -> kisOrderService.orderBuy(dto);
                case SELL -> kisOrderService.orderSell(dto);
            };

            if (response != null && response.isSuccess()) {
                KisOrderResponse.Output output = response.getOutput();
                String orderNumber = output.getOrderNumber();

                log.info("[모의투자 주문 성공] 주문번호: {}, 시간: {}", orderNumber, output.getOrderTime());

                order.updateStatus(OrderStatus.CREATED);
                order.updateTradeId(orderNumber);
                stockOrderRepository.save(order);
                // 체결계에 접수 사실을 알린다 (같은 트랜잭션에 아웃박스 기록, 커밋 후 발행)
                orderAcceptedOutbox.append(order, dto.memberId(), dto.stockCode());
                return;
            }

            log.warn("[모의투자 주문 거부] orderId={}, code={}, message={}", order.getId(),
                    response == null ? null : response.getMessageCode(), response == null ? null : response.getMessage());
            fail(order, "KIS 주문 거부");

        } catch (Exception e) {
            log.error("[모의투자 주문 중 예외 발생] {}", e.getMessage(), e);
            fail(order, "KIS 주문 예외");
        }
    }

    private void fail(StockOrder order, String reason) {
        order.updateStatus(OrderStatus.FAIL);
        stockOrderRepository.save(order);
        accountService.releaseForOrder(order.getId(), reason);
    }
}

package com.pda.trading_service.order.service;

import com.pda.common_service.exception.OrderException;
import com.pda.common_service.exception.StrategyException;
import com.pda.common_service.response.ResponseMessage;
import com.pda.common_service.user.domain.Member;
import com.pda.trading_service.account.service.AccountOpeningService;
import com.pda.trading_service.account.service.AccountService;
import com.pda.trading_service.order.controller.dto.OrderReqDto.OrderCreateReqDto;
import com.pda.trading_service.order.domain.OrderStatus;
import com.pda.trading_service.order.domain.StockOrder;
import com.pda.trading_service.order.domain.TradeSide;
import com.pda.trading_service.order.repository.StockOrderRepository;
import com.pda.trading_service.order.outbox.OrderAcceptedOutbox;
import com.pda.trading_service.strategy.domain.Strategy;
import com.pda.trading_service.strategy.repository.jpa.StrategyRepository;
import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 주문 접수. 전략 Pod가 시세를 보고 보낸 주문을 받아 예수금을 묶고 체결계로 넘긴다. 한국투자증권에는 주문하지 않는다.
 * 시세 수집은 Python market-service 몫이라 여기서는 Pod가 보낸 기준가(최근 시세)를 그대로 쓴다.
 * <ol>
 *   <li>주문한 회원 = 전략 주인, 종목 = 전략 종목</li>
 *   <li>계좌가 없으면 KIS 잔고로 한 번 개시 (트랜잭션 밖)</li>
 *   <li>주문 저장 + 계좌에서 돈·주식 묶기 (한 트랜잭션, 부족하면 주문도 저장되지 않음)</li>
 *   <li>같은 트랜잭션에 ORDER_ACCEPTED 아웃박스 기록 → 커밋 후 체결계(가상 체결)로 발행</li>
 * </ol>
 */
@Service
@RequiredArgsConstructor
public class OrderService {
    private final StockOrderRepository stockOrderRepository;
    private final StrategyRepository strategyRepository;
    private final AccountOpeningService accountOpeningService;
    private final AccountService accountService;
    private final OrderAcceptedOutbox orderAcceptedOutbox;
    private final TransactionTemplate transactionTemplate;

    public void createOrder(OrderCreateReqDto dto) {
        Strategy strategy = strategyRepository.findWithMemberAndStockById(dto.strategyId())
                .orElseThrow(() -> new StrategyException(ResponseMessage.STRATEGY_NOT_FOUND));
        Member member = strategy.getMember();
        String stockCode = strategy.getStock().getCode();
        TradeSide tradeSide = TradeSide.fromString(dto.orderType());
        validate(dto, tradeSide, stockCode);

        accountOpeningService.openIfAbsent(member);

        transactionTemplate.executeWithoutResult(status -> {
            StockOrder order = stockOrderRepository.save(StockOrder.createOrder(tradeSide, dto, null));
            accountService.reserveForOrder(member.getId(), order, stockCode);

            // 체결계 주문번호는 주문 id로 정한다 (증권사 주문번호가 없다)
            order.updateStatus(OrderStatus.CREATED);
            order.updateTradeId("ORD-" + order.getId());
            orderAcceptedOutbox.append(order, member.getId(), stockCode);
        });
    }

    /**
     * 체결계는 시장가로 체결하므로 주문가는 예수금을 묶는 기준가로만 쓴다.
     * 매수에 기준가가 없으면 0원을 묶게 되므로 받지 않는다.
     */
    private static void validate(OrderCreateReqDto dto, TradeSide tradeSide, String stockCode) {
        if (dto.orderQuantity() == null || dto.orderQuantity() <= 0) {
            throw new OrderException(ResponseMessage.INVALID_ORDER_REQUEST);
        }
        if (tradeSide == TradeSide.BUY && (dto.orderPrice() == null || dto.orderPrice().compareTo(BigDecimal.ZERO) <= 0)) {
            throw new OrderException(ResponseMessage.INVALID_ORDER_REQUEST);
        }
        if (dto.stockCode() != null && !dto.stockCode().equals(stockCode)) {
            throw new OrderException(ResponseMessage.INVALID_ORDER_REQUEST);
        }
    }
}

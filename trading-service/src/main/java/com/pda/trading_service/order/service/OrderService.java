package com.pda.trading_service.order.service;

import com.pda.common_service.exception.MemberException;
import com.pda.common_service.response.ResponseMessage;
import com.pda.common_service.user.domain.Member;
import com.pda.common_service.user.repository.MemberRepository;
import com.pda.trading_service.account.service.AccountOpeningService;
import com.pda.trading_service.account.service.AccountService;
import com.pda.trading_service.order.controller.dto.OrderReqDto.OrderCreateReqDto;
import com.pda.trading_service.order.domain.StockOrder;
import com.pda.trading_service.order.domain.TradeSide;
import com.pda.trading_service.order.event.OrderCreatedEvent;
import com.pda.trading_service.order.repository.StockOrderRepository;
import com.pda.trading_service.order.service.dto.OrderEventDto;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 주문 생성. 주문 가능 여부는 KIS 잔고 조회가 아니라 자체 계좌계로 판단한다.
 * <ol>
 *   <li>계좌가 없으면 KIS 잔고로 한 번 개시 (트랜잭션 밖)</li>
 *   <li>주문 저장 + 계좌에서 돈·주식 묶기 (한 트랜잭션, 부족하면 주문도 저장되지 않음)</li>
 *   <li>커밋 후 KIS 주문 ({@code KisOrderEventListener})</li>
 * </ol>
 */
@Service
@RequiredArgsConstructor
public class OrderService {
    private final StockOrderRepository stockOrderRepository;
    private final MemberRepository memberRepository;
    private final AccountOpeningService accountOpeningService;
    private final AccountService accountService;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transactionTemplate;

    public void createOrder(Long userId, OrderCreateReqDto dto) {
        Member member = memberRepository.findById(userId)
                .orElseThrow(() -> new MemberException(ResponseMessage.MEMBER_NOT_FOUND));
        TradeSide tradeSide = TradeSide.fromString(dto.orderType());

        accountOpeningService.openIfAbsent(member);

        transactionTemplate.executeWithoutResult(status -> {
            StockOrder order = stockOrderRepository.save(StockOrder.createOrder(tradeSide, dto, null));
            accountService.reserveForOrder(member.getId(), order, dto.stockCode());

            OrderEventDto orderEventDto = OrderEventDto.builder()
                    .orderId(order.getId())
                    .memberId(member.getId())
                    .tradeSide(tradeSide)
                    .stockCode(dto.stockCode())
                    .quantity(dto.orderQuantity())
                    .price(dto.orderPrice())
                    .strategyId(dto.strategyId())
                    .build();
            // 커밋된 뒤에 KIS로 주문한다
            eventPublisher.publishEvent(new OrderCreatedEvent(this, orderEventDto));
        });
    }
}

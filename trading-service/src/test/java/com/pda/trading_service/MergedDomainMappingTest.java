package com.pda.trading_service;

import static org.assertj.core.api.Assertions.assertThat;

import com.pda.common_service.stock.Stock;
import com.pda.common_service.stock.repository.StockRepository;
import com.pda.common_service.user.domain.Member;
import com.pda.common_service.user.repository.MemberRepository;
import com.pda.trading_service.account.repository.TransactionRepository;
import com.pda.trading_service.execution.domain.TradeExecution;
import com.pda.trading_service.execution.domain.TradeExecutionStatus;
import com.pda.trading_service.execution.repository.TradeExecutionRepository;
import com.pda.trading_service.order.domain.OrderKind;
import com.pda.trading_service.order.domain.OrderStatus;
import com.pda.trading_service.order.domain.StockOrder;
import com.pda.trading_service.order.domain.TradeSide;
import com.pda.trading_service.order.repository.StockOrderRepository;
import com.pda.trading_service.strategy.domain.Strategy;
import com.pda.trading_service.strategy.domain.dto.StrategyWithMemberDto;
import com.pda.trading_service.strategy.repository.jpa.StrategyRepository;
import com.pda.trading_service.strategy.service.StrategyService;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.ReflectionUtils;

/**
 * strategy-service를 trading-service로 합치면서 통합한 매핑을 확인한다.
 * <ul>
 *   <li>stock_order: 쓰기는 strategyId, 읽기는 Strategy 연관관계</li>
 *   <li>trade_execution: 대시보드 조회(TransactionRepository)가 TradeExecution 엔티티로 동작</li>
 *   <li>체결 처리에서 쓰는 전략 정보 조회가 HTTP 없이 트랜잭션 밖에서도 동작</li>
 * </ul>
 */
@SpringBootTest
@ActiveProfiles("test")
class MergedDomainMappingTest {

    @Autowired StockRepository stockRepository;
    @Autowired MemberRepository memberRepository;
    @Autowired StrategyRepository strategyRepository;
    @Autowired StockOrderRepository stockOrderRepository;
    @Autowired TradeExecutionRepository tradeExecutionRepository;
    @Autowired TransactionRepository transactionRepository;
    @Autowired StrategyService strategyService;
    @Autowired TransactionTemplate transactionTemplate;

    @Test
    void 합친_주문_체결_전략_매핑이_동작한다() throws Exception {
        Stock stock = newStock("005930");
        stockRepository.save(stock);
        Member member = memberRepository.save(
                Member.create("mapping-test-user", "pw", "테스터", "12345678-01", "app-key", "app-secret"));
        Strategy strategy = strategyRepository.save(Strategy.create(stock, member, "매핑 테스트 전략"));

        StockOrder order = stockOrderRepository.save(StockOrder.builder()
                .tradeSide(TradeSide.BUY)
                .orderQuantity(10)
                .orderPrice(new BigDecimal("70000"))
                .orderKind(OrderKind.MARKET)
                .orderStatus(OrderStatus.CREATED)
                .strategyId(strategy.getId())
                .tradeId("0000123456")
                .build());
        // 체결 쓰기는 execution-service 몫이라 여기서는 읽기 모델에 테스트 데이터만 넣는다
        tradeExecutionRepository.save(TradeExecution.builder()
                .stockOrder(order)
                .tradeSide(TradeSide.BUY)
                .quantity(10)
                .price(new BigDecimal("70000"))
                .status(TradeExecutionStatus.FILLED)
                .executionTime(java.time.LocalDateTime.now())
                .stock(stock)
                .build());

        Long strategyIdOfOrder = transactionTemplate.execute(status ->
                stockOrderRepository.findById(order.getId()).orElseThrow().getStrategy().getId());
        assertThat(strategyIdOfOrder).isEqualTo(strategy.getId());

        assertThat(transactionRepository.findAllByStockOrderStrategy(strategy.getId())).hasSize(1);
        assertThat(transactionRepository.calculateCurrentQuantity(strategy.getId(), stock.getCode())).isEqualTo(10);

        // 체결 워커처럼 트랜잭션 밖에서 호출
        StrategyWithMemberDto info = strategyService.getStrategyWithMember(strategy.getId(), null);
        assertThat(info.strategyMetaDto().stockId()).isEqualTo(stock.getCode());
        assertThat(info.memberDto().memberAccountNumber()).isEqualTo("12345678-01");
    }

    private Stock newStock(String code) throws Exception {
        var constructor = Stock.class.getDeclaredConstructor();
        ReflectionUtils.makeAccessible(constructor);
        Stock stock = constructor.newInstance();
        ReflectionTestUtils.setField(stock, "code", code);
        ReflectionTestUtils.setField(stock, "name", "삼성전자");
        return stock;
    }
}

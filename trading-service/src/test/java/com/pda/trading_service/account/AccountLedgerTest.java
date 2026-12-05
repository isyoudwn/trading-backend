package com.pda.trading_service.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

import com.pda.common_service.exception.OrderException;
import com.pda.common_service.messaging.OrderExpiredMessage;
import com.pda.common_service.messaging.TradeFilledMessage;
import com.pda.common_service.messaging.TradingTopics;
import com.pda.common_service.stock.Stock;
import com.pda.common_service.stock.repository.StockRepository;
import com.pda.common_service.user.domain.Member;
import com.pda.common_service.user.repository.MemberRepository;
import com.pda.trading_service.account.domain.Account;
import com.pda.trading_service.account.domain.AccountPosition;
import com.pda.trading_service.account.domain.CashBucket;
import com.pda.trading_service.account.domain.PositionBucket;
import com.pda.trading_service.account.domain.PostingType;
import com.pda.trading_service.account.repository.AccountPostingRepository;
import com.pda.trading_service.account.repository.CashBalanceChangeRepository;
import com.pda.trading_service.account.repository.StockPositionChangeRepository;
import com.pda.trading_service.account.service.dto.PostingDetail;
import com.pda.trading_service.account.repository.AccountPositionRepository;
import com.pda.trading_service.account.repository.AccountRepository;
import com.pda.trading_service.account.service.AccountOpeningService;
import com.pda.trading_service.account.service.AccountService;
import com.pda.trading_service.account.service.kis.KisBalanceService;
import com.pda.trading_service.account.service.kis.dto.KisBalanceResponse;
import com.pda.trading_service.order.controller.dto.OrderReqDto.OrderCreateReqDto;
import com.pda.trading_service.order.domain.OrderStatus;
import com.pda.trading_service.order.messaging.OrderExpiredHandler;
import com.pda.trading_service.order.messaging.TradeFilledHandler;
import com.pda.trading_service.order.repository.StockOrderRepository;
import com.pda.trading_service.order.service.OrderService;
import com.pda.trading_service.order.service.kis.KisOrderService;
import com.pda.trading_service.order.service.kis.dto.KisOrderResponse;
import com.pda.trading_service.strategy.domain.Strategy;
import com.pda.trading_service.strategy.repository.jpa.StrategyRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.ReflectionUtils;

/**
 * 자체 계좌계: 주문 때 묶기 → 체결·실패·만료 때 반영/해제, 분개 라인 변화량 합계 = 잔고.
 * KIS는 개시 잔고 조회와 주문 접수만 목으로 대신한다.
 */
@SpringBootTest
@ActiveProfiles("test")
// 주문 접수 아웃박스가 커밋 후 Kafka로 발행하므로 브로커만 띄운다 (리스너는 꺼져 있다)
@EmbeddedKafka(partitions = 1, topics = {TradingTopics.ORDER_ACCEPTED})
class AccountLedgerTest {

    private static final String CODE = "005930";
    private static final AtomicLong TRADE_SEQ = new AtomicLong(1);

    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired StockRepository stockRepository;
    @Autowired MemberRepository memberRepository;
    @Autowired StrategyRepository strategyRepository;
    @Autowired StockOrderRepository stockOrderRepository;
    @Autowired AccountRepository accountRepository;
    @Autowired AccountPositionRepository positionRepository;
    @Autowired AccountPostingRepository postingRepository;
    @Autowired CashBalanceChangeRepository cashChangeRepository;
    @Autowired StockPositionChangeRepository positionChangeRepository;
    @Autowired AccountOpeningService accountOpeningService;
    @Autowired AccountService accountService;
    @Autowired OrderService orderService;
    @Autowired TradeFilledHandler tradeFilledHandler;
    @Autowired OrderExpiredHandler orderExpiredHandler;

    @MockitoBean KisOrderService kisOrderService;
    @MockitoBean KisBalanceService kisBalanceService;

    Member member;
    Strategy strategy;

    @BeforeEach
    void setUp() {
        Stock stock = stockRepository.findById(CODE).orElseGet(() -> stockRepository.save(newStock(CODE)));
        member = memberRepository.save(Member.create("account-" + UUID.randomUUID(), "pw", "테스터",
                "12345678-01", "app-key", "app-secret"));
        strategy = strategyRepository.save(Strategy.create(stock, member, "계좌 테스트 전략"));

        // 개시: 예수금 100만원, 005930 20주(평단 6만원)
        given(kisBalanceService.getBalanceSync(any())).willReturn(new KisBalanceResponse(
                List.of(new KisBalanceResponse.BalanceItem(CODE, "삼성전자", "현금", "20", "20", "60000",
                        "1200000", "70000", "1400000", "200000", "16.67")),
                List.of(new KisBalanceResponse.Summary("1000000", "1000000", "1000000"))));
        given(kisOrderService.orderBuy(any())).willAnswer(inv -> kisSuccess());
        given(kisOrderService.orderSell(any())).willAnswer(inv -> kisSuccess());
    }

    @Test
    void 개시하면_KIS_예수금과_보유종목이_원장에_들어간다() {
        Account account = accountOpeningService.openIfAbsent(member);

        assertThat(account.getCashBalance()).isEqualByComparingTo("1000000");
        assertThat(position(account).getQuantity()).isEqualTo(20);
        assertThat(position(account).getAvgBuyPrice()).isEqualByComparingTo("60000");
        // 두 번째 호출은 KIS를 다시 부르지 않는다
        accountOpeningService.openIfAbsent(member);
        then(kisBalanceService).should(org.mockito.Mockito.times(1)).getBalanceSync(any());
        assertReconciled(account.getId());
    }

    @Test
    void 매수_주문은_돈을_묶고_체결되면_예수금과_보유수량에_반영된다() {
        orderService.createOrder(buy(10, "70000"));
        Long orderId = lastOrderId();
        Account account = account();

        // 70000 × 10 × 1.05 = 735000
        assertThat(account.getReservedCash()).isEqualByComparingTo("735000");
        assertThat(account.availableCash()).isEqualByComparingTo("265000");
        assertThat(stockOrderRepository.findById(orderId).orElseThrow().getOrderStatus()).isEqualTo(OrderStatus.CREATED);

        String eventId = UUID.randomUUID().toString();
        assertThat(tradeFilledHandler.handle(eventId, filled(orderId, "BUY", 10, "69000"))).isTrue();
        // 같은 이벤트가 다시 와도 한 번만 반영
        assertThat(tradeFilledHandler.handle(eventId, filled(orderId, "BUY", 10, "69000"))).isFalse();

        account = account();
        assertThat(account.getCashBalance()).isEqualByComparingTo("310000");
        assertThat(account.getReservedCash()).isEqualByComparingTo("0");
        AccountPosition position = position(account);
        assertThat(position.getQuantity()).isEqualTo(30);
        // (20 × 60000 + 10 × 69000) / 30 = 63000
        assertThat(position.getAvgBuyPrice()).isEqualByComparingTo("63000");

        // 체결 전표 한 건 아래에 예수금·묶인 금액·보유 수량 라인이 하나씩 붙는다
        PostingDetail fill = accountService.getLedger(account.getId(), PageRequest.of(0, 1)).getContent().get(0);
        assertThat(fill.posting().getPostingType()).isEqualTo(PostingType.BUY_FILL);
        assertThat(fill.cashChanges()).extracting(c -> c.getCashBucket())
                .containsExactly(CashBucket.CASH_BALANCE, CashBucket.RESERVED_CASH);
        assertThat(fill.cashChanges().get(0).getAmountBefore()).isEqualByComparingTo("1000000");
        assertThat(fill.cashChanges().get(0).getDeltaAmount()).isEqualByComparingTo("-690000");
        assertThat(fill.cashChanges().get(0).getAmountAfter()).isEqualByComparingTo("310000");
        assertThat(fill.cashChanges().get(1).getDeltaAmount()).isEqualByComparingTo("-735000");
        assertThat(fill.positionChanges()).singleElement().satisfies(c -> {
            assertThat(c.getPositionBucket()).isEqualTo(PositionBucket.HOLDING_QUANTITY);
            assertThat(c.getQuantityBefore()).isEqualTo(20);
            assertThat(c.getDeltaQuantity()).isEqualTo(10);
            assertThat(c.getQuantityAfter()).isEqualTo(30);
            assertThat(c.getAvgBuyPriceAfter()).isEqualByComparingTo("63000");
        });
        assertReconciled(account.getId());
    }

    @Test
    void 돈이_모자라면_주문을_만들지_않고_KIS도_부르지_않는다() {
        // 70000 × 14 × 1.05 = 1029000 > 1000000
        assertThatThrownBy(() -> orderService.createOrder(buy(14, "70000")))
                .isInstanceOf(OrderException.class);

        assertThat(orderCount()).isZero();
        then(kisOrderService).should(never()).orderBuy(any());
        assertThat(account().getReservedCash()).isEqualByComparingTo("0");
        assertReconciled(account().getId());
    }

    @Test
    void 기준가_없는_매수나_전략과_다른_종목_주문은_받지_않는다() {
        assertThatThrownBy(() -> orderService.createOrder(buy(1, "0")))
                .isInstanceOf(OrderException.class);
        assertThatThrownBy(() -> orderService.createOrder(
                new OrderCreateReqDto(strategy.getId(), 1, null, CODE, "BUY")))
                .isInstanceOf(OrderException.class);
        assertThatThrownBy(() -> orderService.createOrder(
                new OrderCreateReqDto(strategy.getId(), 1, new BigDecimal("70000"), "000660", "BUY")))
                .isInstanceOf(OrderException.class);
        assertThatThrownBy(() -> orderService.createOrder(buy(0, "70000")))
                .isInstanceOf(OrderException.class);

        assertThat(orderCount()).isZero();
        then(kisOrderService).should(never()).orderBuy(any());
    }

    @Test
    void 주문은_전략_주인의_계좌에서_묶는다() {
        // 종목 코드를 빼고 보내도 전략 종목으로 주문한다
        orderService.createOrder(new OrderCreateReqDto(strategy.getId(), 1, new BigDecimal("70000"), null, "BUY"));

        assertThat(account().getReservedCash()).isEqualByComparingTo("73500");
        assertThat(postingRepository.findBySourceKey("ORDER:" + lastOrderId() + ":RESERVE").orElseThrow().getStockCode())
                .isEqualTo(CODE);
    }

    @Test
    void 매도_주문은_주식을_묶고_체결되면_예수금이_늘어난다() {
        orderService.createOrder(sell(5, "70000"));
        Long orderId = lastOrderId();
        Account account = account();
        assertThat(position(account).getReservedQuantity()).isEqualTo(5);

        tradeFilledHandler.handle(UUID.randomUUID().toString(), filled(orderId, "SELL", 5, "71000"));

        account = account();
        assertThat(account.getCashBalance()).isEqualByComparingTo("1355000");
        AccountPosition position = position(account);
        assertThat(position.getQuantity()).isEqualTo(15);
        assertThat(position.getReservedQuantity()).isZero();
        assertReconciled(account.getId());
    }

    @Test
    void 매도_주문이_묶인_수량은_다른_매도에_쓸_수_없다() {
        orderService.createOrder(sell(15, "70000"));

        assertThatThrownBy(() -> orderService.createOrder(sell(6, "70000")))
                .isInstanceOf(OrderException.class);
        assertThat(orderCount()).isEqualTo(1);
        assertReconciled(account().getId());
    }

    @Test
    void KIS가_거부하면_주문은_FAIL이고_묶은_돈을_푼다() {
        KisOrderResponse rejected = new KisOrderResponse();
        rejected.setResultCode("1");
        given(kisOrderService.orderBuy(any())).willReturn(rejected);

        orderService.createOrder(buy(10, "70000"));
        Long orderId = lastOrderId();

        assertThat(stockOrderRepository.findById(orderId).orElseThrow().getOrderStatus()).isEqualTo(OrderStatus.FAIL);
        assertThat(account().getReservedCash()).isEqualByComparingTo("0");
        assertThat(postingRepository.existsByOrderIdAndPostingTypeIn(orderId, List.of(PostingType.BUY_RELEASE))).isTrue();
        // 해제를 다시 불러도 한 번만
        accountService.releaseForOrder(orderId, "중복 호출");
        assertThat(account().getReservedCash()).isEqualByComparingTo("0");
        assertReconciled(account().getId());
    }

    @Test
    void 미체결_만료되면_묶은_돈을_풀고_체결된_주문의_만료는_무시한다() {
        orderService.createOrder(buy(10, "70000"));
        Long expiredOrder = lastOrderId();
        orderService.createOrder(buy(2, "70000"));
        Long filledOrder = lastOrderId();
        tradeFilledHandler.handle(UUID.randomUUID().toString(), filled(filledOrder, "BUY", 2, "70000"));

        assertThat(orderExpiredHandler.handle(UUID.randomUUID().toString(), expired(expiredOrder))).isTrue();
        assertThat(orderExpiredHandler.handle(UUID.randomUUID().toString(), expired(filledOrder))).isFalse();

        assertThat(stockOrderRepository.findById(expiredOrder).orElseThrow().getOrderStatus()).isEqualTo(OrderStatus.EXPIRED);
        assertThat(stockOrderRepository.findById(filledOrder).orElseThrow().getOrderStatus()).isEqualTo(OrderStatus.FILLED);
        Account account = account();
        assertThat(account.getReservedCash()).isEqualByComparingTo("0");
        assertThat(account.getCashBalance()).isEqualByComparingTo("860000");
        assertReconciled(account.getId());
    }

    @Test
    void 만료로_푼_뒤에_체결이_와도_한_번만_반영된다() {
        orderService.createOrder(buy(10, "70000"));
        Long orderId = lastOrderId();
        orderExpiredHandler.handle(UUID.randomUUID().toString(), expired(orderId));

        tradeFilledHandler.handle(UUID.randomUUID().toString(), filled(orderId, "BUY", 10, "70000"));

        Account account = account();
        assertThat(account.getReservedCash()).isEqualByComparingTo("0");
        assertThat(account.getCashBalance()).isEqualByComparingTo("300000");
        assertThat(position(account).getQuantity()).isEqualTo(30);
        assertReconciled(account.getId());
    }

    @Test
    void 동시에_주문해도_같은_돈을_두_번_묶지_않는다() throws Exception {
        accountOpeningService.openIfAbsent(member);
        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        // 한 건에 70000 × 6 × 1.05 = 441000 → 100만원으로는 두 건까지만
        Callable<Boolean> task = () -> {
            start.await();
            try {
                orderService.createOrder(buy(6, "70000"));
                return true;
            } catch (OrderException e) {
                return false;
            }
        };
        for (int i = 0; i < threads; i++) {
            results.add(pool.submit(task));
        }
        start.countDown();
        int succeeded = 0;
        for (Future<Boolean> result : results) {
            if (result.get(30, TimeUnit.SECONDS)) {
                succeeded++;
            }
        }
        pool.shutdown();

        assertThat(succeeded).isEqualTo(2);
        assertThat(orderCount()).isEqualTo(2);
        Account account = account();
        assertThat(account.getReservedCash()).isEqualByComparingTo("882000");
        assertReconciled(account.getId());
    }

    /** 항목별 분개 라인 변화량 합계가 잔고와 같아야 한다. */
    private void assertReconciled(Long accountId) {
        Account account = accountRepository.findById(accountId).orElseThrow();
        assertThat(cashChangeRepository.sumDelta(accountId, CashBucket.CASH_BALANCE))
                .isEqualByComparingTo(account.getCashBalance());
        assertThat(cashChangeRepository.sumDelta(accountId, CashBucket.RESERVED_CASH))
                .isEqualByComparingTo(account.getReservedCash());
        AccountPosition position = positionRepository.findByAccountIdAndStockCode(accountId, CODE).orElseThrow();
        assertThat(positionChangeRepository.sumDelta(accountId, CODE, PositionBucket.HOLDING_QUANTITY))
                .isEqualTo(position.getQuantity());
        assertThat(positionChangeRepository.sumDelta(accountId, CODE, PositionBucket.RESERVED_QUANTITY))
                .isEqualTo(position.getReservedQuantity());
    }

    private Account account() {
        return accountRepository.findByMemberId(member.getId()).orElseThrow();
    }

    private AccountPosition position(Account account) {
        return positionRepository.findByAccountIdAndStockCode(account.getId(), CODE).orElseThrow();
    }

    private Long lastOrderId() {
        return jdbcTemplate.queryForObject("SELECT MAX(id) FROM stock_order WHERE strategy_id = ?", Long.class,
                strategy.getId());
    }

    private int orderCount() {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM stock_order WHERE strategy_id = ?", Integer.class,
                strategy.getId());
    }

    private OrderCreateReqDto buy(int qty, String price) {
        return new OrderCreateReqDto(strategy.getId(), qty, new BigDecimal(price), CODE, "BUY");
    }

    private OrderCreateReqDto sell(int qty, String price) {
        return new OrderCreateReqDto(strategy.getId(), qty, new BigDecimal(price), CODE, "SELL");
    }

    private TradeFilledMessage filled(Long orderId, String side, int qty, String price) {
        return new TradeFilledMessage(orderId, "T", 1L, strategy.getId(), CODE, side, qty, new BigDecimal(price),
                "FILLED", LocalDateTime.now());
    }

    private static OrderExpiredMessage expired(Long orderId) {
        return new OrderExpiredMessage(orderId, "T", LocalDateTime.now());
    }

    private static KisOrderResponse kisSuccess() {
        KisOrderResponse response = new KisOrderResponse();
        response.setResultCode("0");
        KisOrderResponse.Output output = new KisOrderResponse.Output();
        output.setOrderNumber(String.format("%010d", TRADE_SEQ.getAndIncrement()));
        output.setOrderTime("090000");
        response.setOutput(output);
        return response;
    }

    private static Stock newStock(String code) {
        Stock stock;
        try {
            var constructor = Stock.class.getDeclaredConstructor();
            ReflectionUtils.makeAccessible(constructor);
            stock = constructor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        ReflectionTestUtils.setField(stock, "code", code);
        ReflectionTestUtils.setField(stock, "name", "삼성전자");
        return stock;
    }
}

package com.pda.trading_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pda.common_service.messaging.OrderAcceptedMessage;
import com.pda.common_service.messaging.TradeFilledMessage;
import com.pda.common_service.messaging.TradingTopics;
import com.pda.common_service.stock.Stock;
import com.pda.common_service.stock.repository.StockRepository;
import com.pda.common_service.user.domain.Member;
import com.pda.common_service.user.repository.MemberRepository;
import com.pda.trading_service.account.service.kis.KisBalanceService;
import com.pda.trading_service.account.service.kis.dto.KisBalanceResponse;
import com.pda.trading_service.order.controller.dto.OrderReqDto.OrderCreateReqDto;
import com.pda.trading_service.order.domain.OrderKind;
import com.pda.trading_service.order.domain.OrderStatus;
import com.pda.trading_service.order.domain.StockOrder;
import com.pda.trading_service.order.domain.TradeSide;
import com.pda.trading_service.order.messaging.OrderInboxEventRepository;
import com.pda.trading_service.order.repository.StockOrderRepository;
import com.pda.trading_service.order.service.OrderService;
import com.pda.trading_service.order.service.kis.KisOrderService;
import com.pda.trading_service.order.service.kis.dto.KisOrderResponse;
import com.pda.trading_service.strategy.domain.Strategy;
import com.pda.trading_service.strategy.repository.jpa.StrategyRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.ReflectionUtils;

/**
 * 주문계 메시징: 주문 접수 → ORDER_ACCEPTED 아웃박스 발행, TRADE_FILLED 소비 → 주문 FILLED (중복은 한 번만).
 */
@SpringBootTest(properties = "spring.kafka.listener.auto-startup=true")
@ActiveProfiles("test")
@EmbeddedKafka(partitions = 1, topics = {TradingTopics.ORDER_ACCEPTED, TradingTopics.TRADE_FILLED,
        TradingTopics.ORDER_EXPIRED})
class OrderMessagingTest {

    @Autowired KafkaTemplate<String, String> kafkaTemplate;
    @Autowired EmbeddedKafkaBroker broker;
    @Autowired ObjectMapper objectMapper;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired StockRepository stockRepository;
    @Autowired MemberRepository memberRepository;
    @Autowired StrategyRepository strategyRepository;
    @Autowired StockOrderRepository stockOrderRepository;
    @Autowired OrderInboxEventRepository orderInboxEventRepository;
    @Autowired OrderService orderService;

    @MockitoBean KisOrderService kisOrderService;
    @MockitoBean KisBalanceService kisBalanceService;

    Member member;
    Strategy strategy;

    @BeforeEach
    void setUp() throws Exception {
        Stock stock = stockRepository.findById("005930").orElseGet(() -> stockRepository.save(newStock("005930")));
        member = memberRepository.save(Member.create("order-msg-" + UUID.randomUUID(), "pw", "테스터",
                "12345678-01", "app-key", "app-secret"));
        strategy = strategyRepository.save(Strategy.create(stock, member, "메시징 테스트 전략"));
    }

    @Test
    void 주문이_KIS에_접수되면_ORDER_ACCEPTED를_발행한다() throws Exception {
        // 계좌 개시 때 한 번만 KIS 잔고를 읽는다
        given(kisBalanceService.getBalanceSync(any())).willReturn(new KisBalanceResponse(List.of(),
                List.of(new KisBalanceResponse.Summary("10000000", "10000000", "10000000"))));
        given(kisOrderService.orderBuy(any())).willReturn(kisSuccess("0000777777"));

        orderService.createOrder(member.getId(),
                new OrderCreateReqDto(strategy.getId(), 3, new BigDecimal("70000"), "005930", "BUY"));

        StockOrder order = stockOrderRepository.findByTradeId("0000777777").orElseThrow();
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.CREATED);

        String eventId = jdbcTemplate.queryForObject(
                "SELECT event_id FROM order_outbox_event WHERE message_key = ?", String.class, String.valueOf(order.getId()));
        await().atMost(Duration.ofSeconds(20)).until(() -> "PUBLISHED".equals(jdbcTemplate.queryForObject(
                "SELECT status FROM order_outbox_event WHERE event_id = ?", String.class, eventId)));

        try (Consumer<String, String> consumer = consumer("order-accepted-reader")) {
            broker.consumeFromAnEmbeddedTopic(consumer, TradingTopics.ORDER_ACCEPTED);
            ConsumerRecord<String, String> record = null;
            for (ConsumerRecord<String, String> r : KafkaTestUtils.getRecords(consumer, Duration.ofSeconds(10))) {
                if (String.valueOf(order.getId()).equals(r.key())) {
                    record = r;
                }
            }
            assertThat(record).isNotNull();
            assertThat(new String(record.headers().lastHeader(TradingTopics.HEADER_EVENT_ID).value(), StandardCharsets.UTF_8))
                    .isEqualTo(eventId);
            OrderAcceptedMessage message = objectMapper.readValue(record.value(), OrderAcceptedMessage.class);
            assertThat(message.tradeId()).isEqualTo("0000777777");
            assertThat(message.memberId()).isEqualTo(member.getId());
            assertThat(message.stockCode()).isEqualTo("005930");
            assertThat(message.tradeSide()).isEqualTo("BUY");
            assertThat(message.orderQuantity()).isEqualTo(3);
        }
    }

    @Test
    void 체결_이벤트는_한_번만_반영된다() throws Exception {
        StockOrder order = createdOrder("T-FILL-1");
        StockOrder sentinel = createdOrder("T-FILL-2");

        String eventId = UUID.randomUUID().toString();
        sendTradeFilled(eventId, filled(order));
        sendTradeFilled(eventId, filled(order));
        // 파티션이 하나라 이 이벤트가 반영되면 앞의 중복도 모두 처리된 것
        sendTradeFilled(UUID.randomUUID().toString(), filled(sentinel));

        await().atMost(Duration.ofSeconds(20)).until(() ->
                stockOrderRepository.findById(sentinel.getId()).orElseThrow().getOrderStatus() == OrderStatus.FILLED);

        assertThat(stockOrderRepository.findById(order.getId()).orElseThrow().getOrderStatus()).isEqualTo(OrderStatus.FILLED);
        assertThat(orderInboxEventRepository.existsById(eventId)).isTrue();
        Integer inboxRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM order_inbox WHERE order_id = ?", Integer.class, order.getId());
        assertThat(inboxRows).isEqualTo(1);
    }

    private StockOrder createdOrder(String tradeId) {
        return stockOrderRepository.save(StockOrder.builder()
                .tradeSide(TradeSide.BUY)
                .orderQuantity(10)
                .orderPrice(new BigDecimal("70000"))
                .orderKind(OrderKind.MARKET)
                .orderStatus(OrderStatus.CREATED)
                .strategyId(strategy.getId())
                .tradeId(tradeId)
                .build());
    }

    private TradeFilledMessage filled(StockOrder order) {
        return new TradeFilledMessage(order.getId(), order.getTradeId(), 1L, strategy.getId(), "005930", "BUY",
                10, new BigDecimal("70000"), "FILLED", LocalDateTime.now());
    }

    private void sendTradeFilled(String eventId, TradeFilledMessage message) throws Exception {
        ProducerRecord<String, String> record = new ProducerRecord<>(
                TradingTopics.TRADE_FILLED, String.valueOf(message.orderId()), objectMapper.writeValueAsString(message));
        record.headers().add(TradingTopics.HEADER_EVENT_ID, eventId.getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(record).get();
    }

    private static KisOrderResponse kisSuccess(String orderNo) {
        KisOrderResponse response = new KisOrderResponse();
        response.setResultCode("0");
        KisOrderResponse.Output output = new KisOrderResponse.Output();
        output.setOrderNumber(orderNo);
        output.setOrderTime("090000");
        response.setOutput(output);
        return response;
    }

    private Consumer<String, String> consumer(String group) {
        Map<String, Object> props = KafkaTestUtils.consumerProps(group, "false", broker);
        props.put("auto.offset.reset", "earliest");
        return new DefaultKafkaConsumerFactory<>(props, new StringDeserializer(), new StringDeserializer()).createConsumer();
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

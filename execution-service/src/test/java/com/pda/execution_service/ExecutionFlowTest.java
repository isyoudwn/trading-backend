package com.pda.execution_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pda.common_service.messaging.OrderAcceptedMessage;
import com.pda.common_service.messaging.OrderExpiredMessage;
import com.pda.common_service.messaging.TradeFilledMessage;
import com.pda.common_service.messaging.TradingTopics;
import com.pda.common_service.outbox.OutboxRelay;
import com.pda.common_service.user.domain.Member;
import com.pda.common_service.user.repository.MemberRepository;
import com.pda.execution_service.domain.ExecutionOrder;
import com.pda.execution_service.domain.ExecutionOrderStatus;
import com.pda.execution_service.domain.ExecutionOutboxEvent;
import com.pda.execution_service.kis.KisDailyExecutionClient;
import com.pda.execution_service.kis.KisDailyExecutionClient.KisFill;
import com.pda.execution_service.repository.ExecutionOrderRepository;
import com.pda.execution_service.repository.ExecutionOutboxEventRepository;
import com.pda.execution_service.repository.TradeExecutionRepository;
import com.pda.execution_service.service.ExecutionCheckService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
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

/**
 * ORDER_ACCEPTED 수신 → 체결 확인 → 체결 저장 + TRADE_FILLED 아웃박스 → Kafka 발행 흐름.
 */
@SpringBootTest(properties = "spring.kafka.listener.auto-startup=true")
@ActiveProfiles("test")
@EmbeddedKafka(partitions = 1, topics = {TradingTopics.ORDER_ACCEPTED, TradingTopics.TRADE_FILLED,
        TradingTopics.ORDER_EXPIRED})
class ExecutionFlowTest {

    @Autowired KafkaTemplate<String, String> kafkaTemplate;
    @Autowired EmbeddedKafkaBroker broker;
    @Autowired ObjectMapper objectMapper;
    @Autowired Clock clock;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired MemberRepository memberRepository;
    @Autowired ExecutionOrderRepository executionOrderRepository;
    @Autowired TradeExecutionRepository tradeExecutionRepository;
    @Autowired ExecutionOutboxEventRepository outboxEventRepository;
    @Autowired ExecutionCheckService executionCheckService;
    @Autowired OutboxRelay executionOutboxRelay;

    @MockitoBean KisDailyExecutionClient kisDailyExecutionClient;

    @Test
    void 주문_접수부터_체결_이벤트_발행까지() throws Exception {
        Member member = memberRepository.save(
                Member.create("exec-flow-user", "pw", "테스터", "12345678-01", "app-key", "app-secret"));
        LocalDateTime now = LocalDateTime.now(clock);

        // 같은 이벤트 두 번 + 같은 주문의 다른 이벤트 한 번 → 한 건만 반영돼야 한다
        String eventId = UUID.randomUUID().toString();
        sendOrderAccepted(eventId, accepted(101L, "T-101", member.getId(), now));
        sendOrderAccepted(eventId, accepted(101L, "T-101", member.getId(), now));
        sendOrderAccepted(UUID.randomUUID().toString(), accepted(101L, "T-101", member.getId(), now));
        // 아직 체결 안 된 주문 (파티션이 하나라 이 주문이 들어오면 앞의 중복도 모두 처리된 것)
        sendOrderAccepted(UUID.randomUUID().toString(), accepted(102L, "T-102", member.getId(), now));

        await().atMost(Duration.ofSeconds(20)).until(() -> executionOrderRepository.existsByOrderId(102L));
        // 다른 테스트가 만든 주문이 있을 수 있으므로 이 테스트의 주문만 센다
        assertThat(executionOrderRepository.findAll().stream()
                .filter(o -> o.getOrderId() == 101L || o.getOrderId() == 102L)).hasSize(2);

        given(kisDailyExecutionClient.findFullFill(any(), any(), eq("005930"), eq("T-101")))
                .willReturn(Optional.of(new KisFill(10, 70000.0)));
        given(kisDailyExecutionClient.findFullFill(any(), any(), eq("005930"), eq("T-102")))
                .willReturn(Optional.empty());

        int checked = executionCheckService.checkDueOrders(LocalDateTime.now(clock), 50);

        assertThat(checked).isEqualTo(2);
        assertThat(tradeExecutionRepository.existsByStockOrderId(101L)).isTrue();
        assertThat(tradeExecutionRepository.existsByStockOrderId(102L)).isFalse();
        assertThat(findByOrderId(101L).getStatus()).isEqualTo(ExecutionOrderStatus.FILLED);
        ExecutionOrder notFilled = findByOrderId(102L);
        assertThat(notFilled.getStatus()).isEqualTo(ExecutionOrderStatus.WAITING);
        assertThat(notFilled.getCheckCount()).isEqualTo(1);
        assertThat(notFilled.getNextCheckAt()).isAfter(LocalDateTime.now(clock));

        // 커밋 직후 발행 → broker ack → PUBLISHED
        ExecutionOutboxEvent outbox = outboxEventRepository.findAll().stream()
                .filter(e -> "101".equals(e.getMessageKey()))
                .findFirst()
                .orElseThrow();
        await().atMost(Duration.ofSeconds(20)).until(() -> "PUBLISHED".equals(outboxStatus(outbox.getEventId())));

        try (Consumer<String, String> consumer = consumer("trade-filled-reader")) {
            broker.consumeFromAnEmbeddedTopic(consumer, TradingTopics.TRADE_FILLED);
            // 다른 테스트가 같은 토픽에 보낸 메시지가 있을 수 있으므로 주문 101의 메시지를 고른다
            ConsumerRecord<String, String> record = null;
            for (ConsumerRecord<String, String> r : KafkaTestUtils.getRecords(consumer, Duration.ofSeconds(10))) {
                if ("101".equals(r.key())) {
                    record = r;
                }
            }
            assertThat(record).isNotNull();
            assertThat(new String(record.headers().lastHeader(TradingTopics.HEADER_EVENT_ID).value(), StandardCharsets.UTF_8))
                    .isEqualTo(outbox.getEventId());
            TradeFilledMessage message = objectMapper.readValue(record.value(), TradeFilledMessage.class);
            assertThat(message.orderId()).isEqualTo(101L);
            assertThat(message.filledQuantity()).isEqualTo(10);
            assertThat(message.filledPrice()).isEqualByComparingTo("70000");
            assertThat(message.tradeSide()).isEqualTo("BUY");
        }
    }

    @Test
    void 접수일이_지난_미체결_주문은_만료하고_ORDER_EXPIRED를_발행한다() throws Exception {
        Member member = memberRepository.save(
                Member.create("exec-expire-user", "pw", "테스터", "12345678-01", "app-key", "app-secret"));
        LocalDateTime yesterday = LocalDateTime.now(clock).minusDays(1);
        sendOrderAccepted(UUID.randomUUID().toString(), accepted(301L, "T-301", member.getId(), yesterday));
        await().atMost(Duration.ofSeconds(20)).until(() -> executionOrderRepository.existsByOrderId(301L));

        executionCheckService.expireStale(LocalDateTime.now(clock));
        // 이미 만료된 주문은 다시 만료하지 않는다
        executionCheckService.expireStale(LocalDateTime.now(clock));

        assertThat(findByOrderId(301L).getStatus()).isEqualTo(ExecutionOrderStatus.EXPIRED);
        Integer expiredEvents = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM execution_outbox_event WHERE event_type = 'ORDER_EXPIRED' AND message_key = '301'",
                Integer.class);
        assertThat(expiredEvents).isEqualTo(1);
        String eventId = jdbcTemplate.queryForObject(
                "SELECT event_id FROM execution_outbox_event WHERE event_type = 'ORDER_EXPIRED' AND message_key = '301'",
                String.class);
        await().atMost(Duration.ofSeconds(20)).until(() -> "PUBLISHED".equals(outboxStatus(eventId)));

        try (Consumer<String, String> consumer = consumer("order-expired-reader")) {
            broker.consumeFromAnEmbeddedTopic(consumer, TradingTopics.ORDER_EXPIRED);
            ConsumerRecord<String, String> record = null;
            for (ConsumerRecord<String, String> r : KafkaTestUtils.getRecords(consumer, Duration.ofSeconds(10))) {
                if ("301".equals(r.key())) {
                    record = r;
                }
            }
            assertThat(record).isNotNull();
            OrderExpiredMessage message = objectMapper.readValue(record.value(), OrderExpiredMessage.class);
            assertThat(message.orderId()).isEqualTo(301L);
            assertThat(message.tradeId()).isEqualTo("T-301");
        }
    }

    @Test
    void 체결통보를_받으면_그_주문을_바로_조회해_반영한다() throws Exception {
        Member member = memberRepository.save(
                Member.create("exec-notice-user", "pw", "테스터", "12345678-01", "app-key", "app-secret"));
        LocalDateTime now = LocalDateTime.now(clock);
        sendOrderAccepted(UUID.randomUUID().toString(), accepted(401L, "0000000401", member.getId(), now));
        await().atMost(Duration.ofSeconds(20)).until(() -> executionOrderRepository.existsByOrderId(401L));
        given(kisDailyExecutionClient.findFullFill(any(), any(), eq("005930"), eq("0000000401")))
                .willReturn(Optional.of(new KisFill(10, 70100.0)));

        // 다른 회원의 통보나 모르는 주문번호는 무시한다
        assertThat(executionCheckService.checkByNotice(member.getId() + 1000, "401")).isFalse();
        assertThat(executionCheckService.checkByNotice(member.getId(), "999999")).isFalse();
        assertThat(findByOrderId(401L).getStatus()).isEqualTo(ExecutionOrderStatus.WAITING);

        // 통보의 주문번호 자릿수가 달라도 같은 주문으로 본다
        assertThat(executionCheckService.checkByNotice(member.getId(), "401")).isTrue();

        assertThat(findByOrderId(401L).getStatus()).isEqualTo(ExecutionOrderStatus.FILLED);
        assertThat(tradeExecutionRepository.existsByStockOrderId(401L)).isTrue();
        // 이미 반영된 주문에 통보가 또 오면 대기 주문이 아니므로 아무것도 하지 않는다
        assertThat(executionCheckService.checkByNotice(member.getId(), "401")).isFalse();
    }

    @Test
    void 릴레이가_PENDING_아웃박스를_다시_발행한다() {
        ExecutionOutboxEvent outbox = outboxEventRepository.save(new ExecutionOutboxEvent(
                "TRADE_FILLED", TradingTopics.TRADE_FILLED, "999", "{\"orderId\":999}", LocalDateTime.now(clock)));
        jdbcTemplate.update("UPDATE execution_outbox_event SET status = 'PENDING' WHERE event_id = ?", outbox.getEventId());

        int republished = executionOutboxRelay.relay();

        assertThat(republished).isGreaterThanOrEqualTo(1);
        await().atMost(Duration.ofSeconds(20)).until(() -> "PUBLISHED".equals(outboxStatus(outbox.getEventId())));
        Integer retryCount = jdbcTemplate.queryForObject(
                "SELECT retry_count FROM execution_outbox_event WHERE event_id = ?", Integer.class, outbox.getEventId());
        assertThat(retryCount).isEqualTo(1);
    }

    private OrderAcceptedMessage accepted(Long orderId, String tradeId, Long memberId, LocalDateTime now) {
        return new OrderAcceptedMessage(orderId, tradeId, memberId, 1L, "005930", "BUY", 10,
                new BigDecimal("70000"), now);
    }

    private void sendOrderAccepted(String eventId, OrderAcceptedMessage message) throws Exception {
        ProducerRecord<String, String> record = new ProducerRecord<>(
                TradingTopics.ORDER_ACCEPTED, String.valueOf(message.orderId()), objectMapper.writeValueAsString(message));
        record.headers().add(TradingTopics.HEADER_EVENT_ID, eventId.getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(record).get();
    }

    private ExecutionOrder findByOrderId(Long orderId) {
        return executionOrderRepository.findAll().stream()
                .filter(o -> o.getOrderId().equals(orderId))
                .findFirst()
                .orElseThrow();
    }

    private String outboxStatus(String eventId) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM execution_outbox_event WHERE event_id = ?", String.class, eventId);
    }

    private Consumer<String, String> consumer(String group) {
        Map<String, Object> props = KafkaTestUtils.consumerProps(group, "false", broker);
        props.put("auto.offset.reset", "earliest");
        return new DefaultKafkaConsumerFactory<>(props, new StringDeserializer(), new StringDeserializer()).createConsumer();
    }
}

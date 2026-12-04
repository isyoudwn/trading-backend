package com.pda.trading_service.order.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pda.common_service.messaging.OrderExpiredMessage;
import com.pda.common_service.messaging.TradeFilledMessage;
import com.pda.common_service.messaging.TradingTopics;
import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** 체결계 이벤트(TRADE_FILLED, ORDER_EXPIRED) 소비. DB 커밋 후 offset이 커밋된다(ack-mode: record). */
@Component
@RequiredArgsConstructor
public class ExecutionEventConsumer {

    private final ObjectMapper objectMapper;
    private final TradeFilledHandler tradeFilledHandler;
    private final OrderExpiredHandler orderExpiredHandler;

    @KafkaListener(topics = TradingTopics.TRADE_FILLED, groupId = "${spring.kafka.consumer.group-id:trading-service}")
    public void consume(ConsumerRecord<String, String> record) throws Exception {
        TradeFilledMessage message = objectMapper.readValue(record.value(), TradeFilledMessage.class);
        tradeFilledHandler.handle(eventId(record), message);
    }

    @KafkaListener(topics = TradingTopics.ORDER_EXPIRED, groupId = "${spring.kafka.consumer.group-id:trading-service}")
    public void consumeExpired(ConsumerRecord<String, String> record) throws Exception {
        OrderExpiredMessage message = objectMapper.readValue(record.value(), OrderExpiredMessage.class);
        orderExpiredHandler.handle(eventId(record), message);
    }

    private static String eventId(ConsumerRecord<String, String> record) {
        Header header = record.headers().lastHeader(TradingTopics.HEADER_EVENT_ID);
        if (header == null) {
            throw new IllegalArgumentException("event_id 헤더 없음. key=" + record.key());
        }
        return new String(header.value(), StandardCharsets.UTF_8);
    }
}

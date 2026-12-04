package com.pda.trading_service.order.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pda.common_service.messaging.TradeFilledMessage;
import com.pda.common_service.messaging.TradingTopics;
import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** TRADE_FILLED 소비. DB 커밋 후 offset이 커밋된다(ack-mode: record). */
@Component
@RequiredArgsConstructor
public class TradeFilledConsumer {

    private final ObjectMapper objectMapper;
    private final TradeFilledHandler tradeFilledHandler;

    @KafkaListener(topics = TradingTopics.TRADE_FILLED, groupId = "${spring.kafka.consumer.group-id:trading-service}")
    public void consume(ConsumerRecord<String, String> record) throws Exception {
        Header header = record.headers().lastHeader(TradingTopics.HEADER_EVENT_ID);
        if (header == null) {
            throw new IllegalArgumentException("event_id 헤더 없음. key=" + record.key());
        }
        String eventId = new String(header.value(), StandardCharsets.UTF_8);
        TradeFilledMessage message = objectMapper.readValue(record.value(), TradeFilledMessage.class);
        tradeFilledHandler.handle(eventId, message);
    }
}

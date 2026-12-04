package com.pda.execution_service.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pda.common_service.messaging.OrderAcceptedMessage;
import com.pda.common_service.messaging.TradingTopics;
import com.pda.execution_service.service.ExecutionOrderReceiver;
import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * ORDER_ACCEPTED 소비. DB 커밋이 끝난 뒤 offset이 커밋되므로(ack-mode: record) 처리 도중 죽으면 다시 받는다.
 * 다시 받아도 event_id/order_id 유니크로 한 번만 반영된다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderAcceptedConsumer {

    private final ObjectMapper objectMapper;
    private final ExecutionOrderReceiver receiver;

    @KafkaListener(topics = TradingTopics.ORDER_ACCEPTED, groupId = "${spring.kafka.consumer.group-id:execution-service}")
    public void consume(ConsumerRecord<String, String> record) throws Exception {
        String eventId = header(record, TradingTopics.HEADER_EVENT_ID);
        if (eventId == null) {
            throw new IllegalArgumentException("event_id 헤더 없음. key=" + record.key());
        }
        OrderAcceptedMessage message = objectMapper.readValue(record.value(), OrderAcceptedMessage.class);
        receiver.receive(eventId, message);
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}

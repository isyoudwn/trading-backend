package com.pda.common_service.outbox;

import com.pda.common_service.messaging.TradingTopics;
import java.nio.charset.StandardCharsets;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.KafkaTemplate;

/**
 * 아웃박스 메시지를 Kafka로 보내고 결과를 아웃박스에 기록한다.
 * producer는 acks=all, enable.idempotence=true로 설정해야 ack가 "브로커에 안전하게 저장됨"을 뜻한다.
 */
@Slf4j
public class OutboxKafkaPublisher {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final OutboxStore outboxStore;

    public OutboxKafkaPublisher(KafkaTemplate<String, String> kafkaTemplate, OutboxStore outboxStore) {
        this.kafkaTemplate = kafkaTemplate;
        this.outboxStore = outboxStore;
    }

    public void publish(OutboxMessage message) {
        ProducerRecord<String, String> record = new ProducerRecord<>(message.topic(), message.messageKey(), message.payload());
        record.headers().add(TradingTopics.HEADER_EVENT_ID, message.eventId().getBytes(StandardCharsets.UTF_8));
        record.headers().add(TradingTopics.HEADER_EVENT_TYPE, message.eventType().getBytes(StandardCharsets.UTF_8));

        try {
            kafkaTemplate.send(record).whenComplete((result, error) -> {
                if (error == null) {
                    outboxStore.markPublished(message.eventId());
                    return;
                }
                onFailure(message, error);
            });
        } catch (Exception e) {
            // send 자체가 실패한 경우(직렬화, 메타데이터 타임아웃 등)
            onFailure(message, e);
        }
    }

    private void onFailure(OutboxMessage message, Throwable error) {
        try {
            boolean failed = outboxStore.markAttemptFailed(message.eventId(), error.getMessage());
            if (failed) {
                log.error("[아웃박스] 발행 최종 실패(FAILED). eventId={}, type={}", message.eventId(), message.eventType(), error);
            } else {
                log.warn("[아웃박스] 발행 실패, 재발행 대기. eventId={}, reason={}", message.eventId(), error.getMessage());
            }
        } catch (Exception e) {
            // 상태 기록도 실패하면 PROCESSING으로 남고, 릴레이가 타임아웃으로 회수한다.
            log.error("[아웃박스] 발행 실패 기록 실패. eventId={}", message.eventId(), e);
        }
    }
}

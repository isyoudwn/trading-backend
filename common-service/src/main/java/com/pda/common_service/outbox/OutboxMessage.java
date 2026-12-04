package com.pda.common_service.outbox;

/** 발행 단위. payload는 JSON 문자열이다. */
public record OutboxMessage(
        String eventId,
        String eventType,
        String topic,
        String messageKey,
        String payload
) {
}

package com.pda.execution_service.domain;

import com.pda.common_service.outbox.OutboxEventBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** 체결계 아웃박스 (TRADE_FILLED). */
@Entity
@Table(
        name = ExecutionOutboxEvent.TABLE,
        indexes = @Index(name = "idx_execution_outbox_status", columnList = "status, last_attempt_at")
)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ExecutionOutboxEvent extends OutboxEventBase {

    public static final String TABLE = "execution_outbox_event";

    public ExecutionOutboxEvent(String eventType, String topic, String messageKey, String payload, LocalDateTime now) {
        super(eventType, topic, messageKey, payload, now);
    }
}

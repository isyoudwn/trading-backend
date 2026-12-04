package com.pda.trading_service.order.outbox;

import com.pda.common_service.outbox.OutboxEventBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** 주문계 아웃박스 (ORDER_ACCEPTED). */
@Entity
@Table(
        name = OrderOutboxEvent.TABLE,
        indexes = @Index(name = "idx_order_outbox_status", columnList = "status, last_attempt_at")
)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OrderOutboxEvent extends OutboxEventBase {

    public static final String TABLE = "order_outbox_event";

    public OrderOutboxEvent(String eventType, String topic, String messageKey, String payload, LocalDateTime now) {
        super(eventType, topic, messageKey, payload, now);
    }
}

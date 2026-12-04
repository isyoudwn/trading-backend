package com.pda.trading_service.order.messaging;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 주문계가 소비한 이벤트 기록(인박스). event_id가 기본키라 같은 이벤트는 한 번만 반영된다.
 */
@Getter
@Entity
@Table(name = "order_inbox")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OrderInboxEvent {

    @Id
    @Column(name = "event_id", length = 36)
    private String eventId;

    @Column(name = "event_type", nullable = false, length = 50)
    private String eventType;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "processed_at", nullable = false)
    private LocalDateTime processedAt;

    public OrderInboxEvent(String eventId, String eventType, Long orderId, LocalDateTime processedAt) {
        this.eventId = eventId;
        this.eventType = eventType;
        this.orderId = orderId;
        this.processedAt = processedAt;
    }
}

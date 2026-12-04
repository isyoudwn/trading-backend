package com.pda.common_service.outbox;

import com.pda.common_service.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.MappedSuperclass;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 트랜잭셔널 아웃박스 행. 서비스마다 이 클래스를 상속해 자기 테이블을 둔다.
 *
 * <p>저장은 엔티티로 하고, 상태 변경은 {@link OutboxStore}의 조건부 UPDATE로만 한다.
 * 늦게 도착한 발행 결과가 이미 바뀐 상태를 덮어쓰지 않게 하기 위해서다.
 */
@Getter
@MappedSuperclass
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public abstract class OutboxEventBase extends BaseEntity {

    public static final int MAX_RETRY_COUNT = 5;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false, unique = true, updatable = false, length = 36)
    private String eventId;

    @Column(name = "event_type", nullable = false, length = 50)
    private String eventType;

    @Column(name = "topic", nullable = false, length = 100)
    private String topic;

    @Column(name = "message_key", nullable = false, length = 100)
    private String messageKey;

    @Lob
    @Column(name = "payload", nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private OutboxStatus status;

    @Column(name = "retry_count", nullable = false)
    private int retryCount;

    @Column(name = "last_attempt_at", nullable = false)
    private LocalDateTime lastAttemptAt;

    @Column(name = "published_at")
    private LocalDateTime publishedAt;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    protected OutboxEventBase(String eventType, String topic, String messageKey, String payload, LocalDateTime now) {
        this.eventId = UUID.randomUUID().toString();
        this.eventType = eventType;
        this.topic = topic;
        this.messageKey = messageKey;
        this.payload = payload;
        this.status = OutboxStatus.PROCESSING;
        this.retryCount = 0;
        this.lastAttemptAt = now;
    }

    public OutboxMessage toMessage() {
        return new OutboxMessage(eventId, eventType, topic, messageKey, payload);
    }
}

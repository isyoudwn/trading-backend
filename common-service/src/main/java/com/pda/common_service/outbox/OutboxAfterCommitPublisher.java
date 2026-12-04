package com.pda.common_service.outbox;

import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 현재 트랜잭션이 실제로 커밋된 뒤에만 발행한다. 롤백되면 발행하지 않는다.
 * 트랜잭션 밖에서 불리면 커밋 여부를 알 수 없으므로 발행하지 않고 릴레이(타임아웃 회수 → 재발행)에 맡긴다.
 */
@Slf4j
public class OutboxAfterCommitPublisher {

    private final OutboxKafkaPublisher publisher;

    public OutboxAfterCommitPublisher(OutboxKafkaPublisher publisher) {
        this.publisher = publisher;
    }

    public void publishAfterCommit(OutboxMessage message) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            log.warn("[아웃박스] 활성 트랜잭션 없이 호출되어 즉시 발행을 건너뜀. eventId={}", message.eventId());
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                publisher.publish(message);
            }
        });
    }
}

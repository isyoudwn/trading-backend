package com.pda.common_service.outbox;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import lombok.extern.slf4j.Slf4j;

/**
 * 재발행 릴레이. 서비스의 스케줄러가 주기적으로 {@link #relay()}를 부른다. 이 메서드에는 트랜잭션을 걸지 않는다.
 * <ol>
 *   <li>ack 없이 타임아웃된 PROCESSING 회수 (트랜잭션 1)</li>
 *   <li>PENDING 선점 → PROCESSING, 커밋 (트랜잭션 2, FOR UPDATE SKIP LOCKED)</li>
 *   <li>트랜잭션 밖에서 발행</li>
 * </ol>
 */
@Slf4j
public class OutboxRelay {

    private final OutboxStore outboxStore;
    private final OutboxKafkaPublisher publisher;
    private final Clock clock;
    private final Duration confirmTimeout;
    private final int batchSize;

    public OutboxRelay(OutboxStore outboxStore, OutboxKafkaPublisher publisher, Clock clock,
                       Duration confirmTimeout, int batchSize) {
        this.outboxStore = outboxStore;
        this.publisher = publisher;
        this.clock = clock;
        this.confirmTimeout = confirmTimeout;
        this.batchSize = batchSize;
    }

    public int relay() {
        try {
            outboxStore.recoverTimedOut(confirmTimeout);
            List<OutboxMessage> claimed = outboxStore.claimPending(batchSize);
            for (OutboxMessage message : claimed) {
                publisher.publish(message);
            }
            if (!claimed.isEmpty()) {
                log.info("[아웃박스] 재발행. count={}", claimed.size());
            }
            return claimed.size();
        } catch (Exception e) {
            log.error("[아웃박스] 재발행 실패", e);
            return 0;
        }
    }

    /** PUBLISHED이고 보관 기간이 지난 행을 지운다. */
    public int cleanup(Duration retention) {
        return outboxStore.deletePublishedBefore(LocalDateTime.now(clock).minus(retention));
    }
}

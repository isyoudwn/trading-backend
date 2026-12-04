package com.pda.execution_service.config;

import com.pda.common_service.outbox.OutboxRelay;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "outbox.relay.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxScheduler {

    private static final Duration RETENTION = Duration.ofDays(7);

    private final OutboxRelay executionOutboxRelay;

    @Scheduled(fixedDelayString = "${outbox.poll-interval:3s}")
    public void relay() {
        executionOutboxRelay.relay();
    }

    @Scheduled(cron = "0 0 4 * * *", zone = "Asia/Seoul")
    public void cleanup() {
        int deleted = executionOutboxRelay.cleanup(RETENTION);
        log.info("[아웃박스] 정리. deleted={}", deleted);
    }
}

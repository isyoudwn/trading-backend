package com.pda.execution_service.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 장중(09:00~15:40)에 확인할 때가 된 주문의 체결을 확인한다.
 * 구 TradeExecutionWorker(10초 간격 10회)와 TradeExecutionCommitScheduler(2분 간격)를 대신한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "execution.check.enabled", havingValue = "true", matchIfMissing = true)
public class ExecutionCheckScheduler {

    private static final LocalTime MARKET_OPEN = LocalTime.of(9, 0);
    private static final LocalTime MARKET_CLOSE = LocalTime.of(15, 40);

    private final ExecutionCheckService executionCheckService;
    private final Clock clock;

    @Value("${execution.check.batch-size:50}")
    private int batchSize;

    @Scheduled(fixedDelayString = "${execution.check.interval:5s}")
    public void checkDueOrders() {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalTime time = now.toLocalTime();
        if (time.isBefore(MARKET_OPEN) || time.isAfter(MARKET_CLOSE)) {
            return;
        }
        executionCheckService.checkDueOrders(now, batchSize);
    }
}

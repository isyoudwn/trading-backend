package com.pda.execution_service.service;

import com.pda.execution_service.domain.ExecutionOrder;
import com.pda.execution_service.domain.ExecutionOrderStatus;
import com.pda.execution_service.repository.ExecutionOrderRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/**
 * 가상 체결. 증권사에 주문하지 않고, 대기 주문을 그 종목의 최신 시세(1분봉 종가)로 전량 체결한다.
 * 물량(호가 잔량)은 보지 않는다. 시세가 아직 없으면 다음 확인 때 다시 본다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExecutionCheckService {

    private final ExecutionOrderRepository executionOrderRepository;
    private final LatestPriceReader latestPriceReader;
    private final ExecutionRecorder executionRecorder;

    /** 확인할 때가 된 주문을 체결한다. 처리한 주문 수를 반환한다. */
    public int checkDueOrders(LocalDateTime now, int limit) {
        int expired = expireStale(now);
        if (expired > 0) {
            log.info("[체결계] 접수일이 지난 미체결 주문 {}건 확인 중단(EXPIRED)", expired);
        }

        List<Long> dueIds = executionOrderRepository.findDueIds(
                ExecutionOrderStatus.WAITING, now, PageRequest.of(0, limit));
        for (Long id : dueIds) {
            try {
                match(id, now);
            } catch (Exception e) {
                log.error("[체결계] 체결 처리 실패. executionOrderId={}", id, e);
            }
        }
        return dueIds.size();
    }

    void match(Long executionOrderId, LocalDateTime now) {
        ExecutionOrder order = executionOrderRepository.findById(executionOrderId).orElseThrow();
        Optional<BigDecimal> price = latestPriceReader.latestPrice(order.getStockCode(), now.toLocalDate());
        if (price.isPresent()) {
            executionRecorder.recordFill(executionOrderId, price.get());
        } else {
            executionRecorder.recordNotFilled(executionOrderId);
        }
    }

    /** 접수일이 지난 대기 주문을 하나씩 만료 처리한다(주문마다 ORDER_EXPIRED 이벤트). */
    public int expireStale(LocalDateTime now) {
        List<Long> staleIds = executionOrderRepository.findIdsAcceptedBefore(
                ExecutionOrderStatus.WAITING, now.toLocalDate().atStartOfDay());
        for (Long id : staleIds) {
            try {
                executionRecorder.recordExpired(id);
            } catch (Exception e) {
                log.error("[체결계] 만료 처리 실패. executionOrderId={}", id, e);
            }
        }
        return staleIds.size();
    }
}

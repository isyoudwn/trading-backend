package com.pda.execution_service.service;

import com.pda.common_service.user.domain.Member;
import com.pda.common_service.user.repository.MemberRepository;
import com.pda.execution_service.domain.ExecutionOrder;
import com.pda.execution_service.domain.ExecutionOrderStatus;
import com.pda.execution_service.kis.KisDailyExecutionClient;
import com.pda.execution_service.kis.KisDailyExecutionClient.KisFill;
import com.pda.execution_service.kis.notice.KisFillNoticeParser;
import com.pda.execution_service.repository.ExecutionOrderRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/**
 * 체결 확인. KIS 호출은 DB 트랜잭션 밖에서 하고, 결과 반영만 {@link ExecutionRecorder}의 트랜잭션에서 한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExecutionCheckService {

    private final ExecutionOrderRepository executionOrderRepository;
    private final MemberRepository memberRepository;
    private final KisDailyExecutionClient kisDailyExecutionClient;
    private final ExecutionRecorder executionRecorder;

    /** 확인할 때가 된 주문을 확인한다. 처리한 주문 수를 반환한다. */
    public int checkDueOrders(LocalDateTime now, int limit) {
        int expired = expireStale(now);
        if (expired > 0) {
            log.info("[체결계] 접수일이 지난 미체결 주문 {}건 확인 중단(EXPIRED)", expired);
        }

        List<Long> dueIds = executionOrderRepository.findDueIds(
                ExecutionOrderStatus.WAITING, now, PageRequest.of(0, limit));
        for (Long id : dueIds) {
            try {
                check(id);
            } catch (Exception e) {
                log.error("[체결계] 체결 확인 실패. executionOrderId={}", id, e);
            }
        }
        return dueIds.size();
    }

    /**
     * 체결통보를 받은 주문을 바로 확인한다. 그 회원의 대기 주문 중 주문번호가 같은 것만 확인하고, 없으면 false.
     */
    public boolean checkByNotice(Long memberId, String orderNo) {
        String target = KisFillNoticeParser.normalizeOrderNo(orderNo);
        for (Long id : executionOrderRepository.findIdsByMemberIdAndStatus(memberId, ExecutionOrderStatus.WAITING)) {
            ExecutionOrder order = executionOrderRepository.findById(id).orElse(null);
            if (order != null && target.equals(KisFillNoticeParser.normalizeOrderNo(order.getTradeId()))) {
                check(id);
                return true;
            }
        }
        return false;
    }

    void check(Long executionOrderId) {
        ExecutionOrder order = executionOrderRepository.findById(executionOrderId).orElseThrow();
        Member member = memberRepository.findById(order.getMemberId()).orElse(null);
        if (member == null) {
            log.warn("[체결계] 회원({}) 없음 → 다음에 다시 확인. orderId={}", order.getMemberId(), order.getOrderId());
            executionRecorder.recordNotFilled(executionOrderId);
            return;
        }

        Optional<KisFill> fill = kisDailyExecutionClient.findFullFill(
                member, order.acceptedDate(), order.getStockCode(), order.getTradeId());

        if (fill.isPresent()) {
            executionRecorder.recordFill(executionOrderId, fill.get());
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

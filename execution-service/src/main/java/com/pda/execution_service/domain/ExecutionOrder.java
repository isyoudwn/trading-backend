package com.pda.execution_service.domain;

import com.pda.common_service.BaseEntity;
import com.pda.common_service.messaging.OrderAcceptedMessage;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 체결계가 받은 주문 (ORDER_ACCEPTED 인박스 겸 가상 체결 대기열).
 * 예전에는 메모리 큐(TradeExecutionQueue)라서 재시작하면 사라졌다.
 */
@Getter
@Entity
@Table(
        name = "execution_order",
        indexes = @Index(name = "idx_execution_order_due", columnList = "status, next_check_at")
)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ExecutionOrder extends BaseEntity {

    /** 이 횟수까지는 짧은 간격, 그 뒤로는 긴 간격으로 확인한다. (구 워커 10초×10회 → 스케줄러 2분) */
    static final int FAST_CHECK_LIMIT = 10;
    static final Duration FAST_CHECK_INTERVAL = Duration.ofSeconds(10);
    static final Duration SLOW_CHECK_INTERVAL = Duration.ofMinutes(2);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** ORDER_ACCEPTED 이벤트 id. 중복 수신 판별 키. */
    @Column(name = "event_id", nullable = false, unique = true, length = 36)
    private String eventId;

    /** stock_order.id */
    @Column(name = "order_id", nullable = false, unique = true)
    private Long orderId;

    /** 주문번호 (ORD-{주문 id}) */
    @Column(name = "trade_id", nullable = false, length = 30)
    private String tradeId;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @Column(name = "strategy_id")
    private Long strategyId;

    @Column(name = "stock_code", nullable = false, length = 20)
    private String stockCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "trade_side", nullable = false, length = 10)
    private TradeSide tradeSide;

    @Column(name = "order_quantity", nullable = false)
    private Integer orderQuantity;

    @Column(name = "order_price", precision = 19, scale = 4)
    private BigDecimal orderPrice;

    @Column(name = "accepted_at", nullable = false)
    private LocalDateTime acceptedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ExecutionOrderStatus status;

    @Column(name = "check_count", nullable = false)
    private int checkCount;

    @Column(name = "next_check_at", nullable = false)
    private LocalDateTime nextCheckAt;

    public static ExecutionOrder receive(String eventId, OrderAcceptedMessage message, LocalDateTime now) {
        ExecutionOrder order = new ExecutionOrder();
        order.eventId = eventId;
        order.orderId = message.orderId();
        order.tradeId = message.tradeId();
        order.memberId = message.memberId();
        order.strategyId = message.strategyId();
        order.stockCode = message.stockCode();
        order.tradeSide = TradeSide.valueOf(message.tradeSide());
        order.orderQuantity = message.orderQuantity();
        order.orderPrice = message.orderPrice();
        order.acceptedAt = message.acceptedAt() != null ? message.acceptedAt() : now;
        order.status = ExecutionOrderStatus.WAITING;
        order.checkCount = 0;
        order.nextCheckAt = now;
        return order;
    }

    public LocalDate acceptedDate() {
        return acceptedAt.toLocalDate();
    }

    /** 아직 체결되지 않았다. 다음 확인 시각을 정한다. */
    public void scheduleNextCheck(LocalDateTime now) {
        checkCount++;
        nextCheckAt = now.plus(checkCount < FAST_CHECK_LIMIT ? FAST_CHECK_INTERVAL : SLOW_CHECK_INTERVAL);
    }

    public void markFilled() {
        status = ExecutionOrderStatus.FILLED;
    }

    public void markExpired() {
        status = ExecutionOrderStatus.EXPIRED;
    }
}

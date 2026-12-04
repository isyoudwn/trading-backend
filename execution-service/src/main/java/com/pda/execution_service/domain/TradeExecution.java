package com.pda.execution_service.domain;

import com.pda.common_service.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 체결 내역. 이 테이블의 쓰기는 체결계만 한다. (trading-service는 읽기 전용으로 매핑)
 * 기존 trade_execution 스키마를 그대로 쓴다. 주문당 1행(stock_order_id 유니크)이라 부분체결은 아직 표현하지 못한다.
 */
@Getter
@Entity
@Table(name = "trade_execution")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TradeExecution extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "stock_order_id", nullable = false, unique = true)
    private Long stockOrderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "trade_execution_type", nullable = false)
    private TradeSide tradeSide;

    @Column(name = "trade_execution_quantity", nullable = false)
    private Integer quantity;

    @Column(name = "trade_execution_price", precision = 19, scale = 4, nullable = false)
    private BigDecimal price;

    @Enumerated(EnumType.STRING)
    @Column(name = "trade_execution_status", nullable = false)
    private TradeExecutionStatus status;

    @Column(name = "execution_time")
    private LocalDateTime executionTime;

    /** 종목 코드 (stock.code) */
    @Column(name = "code")
    private String stockCode;

    public static TradeExecution filled(ExecutionOrder order, int filledQuantity, double avgPrice, LocalDateTime now) {
        TradeExecution execution = new TradeExecution();
        execution.stockOrderId = order.getOrderId();
        execution.tradeSide = order.getTradeSide();
        execution.quantity = filledQuantity;
        execution.price = BigDecimal.valueOf(avgPrice);
        execution.status = TradeExecutionStatus.FILLED;
        execution.executionTime = now;
        execution.stockCode = order.getStockCode();
        return execution;
    }
}

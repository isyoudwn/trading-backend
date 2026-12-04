package com.pda.trading_service.account.domain;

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
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

/**
 * 계좌 원장. INSERT만 한다(append-only). 잔고 = 이 계좌 원장의 변화량 합계.
 *
 * <p>{@code source_key}가 유니크라 같은 원인(주문 예약, 체결 이벤트, 입금 요청)이 두 번 반영되지 않는다.
 */
@Getter
@Entity
@Immutable
@Table(
        name = "account_ledger",
        indexes = {
                @Index(name = "idx_ledger_account", columnList = "account_id, id"),
                @Index(name = "idx_ledger_order", columnList = "order_id")
        }
)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AccountLedger {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private Long accountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", nullable = false, length = 30, updatable = false)
    private LedgerEntryType entryType;

    @Column(name = "source_key", nullable = false, unique = true, length = 100, updatable = false)
    private String sourceKey;

    @Column(name = "order_id", updatable = false)
    private Long orderId;

    @Column(name = "stock_code", length = 20, updatable = false)
    private String stockCode;

    @Column(name = "cash_delta", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal cashDelta;

    @Column(name = "reserved_cash_delta", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal reservedCashDelta;

    @Column(name = "quantity_delta", nullable = false, updatable = false)
    private long quantityDelta;

    @Column(name = "reserved_quantity_delta", nullable = false, updatable = false)
    private long reservedQuantityDelta;

    /** 반영 후 예수금 */
    @Column(name = "cash_balance_after", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal cashBalanceAfter;

    /** 반영 후 묶인 금액 */
    @Column(name = "reserved_cash_after", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal reservedCashAfter;

    /** 반영 후 해당 종목 보유 수량 (종목과 무관한 전표는 null) */
    @Column(name = "quantity_after", updatable = false)
    private Long quantityAfter;

    @Column(name = "memo", length = 200, updatable = false)
    private String memo;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Builder
    private AccountLedger(Long accountId, LedgerEntryType entryType, String sourceKey, Long orderId, String stockCode,
                          BigDecimal cashDelta, BigDecimal reservedCashDelta, long quantityDelta,
                          long reservedQuantityDelta, BigDecimal cashBalanceAfter, BigDecimal reservedCashAfter,
                          Long quantityAfter, String memo, LocalDateTime createdAt) {
        this.accountId = accountId;
        this.entryType = entryType;
        this.sourceKey = sourceKey;
        this.orderId = orderId;
        this.stockCode = stockCode;
        this.cashDelta = cashDelta == null ? BigDecimal.ZERO : cashDelta;
        this.reservedCashDelta = reservedCashDelta == null ? BigDecimal.ZERO : reservedCashDelta;
        this.quantityDelta = quantityDelta;
        this.reservedQuantityDelta = reservedQuantityDelta;
        this.cashBalanceAfter = cashBalanceAfter;
        this.reservedCashAfter = reservedCashAfter;
        this.quantityAfter = quantityAfter;
        this.memo = memo;
        this.createdAt = createdAt;
    }

    public static String orderReserveKey(Long orderId) {
        return "ORDER:" + orderId + ":RESERVE";
    }

    public static String orderReleaseKey(Long orderId) {
        return "ORDER:" + orderId + ":RELEASE";
    }

    public static String eventKey(String eventId) {
        return "EVENT:" + eventId;
    }
}

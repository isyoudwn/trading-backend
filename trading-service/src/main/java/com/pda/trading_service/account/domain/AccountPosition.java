package com.pda.trading_service.account.domain;

import com.pda.common_service.BaseEntity;
import com.pda.common_service.exception.OrderException;
import com.pda.common_service.response.ResponseMessage;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.math.RoundingMode;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 보유 종목. (계좌, 종목)당 1행으로 회원 전체 단위로 관리한다. */
@Getter
@Entity
@Table(
        name = "account_position",
        uniqueConstraints = @UniqueConstraint(name = "uk_account_position", columnNames = {"account_id", "stock_code"})
)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AccountPosition extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(name = "stock_code", nullable = false, length = 20)
    private String stockCode;

    @Column(name = "quantity", nullable = false)
    private long quantity;

    /** 체결 전 매도 주문에 묶인 수량 */
    @Column(name = "reserved_quantity", nullable = false)
    private long reservedQuantity;

    @Column(name = "avg_buy_price", nullable = false, precision = 19, scale = 4)
    private BigDecimal avgBuyPrice;

    private AccountPosition(Long accountId, String stockCode) {
        this.accountId = accountId;
        this.stockCode = stockCode;
        this.quantity = 0;
        this.reservedQuantity = 0;
        this.avgBuyPrice = BigDecimal.ZERO;
    }

    public static AccountPosition empty(Long accountId, String stockCode) {
        return new AccountPosition(accountId, stockCode);
    }

    public long availableQuantity() {
        return quantity - reservedQuantity;
    }

    public void reserve(long qty) {
        if (qty <= 0 || availableQuantity() < qty) {
            throw new OrderException(ResponseMessage.STOCK_QUANTITY_DEFICIENT);
        }
        reservedQuantity += qty;
    }

    public void release(long qty) {
        reservedQuantity -= Math.min(qty, reservedQuantity);
    }

    /** 매수 체결(또는 개시): 수량을 더하고 평균 매수가를 갱신한다. */
    public void add(long qty, BigDecimal price) {
        BigDecimal totalCost = avgBuyPrice.multiply(BigDecimal.valueOf(quantity))
                .add(price.multiply(BigDecimal.valueOf(qty)));
        quantity += qty;
        avgBuyPrice = quantity == 0 ? BigDecimal.ZERO
                : totalCost.divide(BigDecimal.valueOf(quantity), 4, RoundingMode.HALF_UP);
    }

    /** 매도 체결: 묶어 둔 수량을 풀고 체결 수량을 뺀다. */
    public void settleSell(long reservedQty, long filledQty) {
        release(reservedQty);
        quantity -= filledQty;
        if (quantity == 0) {
            avgBuyPrice = BigDecimal.ZERO;
        }
    }
}

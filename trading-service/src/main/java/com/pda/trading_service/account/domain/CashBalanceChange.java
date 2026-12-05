package com.pda.trading_service.account.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

/** 현금 분개 라인. 전표 하나에서 바뀐 현금 항목마다 한 줄을 INSERT만 한다. */
@Getter
@Entity
@Immutable
@Table(
        name = "cash_balance_change",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_cash_balance_change_posting_bucket",
                columnNames = {"posting_id", "cash_bucket"}
        )
)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CashBalanceChange {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "posting_id", nullable = false, updatable = false)
    private AccountPosting posting;

    @Enumerated(EnumType.STRING)
    @Column(name = "cash_bucket", nullable = false, length = 30, updatable = false)
    private CashBucket cashBucket;

    @Column(name = "amount_before", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal amountBefore;

    @Column(name = "delta_amount", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal deltaAmount;

    @Column(name = "amount_after", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal amountAfter;

    private CashBalanceChange(AccountPosting posting, CashBucket cashBucket, BigDecimal amountBefore,
                              BigDecimal amountAfter) {
        this.posting = posting;
        this.cashBucket = cashBucket;
        this.amountBefore = amountBefore;
        this.amountAfter = amountAfter;
        this.deltaAmount = amountAfter.subtract(amountBefore);
    }

    public static CashBalanceChange create(AccountPosting posting, CashBucket cashBucket, BigDecimal amountBefore,
                                           BigDecimal amountAfter) {
        return new CashBalanceChange(posting, cashBucket, amountBefore, amountAfter);
    }
}

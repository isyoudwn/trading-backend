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

/** 종목 분개 라인. 전표 하나에서 바뀐 (종목, 수량 항목)마다 한 줄을 INSERT만 한다. */
@Getter
@Entity
@Immutable
@Table(
        name = "stock_position_change",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_stock_position_change_posting_stock_bucket",
                columnNames = {"posting_id", "stock_code", "position_bucket"}
        )
)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StockPositionChange {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "posting_id", nullable = false, updatable = false)
    private AccountPosting posting;

    @Column(name = "stock_code", nullable = false, length = 20, updatable = false)
    private String stockCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "position_bucket", nullable = false, length = 30, updatable = false)
    private PositionBucket positionBucket;

    @Column(name = "quantity_before", nullable = false, updatable = false)
    private long quantityBefore;

    @Column(name = "delta_quantity", nullable = false, updatable = false)
    private long deltaQuantity;

    @Column(name = "quantity_after", nullable = false, updatable = false)
    private long quantityAfter;

    @Column(name = "avg_buy_price_before", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal avgBuyPriceBefore;

    @Column(name = "avg_buy_price_after", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal avgBuyPriceAfter;

    private StockPositionChange(AccountPosting posting, String stockCode, PositionBucket positionBucket,
                                long quantityBefore, long quantityAfter, BigDecimal avgBuyPriceBefore,
                                BigDecimal avgBuyPriceAfter) {
        this.posting = posting;
        this.stockCode = stockCode;
        this.positionBucket = positionBucket;
        this.quantityBefore = quantityBefore;
        this.deltaQuantity = quantityAfter - quantityBefore;
        this.quantityAfter = quantityAfter;
        this.avgBuyPriceBefore = avgBuyPriceBefore;
        this.avgBuyPriceAfter = avgBuyPriceAfter;
    }

    public static StockPositionChange create(AccountPosting posting, String stockCode, PositionBucket positionBucket,
                                             long quantityBefore, long quantityAfter, BigDecimal avgBuyPriceBefore,
                                             BigDecimal avgBuyPriceAfter) {
        return new StockPositionChange(posting, stockCode, positionBucket, quantityBefore, quantityAfter,
                avgBuyPriceBefore, avgBuyPriceAfter);
    }
}

package com.pda.trading_service.strategy.domain;

import com.pda.common_service.BaseEntity;
import com.pda.common_service.stock.Stock;
import com.pda.common_service.stock.dto.StockInfo;
import com.pda.common_service.user.domain.Member;
import com.pda.trading_service.strategy.domain.dto.SimpleStrategy;
import com.pda.trading_service.strategy.domain.dto.StrategyDto;
import com.pda.trading_service.strategy.domain.dto.StrategyMetaDto;
import com.pda.trading_service.strategy.domain.dto.StrategyWithMemberDto;
import jakarta.persistence.CascadeType;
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
import jakarta.persistence.OneToOne;
import java.math.BigDecimal;
import java.math.RoundingMode;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Strategy extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "code")
    private Stock stock;

    @OneToOne(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "strategy_profit_summary_id")
    private StrategyProfitSummary strategyProfitSummary;

    @Column(length = 100)
    private String strategyName;

    @Enumerated(value = EnumType.STRING)
    private StrategyActivatedStatus strategyActivatedStatus;

    @Enumerated(value = EnumType.STRING)
    private StrategyExistedStatus strategyExistedStatus;

    @ManyToOne(fetch = FetchType.LAZY)
    private Member member;

    public static Strategy create(Stock stock, Member member, String strategyName) {
        return Strategy.builder()
                .member(member)
                .strategyName(strategyName)
                .stock(stock)
                .strategyActivatedStatus(StrategyActivatedStatus.PENDING)
                .strategyExistedStatus(StrategyExistedStatus.EXISTED)
                .strategyProfitSummary(StrategyProfitSummary.create())
                .build();
    }

    public void update(
            Stock stock,
            String strategyName,
            StrategyActivatedStatus strategyActivatedStatus,
            StrategyExistedStatus strategyExistedStatus,
            StrategyProfitSummary strategyProfitSummary
    ) {
        this.stock = stock;
        this.strategyName = strategyName;
        this.strategyActivatedStatus = strategyActivatedStatus;
        this.strategyExistedStatus = strategyExistedStatus;
        this.strategyProfitSummary = strategyProfitSummary;
    }

    public StrategyDto toDto(StockInfo stockInfo, BigDecimal profitAmount) {
        BigDecimal profitRatePercent = strategyProfitSummary
                .getStrategyProfitSummaryProfitRate()
                .multiply(BigDecimal.valueOf(100))
                .setScale(2, RoundingMode.HALF_UP);

        return new StrategyDto(
                id,
                stockInfo,
                strategyName,
                strategyActivatedStatus,
                profitRatePercent,
                profitAmount,
                strategyProfitSummary.getStrategyProfitSummaryAvgBuyPrice(),
                strategyProfitSummary.getStrategyProfitSummaryCurrentPrice()
        );
    }

    public SimpleStrategy toSimpleStrategyDto() {
        return new SimpleStrategy(id, strategyName, strategyActivatedStatus);
    }

    public StrategyMetaDto toStrategyMetaDto() {
        return new StrategyMetaDto(stock.getCode(), strategyName);
    }

    public StrategyWithMemberDto tostrategyWithMemberDto() {
        return new StrategyWithMemberDto(
                toStrategyMetaDto(), member.toDto()
        );
    }
}

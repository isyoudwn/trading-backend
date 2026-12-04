package com.pda.trading_service.strategy.scheduler;


import com.pda.trading_service.strategy.domain.Strategy;
import com.pda.trading_service.strategy.domain.StrategyProfitSummary;
import com.pda.trading_service.execution.domain.TradeExecution;
import com.pda.trading_service.strategy.repository.jpa.StrategyRepository;
import com.pda.trading_service.strategy.repository.jpa.StrategyProfitSummaryRepository;
import com.pda.trading_service.account.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class StrategyCumulativeProfitCalculator {

    private final StrategyRepository strategyRepository;
    private final TransactionRepository transactionRepository;
    private final StrategyProfitSummaryRepository strategyProfitSummaryRepository;

    /**
     * 체결 이벤트 기반 — 단일 전략의 누적 수익률 갱신
     */
    @Transactional
    public void updateCumulativeProfit(Long strategyId) {
        Strategy strategy = strategyRepository.findById(strategyId)
                .orElseThrow(() -> new IllegalArgumentException("해당 ID의 전략이 존재하지 않습니다: " + strategyId));

        List<TradeExecution> transactions = transactionRepository.findAllByStockOrderStrategy(strategyId);
        if (transactions.isEmpty()) {
            log.warn("[SKIP] 전략 {} 거래내역 없음", strategyId);
            return;
        }

        BigDecimal totalInvested = BigDecimal.ZERO;
        BigDecimal totalReturned = BigDecimal.ZERO;
        int totalQty = 0;

        for (TradeExecution tx : transactions) {
            BigDecimal price = tx.getPrice();
            int qty = tx.getQuantity();

            switch (tx.getTradeSide()) {
                case BUY -> {
                    totalInvested = totalInvested.add(price.multiply(BigDecimal.valueOf(qty)));
                    totalQty += qty;
                }
                case SELL -> {
                    totalReturned = totalReturned.add(price.multiply(BigDecimal.valueOf(qty)));
                    totalQty -= qty;
                }
            }
        }

        // 평가금액 = 현재가 * 보유수량
        BigDecimal currentPrice = strategy.getStrategyProfitSummary().getStrategyProfitSummaryCurrentPrice();
        BigDecimal marketValue = currentPrice.multiply(BigDecimal.valueOf(totalQty));
        BigDecimal totalPnL = totalReturned.add(marketValue).subtract(totalInvested);

        // 누적 수익률 계산
        BigDecimal cumulativeReturn = totalInvested.compareTo(BigDecimal.ZERO) > 0
                ? totalPnL.divide(totalInvested, 4, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(100))
                : BigDecimal.ZERO;

        // Summary 갱신 (변경감지)
        StrategyProfitSummary summary = strategy.getStrategyProfitSummary();
        summary.updateProfitSummary(
                summary.getStrategyProfitSummaryAvgBuyPrice(),
                summary.getStrategyProfitSummaryCurrentPrice(),
                cumulativeReturn.setScale(2, RoundingMode.HALF_UP)
        );

        strategyProfitSummaryRepository.save(summary);

        log.info("[Event] 전략 {} 누적 수익률 업데이트 완료 | 수익률: {}% | 손익: {}",
                strategyId, cumulativeReturn, totalPnL);
    }
}

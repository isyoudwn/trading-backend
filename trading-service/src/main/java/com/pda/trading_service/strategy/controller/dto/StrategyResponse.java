package com.pda.trading_service.strategy.controller.dto;

import com.pda.common_service.stock.dto.StockInfo;
import com.pda.trading_service.strategy.domain.dto.SimpleStrategy;
import com.pda.trading_service.strategy.domain.dto.StrategyDto;
import com.pda.trading_service.strategy.domain.dto.StrategySummaryDto;
import com.pda.trading_service.strategy.domain.mongodb.CustomStrategy;
import com.pda.trading_service.strategy.service.dto.ProfitPoint;
import java.math.BigDecimal;
import java.util.List;

public class StrategyResponse {
    public record ReadStrategies(
            List<StrategyDto> items
    ) {
    }

    public record ReadStrategy(
            StockInfo stockInfo,
            SimpleStrategy strategyInfo,
            ProfitDto strategyProfit,
            CustomStrategy strategyTemplate,
            ProfitSeries profitSeries,
            StrategySummaryDto strategySummary,
            String code
    ) {
    }

    public record ProfitDto(
            BigDecimal allProfit,
            BigDecimal weekProfit
    ) {
    }

    public record ProfitSeries(
            List<ProfitPoint> oneMonth,
            List<ProfitPoint> threeMonth,
            List<ProfitPoint> sixMonth,
            List<ProfitPoint> oneYear,
            List<ProfitPoint> all
    ) {
    }
}

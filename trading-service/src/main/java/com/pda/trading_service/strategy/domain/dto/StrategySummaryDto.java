package com.pda.trading_service.strategy.domain.dto;

public record StrategySummaryDto(
        String summaryOverview,
        String summaryCondition,
        String summaryRisk
) {
}

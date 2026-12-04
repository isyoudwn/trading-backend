package com.pda.trading_service.order.domain;

public enum OrderStatus {
    PENDING,
    CREATED,
    FILLED,
    PARTIALLY_FILLED,
    CANCELLED,
    FAIL
}

package com.pda.trading_service.order.domain;

public enum OrderStatus {
    PENDING,
    CREATED,
    FILLED,
    PARTIALLY_FILLED,
    CANCELLED,
    /** 접수일 안에 체결되지 않아 체결계가 확인을 멈춤 */
    EXPIRED,
    FAIL
}

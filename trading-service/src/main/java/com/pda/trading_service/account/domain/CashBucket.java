package com.pda.trading_service.account.domain;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 현금 분개 라인이 바꾸는 잔고 항목 */
@Getter
@RequiredArgsConstructor
public enum CashBucket {
    CASH_BALANCE("예수금"),
    RESERVED_CASH("매수 주문에 묶인 금액");

    private final String description;
}

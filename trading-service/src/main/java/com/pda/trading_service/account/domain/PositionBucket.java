package com.pda.trading_service.account.domain;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 종목 분개 라인이 바꾸는 잔고 항목 */
@Getter
@RequiredArgsConstructor
public enum PositionBucket {
    HOLDING_QUANTITY("보유 수량"),
    RESERVED_QUANTITY("매도 주문에 묶인 수량");

    private final String description;
}

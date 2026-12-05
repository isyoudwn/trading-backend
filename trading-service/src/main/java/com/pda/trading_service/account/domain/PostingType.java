package com.pda.trading_service.account.domain;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 전표 종류. 이벤트 하나가 전표 하나가 된다. */
@Getter
@RequiredArgsConstructor
public enum PostingType {
    OPENING_CASH("계좌 개시 예수금 (KIS 잔고를 한 번 읽어 옴)"),
    OPENING_POSITION("계좌 개시 보유 종목"),
    DEPOSIT("입금"),
    BUY_RESERVE("매수 주문 → 금액 묶음"),
    BUY_RELEASE("매수 주문 거부·만료 → 묶은 금액 해제"),
    BUY_FILL("매수 체결 → 묶음 해제 + 예수금 차감 + 수량 증가"),
    SELL_RESERVE("매도 주문 → 수량 묶음"),
    SELL_RELEASE("매도 주문 거부·만료 → 묶은 수량 해제"),
    SELL_FILL("매도 체결 → 묶음 해제 + 수량 차감 + 예수금 증가");

    private final String description;
}

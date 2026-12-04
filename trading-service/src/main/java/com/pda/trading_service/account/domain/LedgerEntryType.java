package com.pda.trading_service.account.domain;

public enum LedgerEntryType {
    /** 계좌 개시 (KIS 잔고를 한 번 읽어 옴) */
    OPENING_CASH,
    OPENING_POSITION,
    DEPOSIT,
    /** 매수 주문 생성 → 금액 묶음 */
    BUY_RESERVE,
    /** 매수 주문 실패·만료 → 묶음 해제 */
    BUY_RELEASE,
    /** 매수 체결 → 묶음 해제 + 예수금 차감 + 수량 증가 */
    BUY_FILL,
    SELL_RESERVE,
    SELL_RELEASE,
    /** 매도 체결 → 묶음 해제 + 수량 차감 + 예수금 증가 */
    SELL_FILL
}

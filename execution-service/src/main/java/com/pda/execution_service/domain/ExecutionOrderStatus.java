package com.pda.execution_service.domain;

public enum ExecutionOrderStatus {
    /** 체결 확인 대기 */
    WAITING,
    /** 전량 체결 확인, TRADE_FILLED 이벤트 기록 완료 */
    FILLED,
    /** 접수일이 지나도록 전량 체결되지 않아 확인을 멈춤 */
    EXPIRED
}

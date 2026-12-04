package com.pda.common_service.messaging;

/**
 * 주문계(trading-service) ↔ 체결계(execution-service) 사이 Kafka 토픽.
 * 메시지 key는 모두 주문 id(stock_order.id)라서 한 주문의 이벤트는 같은 파티션에서 순서대로 처리된다.
 */
public final class TradingTopics {

    /** 주문계 → 체결계: KIS가 주문을 접수했다. */
    public static final String ORDER_ACCEPTED = "trading.order.accepted";

    /** 체결계 → 주문계: 주문이 체결됐다. */
    public static final String TRADE_FILLED = "trading.trade.filled";

    /** 체결계 → 주문계: 접수일 안에 체결되지 않아 체결 확인을 멈췄다. 주문계는 묶은 돈·주식을 푼다. */
    public static final String ORDER_EXPIRED = "trading.order.expired";

    /** 메시지 헤더 이름. event_id는 재발행해도 바뀌지 않으며 소비 측 중복 판별 키다. */
    public static final String HEADER_EVENT_ID = "event_id";
    public static final String HEADER_EVENT_TYPE = "event_type";

    private TradingTopics() {
    }
}

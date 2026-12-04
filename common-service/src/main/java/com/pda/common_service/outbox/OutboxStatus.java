package com.pda.common_service.outbox;

/**
 * <pre>
 * 저장             → PROCESSING (커밋 직후 바로 발행하므로 처음부터 응답 대기)
 * broker ack       → PROCESSING/PENDING → PUBLISHED
 * 발행 실패        → PROCESSING → PENDING (retry_count >= 한도면 FAILED)
 * ack 없이 타임아웃 → PROCESSING → PENDING (retry_count >= 한도면 FAILED)   [릴레이]
 * 재발행           → PENDING → PROCESSING (retry_count + 1)               [릴레이]
 * </pre>
 */
public enum OutboxStatus {
    PROCESSING,
    PENDING,
    PUBLISHED,
    FAILED
}

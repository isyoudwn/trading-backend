package com.pda.common_service.outbox;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 아웃박스 상태 변경. 모든 변경은 현재 상태를 조건으로 거는 UPDATE라서 순서가 뒤섞여 도착해도 안전하다.
 * 메서드마다 독립 트랜잭션이며 메시지 발행은 하지 않는다.
 */
@Slf4j
public class OutboxStore {

    private static final Pattern TABLE_NAME = Pattern.compile("[a-z_]+");

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final String table;

    public OutboxStore(JdbcTemplate jdbcTemplate, TransactionTemplate transactionTemplate, Clock clock, String table) {
        if (!TABLE_NAME.matcher(table).matches()) {
            throw new IllegalArgumentException("잘못된 아웃박스 테이블 이름: " + table);
        }
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.table = table;
    }

    /** broker ack. PROCESSING이든 PENDING이든 실제로 전달됐으므로 PUBLISHED로 바꾼다. */
    public void markPublished(String eventId) {
        LocalDateTime now = now();
        jdbcTemplate.update("UPDATE " + table
                        + " SET status = 'PUBLISHED', published_at = ?, failure_reason = NULL, updated_at = ?"
                        + " WHERE event_id = ? AND status IN ('PROCESSING', 'PENDING')",
                now, now, eventId);
    }

    /** 발행 실패. PROCESSING일 때만 PENDING(한도 초과면 FAILED)으로 되돌린다. FAILED가 됐으면 true. */
    public boolean markAttemptFailed(String eventId, String reason) {
        LocalDateTime now = now();
        jdbcTemplate.update("UPDATE " + table
                        + " SET status = CASE WHEN retry_count >= ? THEN 'FAILED' ELSE 'PENDING' END,"
                        + " failure_reason = ?, updated_at = ?"
                        + " WHERE event_id = ? AND status = 'PROCESSING'",
                OutboxEventBase.MAX_RETRY_COUNT, truncate(reason), now, eventId);
        String status = jdbcTemplate.queryForObject(
                "SELECT status FROM " + table + " WHERE event_id = ?", String.class, eventId);
        return OutboxStatus.FAILED.name().equals(status);
    }

    /** ack 없이 오래된 PROCESSING을 PENDING/FAILED로 되돌린다. 되돌린 행 수를 반환한다. */
    public int recoverTimedOut(Duration confirmTimeout) {
        LocalDateTime now = now();
        LocalDateTime threshold = now.minus(confirmTimeout);
        List<String> exhausted = jdbcTemplate.queryForList("SELECT event_id FROM " + table
                        + " WHERE status = 'PROCESSING' AND last_attempt_at < ? AND retry_count >= ?",
                String.class, threshold, OutboxEventBase.MAX_RETRY_COUNT);
        int recovered = jdbcTemplate.update("UPDATE " + table
                        + " SET status = CASE WHEN retry_count >= ? THEN 'FAILED' ELSE 'PENDING' END,"
                        + " failure_reason = 'broker ack timeout', updated_at = ?"
                        + " WHERE status = 'PROCESSING' AND last_attempt_at < ?",
                OutboxEventBase.MAX_RETRY_COUNT, now, threshold);
        for (String eventId : exhausted) {
            log.error("[아웃박스] 발행 최종 실패(FAILED). table={}, eventId={}, reason=broker ack timeout", table, eventId);
        }
        return recovered;
    }

    /** PENDING을 잠그고 PROCESSING으로 바꾼 뒤 커밋한다. 발행은 호출자가 트랜잭션 밖에서 한다. */
    public List<OutboxMessage> claimPending(int limit) {
        return transactionTemplate.execute(status -> {
            List<OutboxMessage> pending = jdbcTemplate.query("SELECT id, event_id, event_type, topic, message_key, payload"
                            + " FROM " + table + " WHERE status = 'PENDING' ORDER BY id LIMIT ? FOR UPDATE SKIP LOCKED",
                    (rs, i) -> new OutboxMessage(rs.getString("event_id"), rs.getString("event_type"),
                            rs.getString("topic"), rs.getString("message_key"), rs.getString("payload")),
                    limit);
            LocalDateTime now = now();
            for (OutboxMessage message : pending) {
                jdbcTemplate.update("UPDATE " + table
                                + " SET status = 'PROCESSING', retry_count = retry_count + 1, last_attempt_at = ?, updated_at = ?"
                                + " WHERE event_id = ? AND status = 'PENDING'",
                        now, now, message.eventId());
            }
            return pending;
        });
    }

    /** 보관 기간이 지난 PUBLISHED 행을 지운다. */
    public int deletePublishedBefore(LocalDateTime threshold) {
        return jdbcTemplate.update("DELETE FROM " + table + " WHERE status = 'PUBLISHED' AND published_at < ?", threshold);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private static String truncate(String reason) {
        if (reason == null) {
            return null;
        }
        return reason.length() <= 500 ? reason : reason.substring(0, 500);
    }
}

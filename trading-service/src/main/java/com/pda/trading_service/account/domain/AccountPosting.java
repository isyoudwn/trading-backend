package com.pda.trading_service.account.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

/**
 * 전표(헤더). 잔고를 바꾸는 이벤트 하나당 한 건을 INSERT만 한다.
 *
 * <p>실제 잔고 변화는 이 전표 아래 분개 라인({@link CashBalanceChange}, {@link StockPositionChange})에 남는다.
 * {@code source_key}가 유니크라 같은 원인(주문 예약, 체결 이벤트, 입금 요청)이 두 번 반영되지 않는다.
 */
@Getter
@Entity
@Immutable
@Table(
        name = "account_posting",
        indexes = {
                @Index(name = "idx_posting_account", columnList = "account_id, id"),
                @Index(name = "idx_posting_order", columnList = "order_id")
        }
)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AccountPosting {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private Long accountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "posting_type", nullable = false, length = 30, updatable = false)
    private PostingType postingType;

    @Column(name = "source_key", nullable = false, unique = true, length = 100, updatable = false)
    private String sourceKey;

    @Column(name = "order_id", updatable = false)
    private Long orderId;

    @Column(name = "stock_code", length = 20, updatable = false)
    private String stockCode;

    @Column(name = "memo", length = 200, updatable = false)
    private String memo;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    private AccountPosting(Long accountId, PostingType postingType, String sourceKey, Long orderId, String stockCode,
                           String memo, LocalDateTime createdAt) {
        this.accountId = accountId;
        this.postingType = postingType;
        this.sourceKey = sourceKey;
        this.orderId = orderId;
        this.stockCode = stockCode;
        this.memo = memo;
        this.createdAt = createdAt;
    }

    public static AccountPosting create(Long accountId, PostingType postingType, String sourceKey, Long orderId,
                                        String stockCode, String memo, LocalDateTime createdAt) {
        return new AccountPosting(accountId, postingType, sourceKey, orderId, stockCode, memo, createdAt);
    }

    public static String orderReserveKey(Long orderId) {
        return "ORDER:" + orderId + ":RESERVE";
    }

    public static String orderReleaseKey(Long orderId) {
        return "ORDER:" + orderId + ":RELEASE";
    }

    public static String eventKey(String eventId) {
        return "EVENT:" + eventId;
    }
}

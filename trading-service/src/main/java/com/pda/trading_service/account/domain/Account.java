package com.pda.trading_service.account.domain;

import com.pda.common_service.BaseEntity;
import com.pda.common_service.exception.OrderException;
import com.pda.common_service.response.ResponseMessage;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 자체 계좌 (회원당 1개). KIS 잔고 조회 대신 이 잔고로 주문 가능 여부를 판단한다.
 * 잔고가 바뀔 때마다 전표({@link AccountPosting})와 바뀐 항목별 분개 라인을 남긴다. 변경은 {@code AccountService}가 계좌 행을 잠근 상태에서만 한다.
 *
 * <p>T+2 결제 구분은 아직 없다. 체결 즉시 예수금에 반영하며, 개시 잔고는 KIS D+2 예수금으로 넣는다.
 */
@Getter
@Entity
@Table(name = "account")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Account extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "member_id", nullable = false, unique = true)
    private Long memberId;

    @Column(name = "account_number", length = 30)
    private String accountNumber;

    /** 예수금 */
    @Column(name = "cash_balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal cashBalance;

    /** 체결 전 매수 주문에 묶인 금액 */
    @Column(name = "reserved_cash", nullable = false, precision = 19, scale = 4)
    private BigDecimal reservedCash;

    @Version
    private Long version;

    private Account(Long memberId, String accountNumber) {
        this.memberId = memberId;
        this.accountNumber = accountNumber;
        this.cashBalance = BigDecimal.ZERO;
        this.reservedCash = BigDecimal.ZERO;
    }

    public static Account open(Long memberId, String accountNumber) {
        return new Account(memberId, accountNumber);
    }

    /** 주문 가능 금액 = 예수금 − 묶인 금액 */
    public BigDecimal availableCash() {
        return cashBalance.subtract(reservedCash);
    }

    public void deposit(BigDecimal amount) {
        requirePositive(amount);
        cashBalance = cashBalance.add(amount);
    }

    public void reserveCash(BigDecimal amount) {
        requirePositive(amount);
        if (availableCash().compareTo(amount) < 0) {
            throw new OrderException(ResponseMessage.DEPOSIT_DEFICIENT);
        }
        reservedCash = reservedCash.add(amount);
    }

    public void releaseCash(BigDecimal amount) {
        reservedCash = reservedCash.subtract(amount.min(reservedCash));
    }

    /** 매수 체결: 묶어 둔 금액을 풀고 체결 금액을 예수금에서 뺀다. 예수금이 음수가 되면 true(미수). */
    public boolean settleBuy(BigDecimal reservedAmount, BigDecimal filledAmount) {
        releaseCash(reservedAmount);
        cashBalance = cashBalance.subtract(filledAmount);
        return cashBalance.signum() < 0;
    }

    /** 매도 체결: 체결 금액을 예수금에 더한다. */
    public void settleSell(BigDecimal filledAmount) {
        cashBalance = cashBalance.add(filledAmount);
    }

    private static void requirePositive(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("금액은 0보다 커야 합니다: " + amount);
        }
    }
}

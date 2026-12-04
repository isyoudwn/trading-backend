package com.pda.trading_service.account.service;

import com.pda.common_service.exception.OrderException;
import com.pda.common_service.messaging.TradeFilledMessage;
import com.pda.common_service.response.ResponseMessage;
import com.pda.trading_service.account.domain.Account;
import com.pda.trading_service.account.domain.AccountLedger;
import com.pda.trading_service.account.domain.AccountPosition;
import com.pda.trading_service.account.domain.LedgerEntryType;
import com.pda.trading_service.account.repository.AccountLedgerRepository;
import com.pda.trading_service.account.repository.AccountPositionRepository;
import com.pda.trading_service.account.repository.AccountRepository;
import com.pda.trading_service.account.service.kis.dto.KisBalanceResponse;
import com.pda.trading_service.order.domain.StockOrder;
import com.pda.trading_service.order.domain.TradeSide;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 자체 계좌계. 모든 잔고 변경은 계좌 행을 비관적 락으로 잡고, 원장 한 줄과 함께 한 트랜잭션으로 한다.
 */
@Slf4j
@Service
public class AccountService {

    private static final List<LedgerEntryType> FILL_TYPES =
            List.of(LedgerEntryType.BUY_FILL, LedgerEntryType.SELL_FILL);

    private final AccountRepository accountRepository;
    private final AccountPositionRepository positionRepository;
    private final AccountLedgerRepository ledgerRepository;
    private final Clock clock;
    private final BigDecimal buyReserveBufferRate;

    public AccountService(AccountRepository accountRepository,
                          AccountPositionRepository positionRepository,
                          AccountLedgerRepository ledgerRepository,
                          Clock clock,
                          @Value("${account.buy-reserve-buffer-rate:0.05}") BigDecimal buyReserveBufferRate) {
        this.accountRepository = accountRepository;
        this.positionRepository = positionRepository;
        this.ledgerRepository = ledgerRepository;
        this.clock = clock;
        this.buyReserveBufferRate = buyReserveBufferRate;
    }

    /**
     * 계좌 개시. KIS 잔고(D+2 예수금, 보유 종목)를 개시 전표로 넣는다. KIS 조회는 호출자가 트랜잭션 밖에서 한다.
     */
    @Transactional
    public Account open(Long memberId, String accountNumber, KisBalanceResponse kisBalance) {
        Account account = accountRepository.save(Account.open(memberId, accountNumber));
        LocalDateTime now = now();

        BigDecimal openingCash = openingCash(kisBalance);
        if (openingCash.signum() > 0) {
            account.deposit(openingCash);
        }
        ledgerRepository.save(entry(account, LedgerEntryType.OPENING_CASH, "OPENING:" + account.getId() + ":CASH", now)
                .cashDelta(openingCash)
                .memo("KIS D+2 예수금으로 개시")
                .build());

        if (kisBalance != null && kisBalance.balances() != null) {
            for (KisBalanceResponse.BalanceItem item : kisBalance.balances()) {
                long qty = parseLong(item.holdingQuantity());
                if (qty <= 0) {
                    continue;
                }
                AccountPosition position = positionRepository.save(AccountPosition.empty(account.getId(), item.productCode()));
                position.add(qty, parseDecimal(item.purchaseAvgPrice()));
                ledgerRepository.save(entry(account, LedgerEntryType.OPENING_POSITION,
                        "OPENING:" + account.getId() + ":" + item.productCode(), now)
                        .stockCode(item.productCode())
                        .quantityDelta(qty)
                        .quantityAfter(position.getQuantity())
                        .memo("KIS 보유 종목으로 개시")
                        .build());
            }
        }
        log.info("[계좌] 개시. memberId={}, accountId={}, cash={}", memberId, account.getId(), account.getCashBalance());
        return account;
    }

    /** 입금. 같은 멱등키로 다시 오면 무시한다. */
    @Transactional
    public Account deposit(Long memberId, BigDecimal amount, String idempotencyKey) {
        Account account = lockByMember(memberId);
        String sourceKey = "DEPOSIT:" + account.getId() + ":" + idempotencyKey;
        if (ledgerRepository.existsBySourceKey(sourceKey)) {
            return account;
        }
        account.deposit(amount);
        ledgerRepository.save(entry(account, LedgerEntryType.DEPOSIT, sourceKey, now())
                .cashDelta(amount)
                .build());
        return account;
    }

    /**
     * 주문 생성 때 돈(매수) 또는 주식(매도)을 묶는다. 부족하면 OrderException으로 주문 트랜잭션 전체가 롤백된다.
     * 주문 저장과 같은 트랜잭션에서 불려야 한다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void reserveForOrder(Long memberId, StockOrder order, String stockCode) {
        Account account = lockByMember(memberId);
        String sourceKey = AccountLedger.orderReserveKey(order.getId());

        if (order.getTradeSide() == TradeSide.BUY) {
            BigDecimal amount = buyReserveAmount(order);
            account.reserveCash(amount);
            ledgerRepository.save(entry(account, LedgerEntryType.BUY_RESERVE, sourceKey, now())
                    .orderId(order.getId())
                    .stockCode(stockCode)
                    .reservedCashDelta(amount)
                    .build());
            return;
        }

        AccountPosition position = positionRepository.findByAccountIdAndStockCode(account.getId(), stockCode)
                .orElseThrow(() -> new OrderException(ResponseMessage.STOCK_QUANTITY_DEFICIENT));
        position.reserve(order.getOrderQuantity());
        ledgerRepository.save(entry(account, LedgerEntryType.SELL_RESERVE, sourceKey, now())
                .orderId(order.getId())
                .stockCode(stockCode)
                .reservedQuantityDelta(order.getOrderQuantity())
                .quantityAfter(position.getQuantity())
                .build());
    }

    /** 주문 실패·만료 때 묶어 둔 것을 푼다. 묶은 적이 없거나 이미 풀었거나 체결됐으면 아무것도 하지 않는다. */
    @Transactional
    public void releaseForOrder(Long orderId, String reason) {
        Optional<AccountLedger> reserve = ledgerRepository.findBySourceKey(AccountLedger.orderReserveKey(orderId));
        if (reserve.isEmpty()) {
            log.info("[계좌] 묶은 내역이 없는 주문 → 해제 생략. orderId={}", orderId);
            return;
        }
        String releaseKey = AccountLedger.orderReleaseKey(orderId);
        if (ledgerRepository.existsBySourceKey(releaseKey) || isFilled(orderId)) {
            return;
        }
        AccountLedger reserved = reserve.get();
        Account account = lockById(reserved.getAccountId());

        if (reserved.getEntryType() == LedgerEntryType.BUY_RESERVE) {
            account.releaseCash(reserved.getReservedCashDelta());
            ledgerRepository.save(entry(account, LedgerEntryType.BUY_RELEASE, releaseKey, now())
                    .orderId(orderId)
                    .stockCode(reserved.getStockCode())
                    .reservedCashDelta(reserved.getReservedCashDelta().negate())
                    .memo(reason)
                    .build());
            return;
        }

        AccountPosition position = positionRepository
                .findByAccountIdAndStockCode(account.getId(), reserved.getStockCode())
                .orElseThrow();
        position.release(reserved.getReservedQuantityDelta());
        ledgerRepository.save(entry(account, LedgerEntryType.SELL_RELEASE, releaseKey, now())
                .orderId(orderId)
                .stockCode(reserved.getStockCode())
                .reservedQuantityDelta(-reserved.getReservedQuantityDelta())
                .quantityAfter(position.getQuantity())
                .memo(reason)
                .build());
    }

    /**
     * 체결 반영. 이벤트당 한 번만 반영한다. 계좌계 도입 전에 생긴 주문(묶은 내역 없음)은 건너뛴다.
     * TRADE_FILLED 인박스 처리와 같은 트랜잭션에서 불린다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void applyFill(String eventId, TradeFilledMessage message) {
        String sourceKey = AccountLedger.eventKey(eventId);
        if (ledgerRepository.existsBySourceKey(sourceKey)) {
            return;
        }
        Optional<AccountLedger> reserve = ledgerRepository.findBySourceKey(AccountLedger.orderReserveKey(message.orderId()));
        if (reserve.isEmpty()) {
            log.warn("[계좌] 묶은 내역이 없는 주문의 체결 → 잔고 반영 생략(계좌계 도입 전 주문). orderId={}", message.orderId());
            return;
        }
        boolean released = ledgerRepository.existsBySourceKey(AccountLedger.orderReleaseKey(message.orderId()));
        if (released) {
            // 실패·만료로 이미 풀었는데 체결이 왔다. 묶음 해제 없이 체결만 반영한다.
            log.warn("[계좌] 해제된 주문에 체결 도착. orderId={}", message.orderId());
        }
        AccountLedger reserved = reserve.get();
        Account account = lockById(reserved.getAccountId());

        long qty = message.filledQuantity();
        BigDecimal price = message.filledPrice();
        BigDecimal amount = price.multiply(BigDecimal.valueOf(qty)).setScale(4, RoundingMode.HALF_UP);
        AccountPosition position = positionRepository
                .findByAccountIdAndStockCode(account.getId(), message.stockCode())
                .orElseGet(() -> positionRepository.save(AccountPosition.empty(account.getId(), message.stockCode())));

        if (TradeSide.BUY.name().equals(message.tradeSide())) {
            BigDecimal reservedAmount = released ? BigDecimal.ZERO : reserved.getReservedCashDelta();
            boolean negative = account.settleBuy(reservedAmount, amount);
            position.add(qty, price);
            if (amount.compareTo(reservedAmount) > 0 && !released) {
                log.warn("[계좌] 매수 체결 금액이 묶은 금액보다 큼. orderId={}, reserved={}, filled={}",
                        message.orderId(), reservedAmount, amount);
            }
            if (negative) {
                log.error("[계좌] 매수 체결 후 예수금이 음수(미수). accountId={}, cash={}", account.getId(), account.getCashBalance());
            }
            ledgerRepository.save(entry(account, LedgerEntryType.BUY_FILL, sourceKey, now())
                    .orderId(message.orderId())
                    .stockCode(message.stockCode())
                    .cashDelta(amount.negate())
                    .reservedCashDelta(reservedAmount.negate())
                    .quantityDelta(qty)
                    .quantityAfter(position.getQuantity())
                    .build());
            return;
        }

        long reservedQty = released ? 0 : reserved.getReservedQuantityDelta();
        position.settleSell(reservedQty, qty);
        account.settleSell(amount);
        ledgerRepository.save(entry(account, LedgerEntryType.SELL_FILL, sourceKey, now())
                .orderId(message.orderId())
                .stockCode(message.stockCode())
                .cashDelta(amount)
                .quantityDelta(-qty)
                .reservedQuantityDelta(-reservedQty)
                .quantityAfter(position.getQuantity())
                .build());
    }

    @Transactional(readOnly = true)
    public Page<AccountLedger> getLedger(Long accountId, Pageable pageable) {
        return ledgerRepository.findAllByAccountIdOrderByIdDesc(accountId, pageable);
    }

    BigDecimal buyReserveAmount(StockOrder order) {
        if (order.getOrderPrice() == null) {
            throw new OrderException(ResponseMessage.ORDER_CREATE_FAIL);
        }
        return order.getOrderPrice()
                .multiply(BigDecimal.valueOf(order.getOrderQuantity()))
                .multiply(BigDecimal.ONE.add(buyReserveBufferRate))
                .setScale(4, RoundingMode.HALF_UP);
    }

    private boolean isFilled(Long orderId) {
        // 체결 전표는 이벤트 키로 저장되므로 주문 id와 유형으로 찾는다
        return ledgerRepository.existsByOrderIdAndEntryTypeIn(orderId, FILL_TYPES);
    }

    private Account lockByMember(Long memberId) {
        return accountRepository.findByMemberIdForUpdate(memberId)
                .orElseThrow(() -> new OrderException(ResponseMessage.ACCOUNT_NOT_FOUND));
    }

    private Account lockById(Long accountId) {
        return accountRepository.findByIdForUpdate(accountId)
                .orElseThrow(() -> new OrderException(ResponseMessage.ACCOUNT_NOT_FOUND));
    }

    /** 반영 후 잔고 스냅샷을 채운 원장 빌더. 잔고를 바꾼 뒤에 호출한다. */
    private static AccountLedger.AccountLedgerBuilder entry(Account account, LedgerEntryType type, String sourceKey,
                                                            LocalDateTime now) {
        return AccountLedger.builder()
                .accountId(account.getId())
                .entryType(type)
                .sourceKey(sourceKey)
                .cashBalanceAfter(account.getCashBalance())
                .reservedCashAfter(account.getReservedCash())
                .createdAt(now);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private static BigDecimal openingCash(KisBalanceResponse kisBalance) {
        if (kisBalance == null || kisBalance.summaries() == null || kisBalance.summaries().isEmpty()) {
            return BigDecimal.ZERO;
        }
        // prvs_rcdl_excc_amt = D+2 예수금. T+2 구분이 없으므로 체결이 모두 결제된 기준으로 개시한다.
        return parseDecimal(kisBalance.summaries().get(0).previousSettlementAmount());
    }

    private static long parseLong(String value) {
        try {
            return value == null ? 0 : Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static BigDecimal parseDecimal(String value) {
        try {
            return value == null || value.isBlank() ? BigDecimal.ZERO : new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }
}

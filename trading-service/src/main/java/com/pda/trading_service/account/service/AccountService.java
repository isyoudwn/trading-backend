package com.pda.trading_service.account.service;

import com.pda.common_service.exception.OrderException;
import com.pda.common_service.messaging.TradeFilledMessage;
import com.pda.common_service.response.ResponseMessage;
import com.pda.trading_service.account.domain.Account;
import com.pda.trading_service.account.domain.AccountPosition;
import com.pda.trading_service.account.domain.AccountPosting;
import com.pda.trading_service.account.domain.CashBalanceChange;
import com.pda.trading_service.account.domain.CashBucket;
import com.pda.trading_service.account.domain.PositionBucket;
import com.pda.trading_service.account.domain.PostingType;
import com.pda.trading_service.account.domain.StockPositionChange;
import com.pda.trading_service.account.repository.AccountPositionRepository;
import com.pda.trading_service.account.repository.AccountPostingRepository;
import com.pda.trading_service.account.repository.AccountRepository;
import com.pda.trading_service.account.repository.CashBalanceChangeRepository;
import com.pda.trading_service.account.repository.StockPositionChangeRepository;
import com.pda.trading_service.account.service.dto.PostingDetail;
import com.pda.trading_service.account.service.kis.dto.KisBalanceResponse;
import com.pda.trading_service.order.domain.StockOrder;
import com.pda.trading_service.order.domain.TradeSide;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 자체 계좌계. 모든 잔고 변경은 계좌 행을 비관적 락으로 잡고, 전표 한 건과 그 아래 분개 라인을 한 트랜잭션으로 남긴다.
 *
 * <p>분개 라인은 바뀐 잔고 항목(예수금, 묶인 금액, 보유 수량, 묶인 수량)마다 한 줄씩 변경 전·변화량·변경 후를 기록한다.
 */
@Slf4j
@Service
public class AccountService {

    private static final List<PostingType> FILL_TYPES = List.of(PostingType.BUY_FILL, PostingType.SELL_FILL);

    private final AccountRepository accountRepository;
    private final AccountPositionRepository positionRepository;
    private final AccountPostingRepository postingRepository;
    private final CashBalanceChangeRepository cashChangeRepository;
    private final StockPositionChangeRepository positionChangeRepository;
    private final Clock clock;
    private final BigDecimal buyReserveBufferRate;

    public AccountService(AccountRepository accountRepository,
                          AccountPositionRepository positionRepository,
                          AccountPostingRepository postingRepository,
                          CashBalanceChangeRepository cashChangeRepository,
                          StockPositionChangeRepository positionChangeRepository,
                          Clock clock,
                          @Value("${account.buy-reserve-buffer-rate:0.05}") BigDecimal buyReserveBufferRate) {
        this.accountRepository = accountRepository;
        this.positionRepository = positionRepository;
        this.postingRepository = postingRepository;
        this.cashChangeRepository = cashChangeRepository;
        this.positionChangeRepository = positionChangeRepository;
        this.clock = clock;
        this.buyReserveBufferRate = buyReserveBufferRate;
    }

    /**
     * 계좌 개시. KIS 잔고(D+2 예수금, 보유 종목)를 개시 전표로 넣는다. KIS 조회는 호출자가 트랜잭션 밖에서 한다.
     */
    @Transactional
    public Account open(Long memberId, String accountNumber, KisBalanceResponse kisBalance) {
        Account account = accountRepository.save(Account.open(memberId, accountNumber));

        BigDecimal openingCash = openingCash(kisBalance);
        CashSnapshot cashBefore = CashSnapshot.of(account);
        if (openingCash.signum() > 0) {
            account.deposit(openingCash);
        }
        AccountPosting cashPosting = post(account, PostingType.OPENING_CASH, "OPENING:" + account.getId() + ":CASH",
                null, null, "KIS D+2 예수금으로 개시");
        recordCash(cashPosting, cashBefore, account);

        if (kisBalance != null && kisBalance.balances() != null) {
            for (KisBalanceResponse.BalanceItem item : kisBalance.balances()) {
                long qty = parseLong(item.holdingQuantity());
                if (qty <= 0) {
                    continue;
                }
                AccountPosition position = positionRepository.save(AccountPosition.empty(account.getId(), item.productCode()));
                PositionSnapshot positionBefore = PositionSnapshot.of(position);
                position.add(qty, parseDecimal(item.purchaseAvgPrice()));
                AccountPosting posting = post(account, PostingType.OPENING_POSITION,
                        "OPENING:" + account.getId() + ":" + item.productCode(), null, item.productCode(),
                        "KIS 보유 종목으로 개시");
                recordPosition(posting, positionBefore, position);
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
        if (postingRepository.existsBySourceKey(sourceKey)) {
            return account;
        }
        CashSnapshot before = CashSnapshot.of(account);
        account.deposit(amount);
        recordCash(post(account, PostingType.DEPOSIT, sourceKey, null, null, null), before, account);
        return account;
    }

    /**
     * 주문 생성 때 돈(매수) 또는 주식(매도)을 묶는다. 부족하면 OrderException으로 주문 트랜잭션 전체가 롤백된다.
     * 주문 저장과 같은 트랜잭션에서 불려야 한다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void reserveForOrder(Long memberId, StockOrder order, String stockCode) {
        Account account = lockByMember(memberId);
        String sourceKey = AccountPosting.orderReserveKey(order.getId());

        if (order.getTradeSide() == TradeSide.BUY) {
            BigDecimal amount = buyReserveAmount(order);
            CashSnapshot before = CashSnapshot.of(account);
            account.reserveCash(amount);
            recordCash(post(account, PostingType.BUY_RESERVE, sourceKey, order.getId(), stockCode, null),
                    before, account);
            return;
        }

        AccountPosition position = positionRepository.findByAccountIdAndStockCode(account.getId(), stockCode)
                .orElseThrow(() -> new OrderException(ResponseMessage.STOCK_QUANTITY_DEFICIENT));
        PositionSnapshot before = PositionSnapshot.of(position);
        position.reserve(order.getOrderQuantity());
        recordPosition(post(account, PostingType.SELL_RESERVE, sourceKey, order.getId(), stockCode, null),
                before, position);
    }

    /** 주문 실패·만료 때 묶어 둔 것을 푼다. 묶은 적이 없거나 이미 풀었거나 체결됐으면 아무것도 하지 않는다. */
    @Transactional
    public void releaseForOrder(Long orderId, String reason) {
        Optional<AccountPosting> reserve = postingRepository.findBySourceKey(AccountPosting.orderReserveKey(orderId));
        if (reserve.isEmpty()) {
            log.info("[계좌] 묶은 내역이 없는 주문 → 해제 생략. orderId={}", orderId);
            return;
        }
        String releaseKey = AccountPosting.orderReleaseKey(orderId);
        if (postingRepository.existsBySourceKey(releaseKey) || isFilled(orderId)) {
            return;
        }
        AccountPosting reserved = reserve.get();
        Account account = lockById(reserved.getAccountId());

        if (reserved.getPostingType() == PostingType.BUY_RESERVE) {
            CashSnapshot before = CashSnapshot.of(account);
            account.releaseCash(reservedCash(reserved));
            recordCash(post(account, PostingType.BUY_RELEASE, releaseKey, orderId, reserved.getStockCode(), reason),
                    before, account);
            return;
        }

        AccountPosition position = positionRepository
                .findByAccountIdAndStockCode(account.getId(), reserved.getStockCode())
                .orElseThrow();
        PositionSnapshot before = PositionSnapshot.of(position);
        position.release(reservedQuantity(reserved));
        recordPosition(post(account, PostingType.SELL_RELEASE, releaseKey, orderId, reserved.getStockCode(), reason),
                before, position);
    }

    /**
     * 체결 반영. 이벤트당 한 번만 반영한다. 계좌계 도입 전에 생긴 주문(묶은 내역 없음)은 건너뛴다.
     * TRADE_FILLED 인박스 처리와 같은 트랜잭션에서 불린다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void applyFill(String eventId, TradeFilledMessage message) {
        String sourceKey = AccountPosting.eventKey(eventId);
        if (postingRepository.existsBySourceKey(sourceKey)) {
            return;
        }
        Optional<AccountPosting> reserve = postingRepository.findBySourceKey(AccountPosting.orderReserveKey(message.orderId()));
        if (reserve.isEmpty()) {
            log.warn("[계좌] 묶은 내역이 없는 주문의 체결 → 잔고 반영 생략(계좌계 도입 전 주문). orderId={}", message.orderId());
            return;
        }
        boolean released = postingRepository.existsBySourceKey(AccountPosting.orderReleaseKey(message.orderId()));
        if (released) {
            // 실패·만료로 이미 풀었는데 체결이 왔다. 묶음 해제 없이 체결만 반영한다.
            log.warn("[계좌] 해제된 주문에 체결 도착. orderId={}", message.orderId());
        }
        AccountPosting reserved = reserve.get();
        Account account = lockById(reserved.getAccountId());

        long qty = message.filledQuantity();
        BigDecimal price = message.filledPrice();
        BigDecimal amount = price.multiply(BigDecimal.valueOf(qty)).setScale(4, RoundingMode.HALF_UP);
        AccountPosition position = positionRepository
                .findByAccountIdAndStockCode(account.getId(), message.stockCode())
                .orElseGet(() -> positionRepository.save(AccountPosition.empty(account.getId(), message.stockCode())));
        CashSnapshot cashBefore = CashSnapshot.of(account);
        PositionSnapshot positionBefore = PositionSnapshot.of(position);

        PostingType type;
        if (TradeSide.BUY.name().equals(message.tradeSide())) {
            BigDecimal reservedAmount = released ? BigDecimal.ZERO : reservedCash(reserved);
            boolean negative = account.settleBuy(reservedAmount, amount);
            position.add(qty, price);
            if (amount.compareTo(reservedAmount) > 0 && !released) {
                log.warn("[계좌] 매수 체결 금액이 묶은 금액보다 큼. orderId={}, reserved={}, filled={}",
                        message.orderId(), reservedAmount, amount);
            }
            if (negative) {
                log.error("[계좌] 매수 체결 후 예수금이 음수(미수). accountId={}, cash={}", account.getId(), account.getCashBalance());
            }
            type = PostingType.BUY_FILL;
        } else {
            long reservedQty = released ? 0 : reservedQuantity(reserved);
            position.settleSell(reservedQty, qty);
            account.settleSell(amount);
            type = PostingType.SELL_FILL;
        }

        AccountPosting posting = post(account, type, sourceKey, message.orderId(), message.stockCode(), null);
        recordCash(posting, cashBefore, account);
        recordPosition(posting, positionBefore, position);
    }

    /** 전표를 최신순으로 페이지 조회하고, 각 전표의 분개 라인을 함께 붙인다. */
    @Transactional(readOnly = true)
    public Page<PostingDetail> getLedger(Long accountId, Pageable pageable) {
        Page<AccountPosting> postings = postingRepository.findAllByAccountIdOrderByIdDesc(accountId, pageable);
        List<Long> ids = postings.getContent().stream().map(AccountPosting::getId).toList();
        Map<Long, List<CashBalanceChange>> cash = cashChangeRepository.findAllByPostingIdInOrderByIdAsc(ids).stream()
                .collect(Collectors.groupingBy(c -> c.getPosting().getId()));
        Map<Long, List<StockPositionChange>> positions = positionChangeRepository.findAllByPostingIdInOrderByIdAsc(ids)
                .stream()
                .collect(Collectors.groupingBy(c -> c.getPosting().getId()));
        return postings.map(p -> new PostingDetail(p,
                cash.getOrDefault(p.getId(), List.of()),
                positions.getOrDefault(p.getId(), List.of())));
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

    /** 매수 예약 전표가 묶은 금액 */
    private BigDecimal reservedCash(AccountPosting reserve) {
        return cashChangeRepository.findByPostingAndCashBucket(reserve, CashBucket.RESERVED_CASH)
                .map(CashBalanceChange::getDeltaAmount)
                .orElse(BigDecimal.ZERO);
    }

    /** 매도 예약 전표가 묶은 수량 */
    private long reservedQuantity(AccountPosting reserve) {
        return positionChangeRepository
                .findByPostingAndStockCodeAndPositionBucket(reserve, reserve.getStockCode(), PositionBucket.RESERVED_QUANTITY)
                .map(StockPositionChange::getDeltaQuantity)
                .orElse(0L);
    }

    private boolean isFilled(Long orderId) {
        // 체결 전표는 이벤트 키로 저장되므로 주문 id와 유형으로 찾는다
        return postingRepository.existsByOrderIdAndPostingTypeIn(orderId, FILL_TYPES);
    }

    private Account lockByMember(Long memberId) {
        return accountRepository.findByMemberIdForUpdate(memberId)
                .orElseThrow(() -> new OrderException(ResponseMessage.ACCOUNT_NOT_FOUND));
    }

    private Account lockById(Long accountId) {
        return accountRepository.findByIdForUpdate(accountId)
                .orElseThrow(() -> new OrderException(ResponseMessage.ACCOUNT_NOT_FOUND));
    }

    private AccountPosting post(Account account, PostingType type, String sourceKey, Long orderId, String stockCode,
                                String memo) {
        return postingRepository.save(AccountPosting.create(account.getId(), type, sourceKey, orderId, stockCode, memo,
                now()));
    }

    /** 바뀐 현금 항목마다 분개 라인을 남긴다. 잔고를 바꾼 뒤에 호출한다. */
    private void recordCash(AccountPosting posting, CashSnapshot before, Account after) {
        recordCashLine(posting, CashBucket.CASH_BALANCE, before.cashBalance(), after.getCashBalance());
        recordCashLine(posting, CashBucket.RESERVED_CASH, before.reservedCash(), after.getReservedCash());
    }

    private void recordCashLine(AccountPosting posting, CashBucket bucket, BigDecimal before, BigDecimal after) {
        if (before.compareTo(after) != 0) {
            cashChangeRepository.save(CashBalanceChange.create(posting, bucket, before, after));
        }
    }

    /** 바뀐 종목 수량 항목마다 분개 라인을 남긴다. 잔고를 바꾼 뒤에 호출한다. */
    private void recordPosition(AccountPosting posting, PositionSnapshot before, AccountPosition after) {
        recordPositionLine(posting, after, PositionBucket.HOLDING_QUANTITY, before.quantity(), after.getQuantity(),
                before.avgBuyPrice());
        recordPositionLine(posting, after, PositionBucket.RESERVED_QUANTITY, before.reservedQuantity(),
                after.getReservedQuantity(), before.avgBuyPrice());
    }

    private void recordPositionLine(AccountPosting posting, AccountPosition position, PositionBucket bucket,
                                    long before, long after, BigDecimal avgBefore) {
        if (before != after) {
            positionChangeRepository.save(StockPositionChange.create(posting, position.getStockCode(), bucket,
                    before, after, avgBefore, position.getAvgBuyPrice()));
        }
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

    /** 잔고를 바꾸기 전 현금 항목 */
    private record CashSnapshot(BigDecimal cashBalance, BigDecimal reservedCash) {
        static CashSnapshot of(Account account) {
            return new CashSnapshot(account.getCashBalance(), account.getReservedCash());
        }
    }

    /** 잔고를 바꾸기 전 종목 수량 항목 */
    private record PositionSnapshot(long quantity, long reservedQuantity, BigDecimal avgBuyPrice) {
        static PositionSnapshot of(AccountPosition position) {
            return new PositionSnapshot(position.getQuantity(), position.getReservedQuantity(),
                    position.getAvgBuyPrice());
        }
    }
}

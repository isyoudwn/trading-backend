package com.pda.trading_service.account.controller.dto;

import com.pda.trading_service.account.domain.Account;
import com.pda.trading_service.account.domain.AccountLedger;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.domain.Page;

public class AccountResponse {

    public record DepositRequest(
            @NotNull @Positive @DecimalMax("100000000000") BigDecimal amount,
            /** 같은 키로 다시 요청하면 한 번만 입금된다 */
            @NotBlank @Size(max = 64) String idempotencyKey
    ) {
    }

    public record Balance(
            BigDecimal cashBalance,
            BigDecimal reservedCash,
            BigDecimal availableCash
    ) {
        public static Balance of(Account account) {
            return new Balance(account.getCashBalance(), account.getReservedCash(), account.availableCash());
        }
    }

    public record LedgerItem(
            Long id,
            String entryType,
            Long orderId,
            String stockCode,
            BigDecimal cashDelta,
            BigDecimal reservedCashDelta,
            long quantityDelta,
            long reservedQuantityDelta,
            BigDecimal cashBalanceAfter,
            BigDecimal reservedCashAfter,
            Long quantityAfter,
            String memo,
            LocalDateTime createdAt
    ) {
        public static LedgerItem of(AccountLedger l) {
            return new LedgerItem(l.getId(), l.getEntryType().name(), l.getOrderId(), l.getStockCode(),
                    l.getCashDelta(), l.getReservedCashDelta(), l.getQuantityDelta(), l.getReservedQuantityDelta(),
                    l.getCashBalanceAfter(), l.getReservedCashAfter(), l.getQuantityAfter(), l.getMemo(),
                    l.getCreatedAt());
        }
    }

    public record LedgerPage(
            List<LedgerItem> items,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {
        public static LedgerPage of(Page<AccountLedger> page) {
            return new LedgerPage(page.getContent().stream().map(LedgerItem::of).toList(),
                    page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
        }
    }
}

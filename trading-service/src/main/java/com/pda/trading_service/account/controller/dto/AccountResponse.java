package com.pda.trading_service.account.controller.dto;

import com.pda.trading_service.account.domain.Account;
import com.pda.trading_service.account.domain.AccountPosting;
import com.pda.trading_service.account.domain.CashBalanceChange;
import com.pda.trading_service.account.domain.StockPositionChange;
import com.pda.trading_service.account.service.dto.PostingDetail;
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

    /** 전표 한 건과 그 아래 분개 라인 */
    public record LedgerItem(
            Long id,
            String postingType,
            Long orderId,
            String stockCode,
            String memo,
            LocalDateTime createdAt,
            List<CashLine> cashLines,
            List<PositionLine> positionLines
    ) {
        public static LedgerItem of(PostingDetail d) {
            AccountPosting p = d.posting();
            return new LedgerItem(p.getId(), p.getPostingType().name(), p.getOrderId(), p.getStockCode(),
                    p.getMemo(), p.getCreatedAt(),
                    d.cashChanges().stream().map(CashLine::of).toList(),
                    d.positionChanges().stream().map(PositionLine::of).toList());
        }
    }

    /** 현금 분개 라인: 예수금 또는 묶인 금액의 변경 전·변화량·변경 후 */
    public record CashLine(
            String bucket,
            BigDecimal amountBefore,
            BigDecimal deltaAmount,
            BigDecimal amountAfter
    ) {
        public static CashLine of(CashBalanceChange c) {
            return new CashLine(c.getCashBucket().name(), c.getAmountBefore(), c.getDeltaAmount(), c.getAmountAfter());
        }
    }

    /** 종목 분개 라인: 보유 수량 또는 묶인 수량의 변경 전·변화량·변경 후 */
    public record PositionLine(
            String stockCode,
            String bucket,
            long quantityBefore,
            long deltaQuantity,
            long quantityAfter,
            BigDecimal avgBuyPriceBefore,
            BigDecimal avgBuyPriceAfter
    ) {
        public static PositionLine of(StockPositionChange c) {
            return new PositionLine(c.getStockCode(), c.getPositionBucket().name(), c.getQuantityBefore(),
                    c.getDeltaQuantity(), c.getQuantityAfter(), c.getAvgBuyPriceBefore(), c.getAvgBuyPriceAfter());
        }
    }

    public record LedgerPage(
            List<LedgerItem> items,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {
        public static LedgerPage of(Page<PostingDetail> page) {
            return new LedgerPage(page.getContent().stream().map(LedgerItem::of).toList(),
                    page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
        }
    }
}

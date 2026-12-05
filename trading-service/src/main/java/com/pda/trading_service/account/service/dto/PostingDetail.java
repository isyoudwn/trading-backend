package com.pda.trading_service.account.service.dto;

import com.pda.trading_service.account.domain.AccountPosting;
import com.pda.trading_service.account.domain.CashBalanceChange;
import com.pda.trading_service.account.domain.StockPositionChange;
import java.util.List;

/** 전표 한 건과 그 아래 분개 라인들 */
public record PostingDetail(
        AccountPosting posting,
        List<CashBalanceChange> cashChanges,
        List<StockPositionChange> positionChanges
) {
}

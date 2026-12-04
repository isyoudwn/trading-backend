package com.pda.trading_service.account.service;

import com.pda.trading_service.account.controller.dto.DashBoardResponse.GetProfitRate;
import com.pda.trading_service.account.controller.dto.DashBoardResponse.GetRanking;
import com.pda.trading_service.account.controller.dto.DashBoardResponse.GetStockProfit;
import com.pda.trading_service.account.controller.dto.DashBoardResponse.GetStocks;
import com.pda.trading_service.account.controller.dto.DashBoardResponse.GetTransactions;
import com.pda.trading_service.account.controller.dto.DashBoardResponse.GetTransactionsByStock;
import com.pda.trading_service.account.service.dto.OrderPossibleBalanceResponse;
import org.springframework.data.domain.Pageable;

public interface DashBoardService {
    GetProfitRate getProfitRate(Long memberId);
    GetRanking getRanking(Long memberId);
    GetStocks getStocks(Long memberId);
    GetStockProfit getStocksProfit(Long memberId);
    GetTransactions getTransactions(Long memberId, Pageable pageable);
    GetTransactionsByStock getTransactionsByStock(Long memberId, String stockCode);
    OrderPossibleBalanceResponse getAvailableCash(Long memberId);
}
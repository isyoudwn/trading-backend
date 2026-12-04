package com.pda.trading_service.account.service;

import com.pda.trading_service.account.controller.dto.StockResponse.ReadStocks;

public interface StockService {
    ReadStocks getAllStocks();
    ReadStocks getMyStocks(Long memberId);
}


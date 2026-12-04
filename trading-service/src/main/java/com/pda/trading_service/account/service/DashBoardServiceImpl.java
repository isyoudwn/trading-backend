package com.pda.trading_service.account.service;


import com.pda.trading_service.strategy.service.ProfitCalculator;
import com.pda.common_service.exception.MemberException;
import com.pda.common_service.exception.StrategyException;
import com.pda.common_service.response.ResponseMessage;
import com.pda.common_service.stock.Stock;
import com.pda.common_service.user.domain.Member;
import com.pda.common_service.user.repository.MemberRepository;
import com.pda.trading_service.account.controller.dto.DashBoardResponse.*;
import com.pda.trading_service.strategy.controller.dto.StrategyResponse.ProfitSeries;
import com.pda.trading_service.strategy.domain.Strategy;
import com.pda.trading_service.strategy.domain.StrategyExistedStatus;
import com.pda.trading_service.execution.domain.TradeExecution;
import com.pda.trading_service.strategy.repository.jpa.StrategyRepository;
import com.pda.trading_service.account.domain.Account;
import com.pda.trading_service.account.repository.TransactionRepository;
import com.pda.trading_service.account.service.dto.OrderPossibleBalanceResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class DashBoardServiceImpl implements DashBoardService {

    private final MemberRepository memberRepository;
    private final StrategyRepository strategyRepository;
    private final TransactionRepository transactionRepository;
    private final ProfitCalculator profitCalculator;
    private final AccountOpeningService accountOpeningService;


    @Override
    public GetProfitRate getProfitRate(Long memberId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MemberException(ResponseMessage.MEMBER_NOT_FOUND));

        List<Strategy> strategies = strategyRepository.findAllByMemberAndStrategyExistedStatus(
                member, StrategyExistedStatus.EXISTED);

        ProfitSeries profitSeries = profitCalculator.getAllPeriodSeriesForAccount(strategies);

        ProfitSeriesData profitSeriesData = new ProfitSeriesData(
                profitSeries.oneMonth(),
                profitSeries.threeMonth(),
                profitSeries.sixMonth(),
                profitSeries.oneYear(),
                profitSeries.all()
        );

        return new GetProfitRate(profitSeriesData);
    }

    @Override
    public GetRanking getRanking(Long memberId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MemberException(ResponseMessage.MEMBER_NOT_FOUND));

        List<Strategy> strategies = strategyRepository.findAllByMemberAndStrategyExistedStatus(
                member, StrategyExistedStatus.EXISTED);

        Map<String, Strategy> stockMap = strategies.stream()
                .filter(s -> s.getStock() != null)
                .filter(s -> s.getStrategyProfitSummary() != null)
                .collect(Collectors.toMap(
                        s -> s.getStock().toDto().stockCode(),
                        s -> s,
                        (existing, replacement) -> existing
                ));

        List<RankingItem> tempItems = stockMap.values().stream()
                .map(strategy -> {
                    Stock stock = strategy.getStock();
                    var stockInfo = stock.toDto();
                    String stockCode = stockInfo.stockCode();

                    Integer totalQty = transactionRepository.calculateStockQuantityByMember(member, stockCode);
                    if (totalQty == null || totalQty <= 0) return null;

                    BigDecimal netInvestment = transactionRepository.calculateNetInvestmentByMember(member, stockCode);
                    BigDecimal currentPrice = strategy.getStrategyProfitSummary().getStrategyProfitSummaryCurrentPrice();
                    BigDecimal marketValue = currentPrice.multiply(BigDecimal.valueOf(totalQty));
                    BigDecimal pnl = marketValue.subtract(netInvestment);

                    BigDecimal profitRate = netInvestment.compareTo(BigDecimal.ZERO) > 0
                            ? pnl.divide(netInvestment, 4, java.math.RoundingMode.HALF_UP)
                            .multiply(BigDecimal.valueOf(100)) // ✅ 퍼센트 변환
                            : BigDecimal.ZERO;

                    return new RankingItem(
                            0,
                            stockCode,
                            stockInfo.stockName(),
                            totalQty,
                            marketValue.setScale(2, java.math.RoundingMode.HALF_UP),
                            netInvestment.setScale(2, java.math.RoundingMode.HALF_UP),
                            pnl.setScale(2, java.math.RoundingMode.HALF_UP),
                            profitRate.setScale(2, java.math.RoundingMode.HALF_UP) // ✅ %
                    );
                })
                .filter(Objects::nonNull)
                .sorted(Comparator.comparing(RankingItem::profitRate).reversed())
                .limit(10)
                .toList();

        List<RankingItem> rankedItems = new ArrayList<>();
        int rank = 1;
        for (RankingItem item : tempItems) {
            rankedItems.add(new RankingItem(
                    rank++,
                    item.stockCode(),
                    item.stockName(),
                    item.qty(),
                    item.marketValue(),
                    item.costBasis(),
                    item.pnl(),
                    item.profitRate()
            ));
        }

        return new GetRanking(member.getMemberAccountNumber(), rankedItems);
    }

    @Override
    public GetStocks getStocks(Long memberId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MemberException(ResponseMessage.MEMBER_NOT_FOUND));

        List<Strategy> strategies = strategyRepository.findAllByMemberAndStrategyExistedStatus(
                member, StrategyExistedStatus.EXISTED);

        Map<String, Strategy> stockMap = strategies.stream()
                .filter(s -> s.getStock() != null)
                .filter(s -> s.getStrategyProfitSummary() != null)
                .collect(Collectors.toMap(
                        s -> s.getStock().toDto().stockCode(),
                        s -> s,
                        (existing, replacement) -> existing
                ));

        BigDecimal totalMarketValue = BigDecimal.ZERO;
        for (Strategy strategy : stockMap.values()) {
            String stockCode = strategy.getStock().toDto().stockCode();
            Integer qty = transactionRepository.calculateStockQuantityByMember(member, stockCode);
            if (qty == null || qty <= 0) continue;

            BigDecimal currentPrice = strategy.getStrategyProfitSummary().getStrategyProfitSummaryCurrentPrice();
            totalMarketValue = totalMarketValue.add(currentPrice.multiply(BigDecimal.valueOf(qty)));
        }
        totalMarketValue = totalMarketValue.setScale(2, java.math.RoundingMode.HALF_UP);

        List<StockItem> items = new ArrayList<>();
        for (Strategy strategy : stockMap.values()) {
            Stock stock = strategy.getStock();
            var stockInfo = stock.toDto();
            String stockCode = stockInfo.stockCode();
            Integer totalQty = transactionRepository.calculateStockQuantityByMember(member, stockCode);
            if (totalQty == null || totalQty <= 0) continue;

            BigDecimal currentPrice = strategy.getStrategyProfitSummary().getStrategyProfitSummaryCurrentPrice();
            BigDecimal marketValue = currentPrice.multiply(BigDecimal.valueOf(totalQty))
                    .setScale(2, java.math.RoundingMode.HALF_UP);
            BigDecimal weight = totalMarketValue.compareTo(BigDecimal.ZERO) > 0
                    ? marketValue.divide(totalMarketValue, 4, java.math.RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(100)) // ✅ %
                    : BigDecimal.ZERO;

            items.add(new StockItem(
                    stockCode,
                    stockInfo.stockName(),
                    marketValue,
                    totalQty,
                    weight.setScale(2, java.math.RoundingMode.HALF_UP)
            ));
        }

        return new GetStocks(member.getMemberAccountNumber(), totalMarketValue, items);
    }

    @Override
    public GetStockProfit getStocksProfit(Long memberId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MemberException(ResponseMessage.MEMBER_NOT_FOUND));

        List<Strategy> strategies = strategyRepository.findAllByMemberAndStrategyExistedStatus(
                member, StrategyExistedStatus.EXISTED);

        Map<String, Strategy> stockMap = strategies.stream()
                .filter(s -> s.getStock() != null)
                .filter(s -> s.getStrategyProfitSummary() != null)
                .collect(Collectors.toMap(
                        s -> s.getStock().toDto().stockCode(),
                        s -> s,
                        (existing, replacement) -> existing
                ));

        LocalDate today = LocalDate.now();
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");

        List<StockProfitData> stockDataList = new ArrayList<>();

        for (Strategy strategy : stockMap.values()) {
            Stock stock = strategy.getStock();
            var stockInfo = stock.toDto();
            String stockCode = stockInfo.stockCode();

            Integer totalQty = transactionRepository.calculateStockQuantityByMember(member, stockCode);
            if (totalQty == null || totalQty <= 0) continue;

            BigDecimal netInvestment = transactionRepository.calculateNetInvestmentByMember(member, stockCode);
            BigDecimal currentPrice = strategy.getStrategyProfitSummary().getStrategyProfitSummaryCurrentPrice();
            BigDecimal totalAmount = currentPrice.multiply(BigDecimal.valueOf(totalQty));

            BigDecimal profitRate = netInvestment.compareTo(BigDecimal.ZERO) > 0
                    ? totalAmount.subtract(netInvestment)
                    .divide(netInvestment, 4, java.math.RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(100)) // ✅ 퍼센트 변환
                    : BigDecimal.ZERO;

            BigDecimal avgBuyPrice = transactionRepository.calculateAverageBuyPriceByMember(member, stockCode);

            stockDataList.add(new StockProfitData(
                    stockInfo.stockCode(),
                    stockInfo.stockName(),
                    totalQty,
                    avgBuyPrice.setScale(2, java.math.RoundingMode.HALF_UP),
                    totalAmount.setScale(2, java.math.RoundingMode.HALF_UP),
                    profitRate.setScale(2, java.math.RoundingMode.HALF_UP) // ✅ %
            ));
        }

        String asOf = today.format(formatter);
        return new GetStockProfit(member.getMemberAccountNumber(), asOf, stockDataList);
    }

    @Override
    public GetTransactions getTransactions(Long memberId, Pageable pageable) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MemberException(ResponseMessage.MEMBER_NOT_FOUND));

        Page<TradeExecution> transactionPage =
                transactionRepository.findAllByStockOrderStrategyMemberOrderByExecutionTimeDesc(member, pageable);

        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

        List<TransactionItem> items = transactionPage.getContent().stream()
                .map(transaction -> {
                    var stockInfo = transaction.getStock().toDto();
                    var strategy = transaction.getStockOrder().getStrategy();

                    return new TransactionItem(
                            "tr" + transaction.getId(),
                            transaction.getExecutionTime().format(formatter),
                            transaction.getTradeSide().name(),
                            stockInfo.stockCode(),
                            stockInfo.stockName(),
                            new StrategyInfo(strategy.getId(), strategy.getStrategyName()),
                            transaction.getQuantity(),
                            transaction.getPrice().setScale(2, java.math.RoundingMode.HALF_UP)
                    );
                })
                .toList();

        PageInfo pageInfo = new PageInfo(
                transactionPage.getNumber(),
                transactionPage.getTotalPages(),
                transactionPage.getTotalElements(),
                transactionPage.getSize()
        );

        return new GetTransactions(member.getMemberAccountNumber(), items, pageInfo);
    }

    @Override
    public GetTransactionsByStock getTransactionsByStock(Long memberId, String stockCode) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MemberException(ResponseMessage.MEMBER_NOT_FOUND));

        List<TradeExecution> transactions = transactionRepository
                .findAllByMemberAndStockCodeOrderByExecutionTimeDesc(member, stockCode);

        if (transactions.isEmpty()) {
            throw new StrategyException(ResponseMessage.STOCK_NOT_FOUND);
        }

        var stockInfo = transactions.get(0).getStock().toDto();
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

        List<TransactionByStockItem> items = transactions.stream()
                .map(transaction -> {
                    var strategy = transaction.getStockOrder().getStrategy();
                    BigDecimal price = transaction.getPrice().setScale(2, java.math.RoundingMode.HALF_UP);
                    Integer qty = transaction.getQuantity();
                    BigDecimal amount = price.multiply(BigDecimal.valueOf(qty))
                            .setScale(2, java.math.RoundingMode.HALF_UP);

                    return new TransactionByStockItem(
                            "tr" + transaction.getId(),
                            transaction.getExecutionTime().format(formatter),
                            transaction.getTradeSide().name(),
                            new StrategyInfo(strategy.getId(), strategy.getStrategyName()),
                            qty,
                            price,
                            amount
                    );
                })
                .toList();

        return new GetTransactionsByStock(
                member.getMemberAccountNumber(),
                stockInfo.stockCode(),
                stockInfo.stockName(),
                items
        );
    }

    /** 주문 가능 금액. KIS 조회 대신 자체 계좌(예수금 − 묶인 금액)로 계산한다. 계좌가 없으면 개시한다. */
    @Override
    public OrderPossibleBalanceResponse getAvailableCash(Long memberId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MemberException(ResponseMessage.MEMBER_NOT_FOUND));
        Account account = accountOpeningService.openIfAbsent(member);
        return new OrderPossibleBalanceResponse(
                member.getMemberName(),
                member.getMemberAccountNumber(),
                account.availableCash()
        );
    }
}

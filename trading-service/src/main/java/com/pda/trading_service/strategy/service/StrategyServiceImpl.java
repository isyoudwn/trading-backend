package com.pda.trading_service.strategy.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pda.common_service.exception.AuthException;
import com.pda.common_service.exception.MemberException;
import com.pda.common_service.exception.ResourceNotFound;
import com.pda.common_service.exception.StrategyException;
import com.pda.common_service.exception.StrategyTemplatesException;
import com.pda.common_service.response.ResponseMessage;
import com.pda.common_service.stock.Stock;
import com.pda.common_service.stock.dto.StockInfo;
import com.pda.common_service.stock.repository.StockRepository;
import com.pda.common_service.user.domain.Member;
import com.pda.common_service.user.domain.dto.MemberDto;
import com.pda.common_service.user.repository.MemberRepository;
import com.pda.trading_service.strategy.controller.dto.StrategyResponse.ProfitDto;
import com.pda.trading_service.strategy.controller.dto.StrategyResponse.ProfitSeries;
import com.pda.trading_service.strategy.controller.dto.StrategyResponse.ReadStrategies;
import com.pda.trading_service.strategy.controller.dto.StrategyResponse.ReadStrategy;
import com.pda.trading_service.strategy.domain.Strategy;
import com.pda.trading_service.strategy.domain.StrategyCodeSummary;
import com.pda.trading_service.strategy.domain.StrategyExistedStatus;
import com.pda.trading_service.strategy.domain.StrategySummary;
import com.pda.trading_service.strategy.domain.dto.SimpleStrategy;
import com.pda.trading_service.strategy.domain.dto.StrategyDto;
import com.pda.trading_service.strategy.domain.dto.StrategyMetaDto;
import com.pda.trading_service.strategy.domain.dto.StrategySummaryDto;
import com.pda.trading_service.strategy.domain.dto.StrategyWithMemberDto;
import com.pda.trading_service.strategy.domain.mongodb.CustomStrategy;
import com.pda.trading_service.strategy.repository.jpa.StrategyCodeSummaryRepository;
import com.pda.trading_service.strategy.repository.jpa.StrategyRepository;
import com.pda.trading_service.strategy.repository.jpa.StrategySummaryRepository;
import com.pda.trading_service.strategy.repository.mongodb.CustomStrategyRepository;
import jakarta.transaction.Transactional;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class StrategyServiceImpl implements StrategyService {
    private final MemberRepository memberRepository;
    private final StrategyRepository strategyRepository;
    private final StockRepository stockRepository;
    private final ProfitCalculator profitCalculator;
    private final StrategySummaryService strategySummaryService;
    private final StrategySummaryRepository strategySummaryRepository;
    private final CustomStrategyRepository customStrategyRepository;
    private final StrategyCodeSummaryRepository strategyCodeSummaryRepository;

    @Override
    public ReadStrategies getStrategies(Long memberId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MemberException(ResponseMessage.MEMBER_NOT_FOUND));

        List<Strategy> strategies = strategyRepository.findAllByMemberAndStrategyExistedStatusOrderByCreatedAtDesc(
                member,
                StrategyExistedStatus.EXISTED
        );

        List<StrategyDto> strategyDtos = new ArrayList<>();

        for (Strategy strategy : strategies) {
            Stock stock = strategy.getStock();
            StockInfo stockInfo = stock.toDto();

            BigDecimal profitAmount = strategy.getStrategyProfitSummary()
                    .getStrategyProfitSummaryCurrentPrice()
                    .subtract(strategy.getStrategyProfitSummary().getStrategyProfitSummaryAvgBuyPrice());

            StrategyDto strategyDto = strategy.toDto(stockInfo, profitAmount);
            strategyDtos.add(strategyDto);
        }
        return new ReadStrategies(strategyDtos);
    }

    @Override
    public ReadStrategy getMonoStrategy(Long memberId, Long strategyId) {
        Strategy strategy = strategyRepository.findByIdAndStrategyExistedStatus(strategyId,
                        StrategyExistedStatus.EXISTED)
                .orElseThrow(() -> new StrategyException(ResponseMessage.STRATEGY_NOT_FOUND));

        if (!(Objects.equals(strategy.getMember().getId(), memberId))) {
            throw new AuthException(ResponseMessage.PERMISSION_DENY);
        }

        StrategySummary strategySummary = strategySummaryRepository.findByStrategy(strategy);
        StrategySummaryDto strategySummaryDto = strategySummary.toDto();

        BigDecimal allCumulativeProfit = profitCalculator.allCumulativeProfit(strategy);
        BigDecimal weekCumulativeProfit = profitCalculator.weekCumulativeProfit(strategy);
        ProfitDto strategyProfit = new ProfitDto(allCumulativeProfit, weekCumulativeProfit);
        ProfitSeries periodSeries = profitCalculator.getAllPeriodSeries(strategy);

        CustomStrategy customStrategy = customStrategyRepository.findByStrategyId(strategyId);

        Stock stock = strategy.getStock();

        StockInfo stockInfo = stock.toDto();
        SimpleStrategy simpleStrategy = strategy.toSimpleStrategyDto();

        StrategyCodeSummary strategyCodeSummary = strategyCodeSummaryRepository.findByStrategy(strategy);

        return new ReadStrategy(stockInfo, simpleStrategy, strategyProfit, customStrategy, periodSeries,
                strategySummaryDto, strategyCodeSummary.getCodeSummary());
    }

    @Override
    @Transactional
    public Strategy saveStrategyMeta(Long memberId, StrategyMetaDto strategyMeta) {
        Member member = memberRepository.findById(1L)
                .orElseThrow(() -> new MemberException(ResponseMessage.MEMBER_NOT_FOUND));

        Stock stock = stockRepository.findById(strategyMeta.stockId())
                .orElseThrow(() -> new ResourceNotFound(ResponseMessage.STOCK_NOT_FOUND));

        Strategy strategy = Strategy.create(stock, member, strategyMeta.strategyName());

        return strategyRepository.save(strategy);
    }

    @Override
    @Transactional
    public CustomStrategy saveStrategy(Long strategyMetaId, Map<String, Object> strategyJson) {
        try {
            CustomStrategy customStrategy = CustomStrategy.builder()
                    .strategyId(strategyMetaId)
                    .strategyName((String) strategyJson.get("strategy_name"))
                    .version((Integer) strategyJson.get("version"))
                    .meta((Map<String, Object>) strategyJson.get("meta"))
                    .buy((Map<String, Object>) strategyJson.get("buy"))
                    .sell((Map<String, Object>) strategyJson.get("sell"))
                    .createdAt(LocalDateTime.now())
                    .updatedAt(LocalDateTime.now())
                    .build();

            CustomStrategy savedCustomStrategy = customStrategyRepository.save(customStrategy);

            String jsonString = new ObjectMapper().writeValueAsString(strategyJson);

            strategySummaryService.generateSummaryAndSave(strategyMetaId, jsonString);

            return savedCustomStrategy;

        } catch (Exception e) {
            throw new StrategyTemplatesException(ResponseMessage.STRATEGY_SAVE_FAILED);
        }
    }

    @Override
    @Transactional
    public void deleteStrategyById(Long strategyId, Long memberId) {
        Strategy strategy = findStrategyById(strategyId);
        Member member = strategy.getMember();

        if (!Objects.equals(memberId, member.getId())) {
            throw new AuthException(ResponseMessage.PERMISSION_DENY);
        }

        strategy.update(
                strategy.getStock(),
                strategy.getStrategyName(),
                strategy.getStrategyActivatedStatus(),
                StrategyExistedStatus.DELETED,
                strategy.getStrategyProfitSummary()
        );

        customStrategyRepository.deleteByStrategyId(strategyId);
    }

    public Strategy findStrategyById(Long strategyId) {
        return strategyRepository.findById(strategyId)
                .orElseThrow(() -> new ResourceNotFound(ResponseMessage.STRATEGY_NOT_FOUND));
    }

    @Override
    // 체결 워커·스케줄러가 트랜잭션 밖에서 부르므로 지연 로딩(member, stock)을 위해 읽기 트랜잭션을 연다.
    @Transactional
    public StrategyWithMemberDto getStrategyWithMember(Long strategyId, Long memberId) {
        return findStrategyById(strategyId).tostrategyWithMemberDto();
    }
}

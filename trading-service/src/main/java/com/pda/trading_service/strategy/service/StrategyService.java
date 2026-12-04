package com.pda.trading_service.strategy.service;

import com.pda.common_service.user.domain.Member;
import com.pda.common_service.user.domain.dto.MemberDto;
import com.pda.trading_service.strategy.controller.dto.StrategyResponse.ReadStrategies;
import com.pda.trading_service.strategy.controller.dto.StrategyResponse.ReadStrategy;
import com.pda.trading_service.strategy.domain.Strategy;
import com.pda.trading_service.strategy.domain.dto.StrategyMetaDto;
import com.pda.trading_service.strategy.domain.dto.StrategyWithMemberDto;
import com.pda.trading_service.strategy.domain.mongodb.CustomStrategy;
import com.pda.trading_service.strategy.domain.mongodb.StrategyTemplate;
import java.util.Map;

public interface StrategyService {
    ReadStrategies getStrategies(Long memberId);
    ReadStrategy getMonoStrategy(Long memberId, Long strategyId);
    Strategy saveStrategyMeta(Long memberId, StrategyMetaDto strategyMeta);
    CustomStrategy saveStrategy(Long strategyMetaId, Map<String, Object> strategyJson);
    void deleteStrategyById(Long strategyId, Long memberId);
    Strategy findStrategyById(Long strategyId);
    StrategyWithMemberDto getStrategyWithMember(Long strategyId, Long memberId);
}

package com.pda.execution_service.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 가상 체결 가격. market-service가 Redis에 쌓는 1분봉({@code C:{종목}:1m}, 완성된 봉만 오른쪽에 추가)의 마지막 봉 종가를 쓴다.
 * 오늘 봉이 아니면(장 시작 직후, 시세 수집 중단) 가격이 없는 것으로 본다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LatestPriceReader {

    private static final String CANDLE_KEY_FORMAT = "C:%s:1m";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public Optional<BigDecimal> latestPrice(String stockCode, LocalDate today) {
        String raw = redisTemplate.opsForList().index(String.format(CANDLE_KEY_FORMAT, stockCode), -1);
        if (raw == null) {
            return Optional.empty();
        }
        try {
            JsonNode candle = objectMapper.readTree(raw);
            String time = candle.path("t").asText("");
            if (!time.startsWith(today.toString())) {
                return Optional.empty();
            }
            BigDecimal close = new BigDecimal(candle.path("c").asText("0"));
            return close.signum() > 0 ? Optional.of(close) : Optional.empty();
        } catch (Exception e) {
            log.warn("[체결계] 1분봉 해석 실패. stockCode={}, raw={}", stockCode, raw, e);
            return Optional.empty();
        }
    }
}

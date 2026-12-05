package com.pda.execution_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

class LatestPriceReaderTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 5);

    StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    ListOperations<String, String> listOps = mock(ListOperations.class);
    LatestPriceReader reader = new LatestPriceReader(redisTemplate, new ObjectMapper());

    @BeforeEach
    void setUp() {
        given(redisTemplate.opsForList()).willReturn(listOps);
    }

    @Test
    void 오늘_마지막_1분봉_종가를_체결가로_쓴다() {
        given(listOps.index("C:005930:1m", -1)).willReturn("{\"t\":\"2026-12-05T10:31:00\",\"o\":70000,\"c\":70100.0}");

        assertThat(reader.latestPrice("005930", TODAY)).hasValueSatisfying(
                price -> assertThat(price).isEqualByComparingTo("70100"));
    }

    @Test
    void 오늘_봉이_아니거나_봉이_없으면_가격이_없다() {
        given(listOps.index("C:005930:1m", -1)).willReturn("{\"t\":\"2026-12-04T15:30:00\",\"c\":70100.0}");
        given(listOps.index("C:000660:1m", -1)).willReturn(null);

        assertThat(reader.latestPrice("005930", TODAY)).isEmpty();
        assertThat(reader.latestPrice("000660", TODAY)).isEmpty();
    }
}

package com.pda.trading_service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pda.trading_service.order.security.StrategyOrderToken;
import com.pda.trading_service.order.service.OrderService;
import com.pda.trading_service.strategy.service.StrategyRunnerService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** 전략 Pod가 부르는 주문·중지 API는 그 전략의 토큰이 있어야 한다. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StrategyPodAuthTest {

    private static final String BODY =
            "{\"strategyId\":7,\"orderQuantity\":1,\"orderPrice\":70000,\"stockCode\":\"005930\",\"orderType\":\"BUY\"}";

    @Autowired MockMvc mockMvc;
    @Autowired StrategyOrderToken strategyOrderToken;

    @MockitoBean OrderService orderService;
    @MockitoBean StrategyRunnerService strategyRunnerService;

    @Test
    void 토큰이_없거나_다른_전략의_토큰이면_401() throws Exception {
        mockMvc.perform(post("/api/v1/order").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/order").contentType(MediaType.APPLICATION_JSON).content(BODY)
                        .header(StrategyOrderToken.HEADER, strategyOrderToken.issue(8L)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/order").contentType(MediaType.APPLICATION_JSON).content(BODY)
                        .header(StrategyOrderToken.HEADER, "not-base64!!"))
                .andExpect(status().isUnauthorized());

        then(orderService).should(never()).createOrder(any());
    }

    @Test
    void 자기_전략의_토큰이면_주문을_받는다() throws Exception {
        mockMvc.perform(post("/api/v1/order").contentType(MediaType.APPLICATION_JSON).content(BODY)
                        .header(StrategyOrderToken.HEADER, strategyOrderToken.issue(7L)))
                .andExpect(status().isCreated());

        then(orderService).should().createOrder(any());
    }

    @Test
    void 다른_전략의_토큰으로는_중지할_수_없다() throws Exception {
        mockMvc.perform(post("/api/v1/strategies/7/stop")
                        .header(StrategyOrderToken.HEADER, strategyOrderToken.issue(8L)))
                .andExpect(status().isUnauthorized());

        then(strategyRunnerService).should(never()).strategyStopByPod(anyLong());
        then(strategyRunnerService).should(never()).strategyStop(anyLong(), anyLong());
    }

    @Test
    void 자기_전략의_토큰이면_전략_주인으로_중지한다() throws Exception {
        mockMvc.perform(post("/api/v1/strategies/7/stop")
                        .header(StrategyOrderToken.HEADER, strategyOrderToken.issue(7L)))
                .andExpect(status().isOk());

        then(strategyRunnerService).should().strategyStopByPod(7L);
        then(strategyRunnerService).should(never()).strategyStop(anyLong(), anyLong());
    }
}

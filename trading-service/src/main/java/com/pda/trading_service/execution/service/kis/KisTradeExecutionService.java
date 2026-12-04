package com.pda.trading_service.execution.service.kis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pda.common_service.exception.ResourceNotFound;
import com.pda.common_service.repository.KisTokenReader;
import com.pda.common_service.response.ResponseMessage;
import com.pda.common_service.stock.Stock;
import com.pda.common_service.stock.repository.StockRepository;
import com.pda.common_service.user.domain.dto.MemberDto;
import com.pda.trading_service.strategy.domain.dto.StrategyMetaDto;
import com.pda.trading_service.strategy.domain.dto.StrategyWithMemberDto;
import com.pda.trading_service.execution.domain.TradeExecution;
import com.pda.trading_service.execution.domain.TradeExecutionStatus;
import com.pda.trading_service.order.domain.OrderStatus;
import com.pda.trading_service.order.domain.StockOrder;
import com.pda.trading_service.execution.repository.TradeExecutionRepository;
import com.pda.trading_service.execution.service.dto.KisDailyCcldResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class KisTradeExecutionService {

    private final KisTokenReader kisTokenReader;
    private final TradeExecutionRepository tradeExecutionRepository;
    private final WebClient webClient;
    private final StockRepository stockRepository;

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");

    /**
     * 일자별 체결내역 조회 (모의투자용)
     */
    public KisDailyCcldResponse getDailyExecution(LocalDate date, StrategyMetaDto strategyMetaDto, MemberDto memberInfo,
                                                  StockOrder stockOrder) {
        String formattedDate = date.format(DATE_FMT);

        String appKey = memberInfo.appKey();
        String appSecret = memberInfo.appSecret();
        String accessToken = kisTokenReader.getMemberAccessToken(memberInfo.id());
        String accountNo = memberInfo.memberAccountNumber();
        String stockCode = strategyMetaDto.stockId();
        String orderNo = stockOrder.getTradeId();

        log.info("""
                [KIS 요청 파라미터]
                CANO={} 
                ACNT_PRDT_CD=01 
                INQR_STRT_DT={} 
                INQR_END_DT={} 
                SLL_BUY_DVSN_CD=00 
                PDNO={} 
                ODNO={} 
                ORD_GNO_BRNO=00000 
                INQR_DVSN_3=00 
                INQR_DVSN_1=0 
                CTX_AREA_FK100='' 
                CTX_AREA_NK100=''
                """, accountNo, formattedDate, formattedDate, stockCode, orderNo);

        log.info("[KIS 요청 헤더] appKey={}, appSecret(길이)={}, accessToken(앞6자리)={}",
                appKey, appSecret.length(), accessToken != null ? accessToken.substring(0, 6) : "null");

        try {
            return webClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/uapi/domestic-stock/v1/trading/inquire-daily-ccld")
                            .queryParam("CANO", accountNo)
                            .queryParam("ACNT_PRDT_CD", "01")
                            .queryParam("INQR_STRT_DT", formattedDate)
                            .queryParam("INQR_END_DT", formattedDate)
                            .queryParam("SLL_BUY_DVSN_CD", "00")
                            .queryParam("CCLD_DVSN", "00")
                            .queryParam("PDNO", stockCode)
                            .queryParam("ODNO", orderNo)
                            .queryParam("ORD_GNO_BRNO", "00000")
                            .queryParam("INQR_DVSN", "0")
                            .queryParam("INQR_DVSN_3", "00")
                            .queryParam("INQR_DVSN_1", "0")
                            .queryParam("CTX_AREA_FK100", "")
                            .queryParam("CTX_AREA_NK100", "")
                            .build())
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .header("Authorization", "Bearer " + accessToken)
                    .header("appkey", appKey)
                    .header("appsecret", appSecret)
                    .header("tr_id", "VTTC0081R") // 모의투자용 체결내역조회 TR
                    .retrieve()
                    .bodyToMono(String.class)
                    .doOnNext(raw -> log.info("[KIS 응답 원문]: {}", raw))
                    .map(body -> {
                        try {
                            ObjectMapper mapper = new ObjectMapper();
                            JsonNode root = mapper.readTree(body);
                            return mapper.readValue(body, KisDailyCcldResponse.class);

                        } catch (Exception e) {
                            log.error("[KIS 파싱 실패]: {}", e.getMessage());
                            return null;
                        }
                    })
                    .delaySubscription(Duration.ofMillis(1000))
                    .retryWhen(
                            Retry.backoff(3, Duration.ofMillis(500))
                                    .filter(e -> {
                                        if (e instanceof WebClientResponseException we) {
                                            log.warn("[KIS] 응답 오류 코드: {}", we.getStatusCode());
                                            return true;
                                        }
                                        String msg = e.getMessage();
                                        return msg != null && (
                                                msg.contains("EGW00201") ||
                                                        msg.contains("EGW00123") ||
                                                        msg.contains("EGW00111")
                                        );
                                    })
                                    .onRetryExhaustedThrow((spec, signal) ->
                                            new RuntimeException("[KIS] 재시도 초과: " + signal.failure().getMessage()))
                    )
                    .doOnNext(res -> log.info("[KIS] 체결내역 응답 수신 - {}건",
                            res != null && res.output1() != null ? res.output1().size() : 0))
                    .doOnError(err -> log.error("[KIS] API 호출 실패: {}", err.getMessage()))
                    .block();

        } catch (Exception e) {
            log.error("[KIS] 예외 발생: {}", e.getMessage(), e);
            return null;
        }
    }

    public TradeExecution checkTradeExecution(StockOrder stockOrder, LocalDate date,
                                              StrategyWithMemberDto strategyWithMember) {
        StrategyMetaDto strategyMetaDto = strategyWithMember.strategyMetaDto();
        MemberDto memberDto = strategyWithMember.memberDto();

        log.info("[KIS] 체결내역 조회 일자: {}", date);

        if (tradeExecutionRepository.existsByStockOrder(stockOrder)) {
            log.warn("[중복 차단] 주문({})에 대한 체결정보 이미 존재 → 생성 스킵", stockOrder.getTradeId());
            return null;
        }

        // ✅ 2️⃣ KIS API 호출
        KisDailyCcldResponse response = getDailyExecution(date, strategyMetaDto, memberDto, stockOrder);
        if (response == null || response.output1() == null) {
            log.warn("[KIS] 체결내역 응답이 비어있음 → 처리 없음");
            return null;
        }

        var orderData = response.output1().stream()
                .filter(o -> o.orderNo().equals(stockOrder.getTradeId()))
                .findFirst();

        if (orderData.isEmpty()) {
            log.info("[KIS] 주문번호({})에 대한 체결 없음 → 스킵", stockOrder.getTradeId());
            return null;
        }

        var info = orderData.get();
        int orderedQty = Integer.parseInt(info.orderQuantity());
        int filledQty = Integer.parseInt(info.filledQuantity());
        double avgPrice = Double.parseDouble(info.avgPrice());

        if (filledQty == 0 || filledQty < orderedQty) {
            log.debug("[KIS] 아직 전량 체결되지 않음 → 재시도 대기");
            return null;
        }

        var status = TradeExecutionStatus.FILLED;
        var orderStatus = OrderStatus.FILLED;
        stockOrder.updateStatus(orderStatus);

        log.info("[KIS 체결완료] 주문={} / 수량={} / 평균단가={}", stockOrder.getTradeId(), filledQty, avgPrice);

        var stock = stockRepository.findById(strategyMetaDto.stockId())
                .orElseThrow(() -> new ResourceNotFound(ResponseMessage.STOCK_NOT_FOUND));

        return TradeExecution.create(stockOrder, status, filledQty, avgPrice, stock);
    }
}

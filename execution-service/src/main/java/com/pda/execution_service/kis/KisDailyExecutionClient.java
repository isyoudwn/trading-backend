package com.pda.execution_service.kis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pda.common_service.repository.KisTokenReader;
import com.pda.common_service.user.domain.Member;
import com.pda.execution_service.kis.dto.KisDailyCcldResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.util.retry.Retry;

/**
 * KIS 일별 주문체결 조회(모의투자 VTTC0081R). 구 trading-service KisTradeExecutionService의 조회 부분.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KisDailyExecutionClient {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final KisTokenReader kisTokenReader;
    private final WebClient webClient;
    private final ObjectMapper objectMapper;

    /**
     * 주문 하나의 전량 체결 결과를 조회한다. 아직 전량 체결 전이거나 조회에 실패하면 empty.
     */
    public Optional<KisFill> findFullFill(Member member, LocalDate orderDate, String stockCode, String orderNo) {
        KisDailyCcldResponse response = getDailyExecution(member, orderDate, stockCode, orderNo);
        if (response == null || response.output1() == null) {
            log.warn("[KIS] 체결내역 응답이 비어있음. orderNo={}", orderNo);
            return Optional.empty();
        }

        var orderData = response.output1().stream()
                .filter(o -> orderNo.equals(o.orderNo()))
                .findFirst();
        if (orderData.isEmpty()) {
            log.info("[KIS] 주문번호({})에 대한 체결 없음", orderNo);
            return Optional.empty();
        }

        var info = orderData.get();
        int orderedQty = Integer.parseInt(info.orderQuantity());
        int filledQty = Integer.parseInt(info.filledQuantity());
        double avgPrice = Double.parseDouble(info.avgPrice());

        if (filledQty == 0 || filledQty < orderedQty) {
            log.debug("[KIS] 아직 전량 체결되지 않음. orderNo={}, filled={}/{}", orderNo, filledQty, orderedQty);
            return Optional.empty();
        }
        return Optional.of(new KisFill(filledQty, avgPrice));
    }

    private KisDailyCcldResponse getDailyExecution(Member member, LocalDate date, String stockCode, String orderNo) {
        String formattedDate = date.format(DATE_FMT);
        String accessToken = kisTokenReader.getMemberAccessToken(member.getId());

        log.info("[KIS 체결조회] date={}, stockCode={}, orderNo={}", formattedDate, stockCode, orderNo);

        try {
            return webClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/uapi/domestic-stock/v1/trading/inquire-daily-ccld")
                            .queryParam("CANO", member.getMemberAccountNumber())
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
                    .header("appkey", member.getMemberAppKey())
                    .header("appsecret", member.getMemberAppSecret())
                    .header("tr_id", "VTTC0081R") // 모의투자용 체결내역조회 TR
                    .retrieve()
                    .bodyToMono(String.class)
                    .map(body -> {
                        try {
                            return objectMapper.readValue(body, KisDailyCcldResponse.class);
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
                    .doOnError(err -> log.error("[KIS] API 호출 실패: {}", err.getMessage()))
                    .block();

        } catch (Exception e) {
            log.error("[KIS] 예외 발생: {}", e.getMessage(), e);
            return null;
        }
    }

    /** 전량 체결 결과. */
    public record KisFill(int filledQuantity, double avgPrice) {
    }
}

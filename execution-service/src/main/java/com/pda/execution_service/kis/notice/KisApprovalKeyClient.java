package com.pda.execution_service.kis.notice;

import com.fasterxml.jackson.databind.JsonNode;
import com.pda.common_service.user.domain.Member;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * 회원 앱키로 KIS WebSocket 접속키(approval_key)를 발급한다. 체결통보는 그 계좌 주인의 앱키로 받은 접속키가 필요하다.
 * 접속키는 24시간 유효하므로 23시간 동안 메모리에 둔다.
 */
@Component
@RequiredArgsConstructor
public class KisApprovalKeyClient {

    private static final Duration CACHE_TTL = Duration.ofHours(23);

    private final WebClient webClient;
    private final Clock clock;
    private final Map<Long, Cached> cache = new ConcurrentHashMap<>();

    private record Cached(String key, Instant expiresAt) {
    }

    public String approvalKey(Member member) {
        Instant now = clock.instant();
        Cached cached = cache.get(member.getId());
        if (cached != null && cached.expiresAt().isAfter(now)) {
            return cached.key();
        }
        JsonNode response = webClient.post()
                .uri("/oauth2/Approval")
                .bodyValue(Map.of(
                        "grant_type", "client_credentials",
                        "appkey", member.getMemberAppKey(),
                        "secretkey", member.getMemberAppSecret()))
                .retrieve()
                .bodyToMono(JsonNode.class)
                .block(Duration.ofSeconds(10));
        String key = response == null ? null : response.path("approval_key").asText(null);
        if (key == null || key.isBlank()) {
            throw new IllegalStateException("KIS 접속키 발급 실패. memberId=" + member.getId());
        }
        cache.put(member.getId(), new Cached(key, now.plus(CACHE_TTL)));
        return key;
    }

    public void evict(Long memberId) {
        cache.remove(memberId);
    }
}

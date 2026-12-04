package com.pda.trading_service.order.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 전략 Pod가 주문할 때 쓰는 전략별 토큰. 토큰 = HMAC-SHA256(서버 비밀키, 전략 ID).
 * Pod를 띄울 때 그 전략의 토큰만 넣어 주므로, 한 Pod는 자기 전략으로만 주문할 수 있다.
 * 비밀키를 바꾸면 이미 떠 있는 Pod의 토큰은 모두 무효가 된다.
 */
@Component
public class StrategyOrderToken {

    public static final String HEADER = "X-Strategy-Token";
    private static final String ALGORITHM = "HmacSHA256";
    private static final int MIN_SECRET_BYTES = 32;

    private final SecretKeySpec key;

    public StrategyOrderToken(@Value("${strategy.order-token.secret}") String secret) {
        byte[] bytes = secret == null ? new byte[0] : secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("strategy.order-token.secret은 32바이트 이상이어야 한다");
        }
        this.key = new SecretKeySpec(bytes, ALGORITHM);
    }

    public String issue(Long strategyId) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(mac(strategyId));
    }

    public boolean verify(Long strategyId, String token) {
        if (strategyId == null || token == null || token.isBlank()) {
            return false;
        }
        byte[] given;
        try {
            given = Base64.getUrlDecoder().decode(token);
        } catch (IllegalArgumentException e) {
            return false;
        }
        return MessageDigest.isEqual(mac(strategyId), given);
    }

    private byte[] mac(Long strategyId) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return mac.doFinal(("strategy-order:" + strategyId).getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}

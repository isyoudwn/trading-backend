package com.pda.execution_service.kis.notice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * KIS 실시간 체결통보(H0STCNI9 모의 / H0STCNI0 실전) 메시지 해석.
 * <ul>
 *   <li>JSON: 구독 응답(복호화용 key·iv 포함) 또는 PINGPONG</li>
 *   <li>데이터: {@code 암호화여부|TR_ID|건수|본문}. 체결통보 본문은 AES-256-CBC로 암호화돼 온다</li>
 * </ul>
 * 본문 필드는 '^'로 구분되고 순서는 KIS 문서 기준(0 고객ID, 1 계좌번호, 2 주문번호, ..., 13 체결여부).
 * 통보는 "이 주문을 지금 조회하라"는 신호로만 쓰므로 주문번호만 믿는다. 수량·가격은 KIS 체결 조회 결과를 쓴다.
 */
public class KisFillNoticeParser {

    private static final int FIELDS_PER_RECORD_MIN = 14;
    private static final int IDX_ACCOUNT_NO = 1;
    private static final int IDX_ORDER_NO = 2;
    private static final int IDX_STOCK_CODE = 8;
    private static final int IDX_FILLED_YN = 13;

    private final ObjectMapper objectMapper;
    private final String trId;

    public KisFillNoticeParser(ObjectMapper objectMapper, String trId) {
        this.objectMapper = objectMapper;
        this.trId = trId;
    }

    public sealed interface Message permits Ping, Subscribed, Notices, Ignored {
    }

    /** 서버가 보낸 PINGPONG. 받은 그대로 돌려보내야 연결이 유지된다. */
    public record Ping(String raw) implements Message {
    }

    /** 구독 성공. 이후 암호화된 본문을 이 key·iv로 푼다. */
    public record Subscribed(String key, String iv) implements Message {
    }

    public record Notices(List<Notice> notices) implements Message {
    }

    public record Ignored(String reason) implements Message {
    }

    /** filled = 체결 통보(체결여부 2). 아니면 접수·정정·취소·거부 통보. */
    public record Notice(String accountNo, String orderNo, String stockCode, boolean filled) {
    }

    public Message parse(String raw, String key, String iv) {
        if (raw == null || raw.isBlank()) {
            return new Ignored("빈 메시지");
        }
        char first = raw.charAt(0);
        if (first == '{') {
            return parseControl(raw);
        }
        if (first != '0' && first != '1') {
            return new Ignored("알 수 없는 형식");
        }
        String[] parts = raw.split("\\|", 4);
        if (parts.length < 4 || !trId.equals(parts[1])) {
            return new Ignored("체결통보가 아님");
        }
        String body = parts[3];
        if (first == '1') {
            if (key == null || iv == null) {
                return new Ignored("복호화 키 없음");
            }
            body = decrypt(body, key, iv);
        }
        int count = parseCount(parts[2]);
        String[] fields = body.split("\\^", -1);
        int perRecord = fields.length / count;
        if (perRecord < FIELDS_PER_RECORD_MIN) {
            return new Ignored("필드 수 부족: " + fields.length);
        }
        List<Notice> notices = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int base = i * perRecord;
            notices.add(new Notice(
                    fields[base + IDX_ACCOUNT_NO],
                    fields[base + IDX_ORDER_NO],
                    fields[base + IDX_STOCK_CODE],
                    "2".equals(fields[base + IDX_FILLED_YN])));
        }
        return new Notices(notices);
    }

    private Message parseControl(String raw) {
        try {
            JsonNode root = objectMapper.readTree(raw);
            String id = root.path("header").path("tr_id").asText("");
            if ("PINGPONG".equals(id)) {
                return new Ping(raw);
            }
            JsonNode body = root.path("body");
            String rtCd = body.path("rt_cd").asText("");
            if (!"0".equals(rtCd)) {
                return new Ignored("구독 실패: " + body.path("msg1").asText(""));
            }
            JsonNode output = body.path("output");
            if (output.hasNonNull("key") && output.hasNonNull("iv")) {
                return new Subscribed(output.get("key").asText(), output.get("iv").asText());
            }
            return new Ignored("제어 메시지: " + body.path("msg1").asText(""));
        } catch (Exception e) {
            return new Ignored("JSON 해석 실패");
        }
    }

    static String decrypt(String base64, String key, String iv) {
        try {
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE,
                    new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "AES"),
                    new IvParameterSpec(iv.getBytes(StandardCharsets.UTF_8)));
            return new String(cipher.doFinal(Base64.getDecoder().decode(base64)), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("체결통보 복호화 실패", e);
        }
    }

    private static int parseCount(String count) {
        try {
            return Math.max(1, Integer.parseInt(count));
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    /** 앞자리 0을 뗀 주문번호. 통보와 주문 응답의 자릿수가 달라도 비교할 수 있게 한다. */
    public static String normalizeOrderNo(String orderNo) {
        if (orderNo == null) {
            return "";
        }
        String trimmed = orderNo.trim().replaceFirst("^0+", "");
        return trimmed.isEmpty() ? "0" : trimmed;
    }
}

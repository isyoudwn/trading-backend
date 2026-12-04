package com.pda.execution_service.kis.notice;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pda.execution_service.kis.notice.KisFillNoticeParser.Ignored;
import com.pda.execution_service.kis.notice.KisFillNoticeParser.Notice;
import com.pda.execution_service.kis.notice.KisFillNoticeParser.Notices;
import com.pda.execution_service.kis.notice.KisFillNoticeParser.Ping;
import com.pda.execution_service.kis.notice.KisFillNoticeParser.Subscribed;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

class KisFillNoticeParserTest {

    static final String KEY = "abcdefghijklmnopqrstuvwxyz123456";
    static final String IV = "1234567890abcdef";
    // 0 고객ID ^ 1 계좌 ^ 2 주문번호 ^ 3 원주문 ^ 4 매도매수 ^ 5 정정 ^ 6 주문종류 ^ 7 조건 ^ 8 종목 ^ 9 체결수량
    // ^ 10 체결단가 ^ 11 체결시각 ^ 12 거부 ^ 13 체결여부(2=체결) ^ 14 접수 ^ ...
    static final String FILLED_BODY =
            "hts01^5012345601^0000012345^^02^0^01^0^005930^10^70000^093001^0^2^2^00950^10^테스터^삼성전자^10^^삼성전자^70000";

    final KisFillNoticeParser parser = new KisFillNoticeParser(new ObjectMapper(), "H0STCNI9");

    @Test
    void 암호화된_체결통보를_풀어_주문번호와_체결여부를_읽는다() throws Exception {
        String raw = "1|H0STCNI9|001|" + encrypt(FILLED_BODY);

        var message = parser.parse(raw, KEY, IV);

        assertThat(message).isInstanceOf(Notices.class);
        Notice notice = ((Notices) message).notices().get(0);
        assertThat(notice.orderNo()).isEqualTo("0000012345");
        assertThat(notice.accountNo()).isEqualTo("5012345601");
        assertThat(notice.stockCode()).isEqualTo("005930");
        assertThat(notice.filled()).isTrue();
    }

    @Test
    void 평문_통보와_접수_통보도_읽는다() {
        String accepted = FILLED_BODY.replace("^0^2^2^", "^0^1^2^");

        var message = parser.parse("0|H0STCNI9|001|" + accepted, null, null);

        assertThat(((Notices) message).notices().get(0).filled()).isFalse();
    }

    @Test
    void 구독_응답에서_복호화_키를_얻고_PINGPONG은_그대로_돌려준다() {
        var subscribed = parser.parse("""
                {"header":{"tr_id":"H0STCNI9","tr_key":"hts01","encrypt":"N"},
                 "body":{"rt_cd":"0","msg_cd":"OPSP0000","msg1":"SUBSCRIBE SUCCESS","output":{"iv":"%s","key":"%s"}}}
                """.formatted(IV, KEY), null, null);
        assertThat(subscribed).isEqualTo(new Subscribed(KEY, IV));

        String ping = "{\"header\":{\"tr_id\":\"PINGPONG\",\"datetime\":\"20261204093000\"}}";
        assertThat(parser.parse(ping, null, null)).isEqualTo(new Ping(ping));
    }

    @Test
    void 다른_TR이나_키_없는_암호문은_무시한다() {
        assertThat(parser.parse("0|H0STCNT0|001|005930^093000^70000", null, null)).isInstanceOf(Ignored.class);
        assertThat(parser.parse("1|H0STCNI9|001|abcd", null, null)).isInstanceOf(Ignored.class);
        assertThat(parser.parse("{\"body\":{\"rt_cd\":\"1\",\"msg1\":\"invalid approval\"}}", null, null))
                .isInstanceOf(Ignored.class);
    }

    @Test
    void 주문번호는_앞자리_0을_떼고_비교한다() {
        assertThat(KisFillNoticeParser.normalizeOrderNo("0000012345")).isEqualTo("12345");
        assertThat(KisFillNoticeParser.normalizeOrderNo("12345")).isEqualTo("12345");
        assertThat(KisFillNoticeParser.normalizeOrderNo("0000")).isEqualTo("0");
    }

    static String encrypt(String plain) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(KEY.getBytes(StandardCharsets.UTF_8), "AES"),
                new IvParameterSpec(IV.getBytes(StandardCharsets.UTF_8)));
        return Base64.getEncoder().encodeToString(cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8)));
    }
}

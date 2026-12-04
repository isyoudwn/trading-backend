package com.pda.execution_service.kis.notice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pda.execution_service.kis.notice.KisFillNoticeParser.Notice;
import java.net.http.WebSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** 실제 KIS 대신 WebSocket을 목으로 두고 세션의 구독·PINGPONG·통보 전달을 확인한다. */
class KisFillNoticeSessionTest {

    final ObjectMapper objectMapper = new ObjectMapper();
    final List<Notice> received = new ArrayList<>();
    final KisFillNoticeSession session = new KisFillNoticeSession(1L, "hts01", "approval-key", "H0STCNI9",
            new KisFillNoticeParser(objectMapper, "H0STCNI9"), objectMapper, received::add);
    final WebSocket ws = mock(WebSocket.class);

    KisFillNoticeSessionTest() {
        given(ws.sendText(anyString(), anyBoolean())).willReturn(CompletableFuture.completedFuture(ws));
    }

    @Test
    void 연결되면_HTS_ID로_구독한다() throws Exception {
        session.onOpen(ws);

        ArgumentCaptor<String> sent = ArgumentCaptor.forClass(String.class);
        verify(ws).sendText(sent.capture(), eq(true));
        JsonNode message = objectMapper.readTree(sent.getValue());
        assertThat(message.at("/header/approval_key").asText()).isEqualTo("approval-key");
        assertThat(message.at("/header/tr_type").asText()).isEqualTo("1");
        assertThat(message.at("/body/input/tr_id").asText()).isEqualTo("H0STCNI9");
        assertThat(message.at("/body/input/tr_key").asText()).isEqualTo("hts01");
        assertThat(session.isOpen()).isTrue();
    }

    @Test
    void 구독_응답의_키로_나눠_온_암호문을_풀어_통보를_넘기고_PINGPONG에_답한다() throws Exception {
        session.onOpen(ws);
        session.onText(ws, """
                {"header":{"tr_id":"H0STCNI9"},"body":{"rt_cd":"0","msg1":"SUBSCRIBE SUCCESS",
                "output":{"iv":"%s","key":"%s"}}}""".formatted(KisFillNoticeParserTest.IV, KisFillNoticeParserTest.KEY),
                true);

        String raw = "1|H0STCNI9|001|" + KisFillNoticeParserTest.encrypt(KisFillNoticeParserTest.FILLED_BODY);
        int half = raw.length() / 2;
        session.onText(ws, raw.substring(0, half), false);
        assertThat(received).isEmpty();
        session.onText(ws, raw.substring(half), true);

        assertThat(received).hasSize(1);
        assertThat(received.get(0).orderNo()).isEqualTo("0000012345");

        String ping = "{\"header\":{\"tr_id\":\"PINGPONG\",\"datetime\":\"20261204093000\"}}";
        session.onText(ws, ping, true);
        verify(ws).sendText(ping, true);
    }

    @Test
    void 끊기면_닫힌_상태가_된다() {
        session.onOpen(ws);
        session.onClose(ws, 1006, "abnormal");
        assertThat(session.isOpen()).isFalse();
    }
}

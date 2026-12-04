package com.pda.execution_service.kis.notice;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pda.execution_service.kis.notice.KisFillNoticeParser.Ignored;
import com.pda.execution_service.kis.notice.KisFillNoticeParser.Message;
import com.pda.execution_service.kis.notice.KisFillNoticeParser.Notice;
import com.pda.execution_service.kis.notice.KisFillNoticeParser.Notices;
import com.pda.execution_service.kis.notice.KisFillNoticeParser.Ping;
import com.pda.execution_service.kis.notice.KisFillNoticeParser.Subscribed;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;

/**
 * 회원 한 명의 KIS 체결통보 WebSocket 연결. 연결되면 HTS ID로 구독하고, 받은 통보를 콜백으로 넘긴다.
 * 끊기면 닫힌 상태로 남고, 다시 연결하는 건 {@link KisFillNoticeManager}가 한다.
 */
@Slf4j
class KisFillNoticeSession implements WebSocket.Listener {

    private final Long memberId;
    private final String htsId;
    private final String approvalKey;
    private final String trId;
    private final KisFillNoticeParser parser;
    private final ObjectMapper objectMapper;
    private final Consumer<Notice> onNotice;
    private final StringBuilder buffer = new StringBuilder();

    private volatile WebSocket webSocket;
    private volatile boolean closed;
    private volatile String aesKey;
    private volatile String aesIv;

    KisFillNoticeSession(Long memberId, String htsId, String approvalKey, String trId,
                         KisFillNoticeParser parser, ObjectMapper objectMapper, Consumer<Notice> onNotice) {
        this.memberId = memberId;
        this.htsId = htsId;
        this.approvalKey = approvalKey;
        this.trId = trId;
        this.parser = parser;
        this.objectMapper = objectMapper;
        this.onNotice = onNotice;
    }

    void connect(HttpClient httpClient, URI uri) throws Exception {
        httpClient.newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .buildAsync(uri, this)
                .get(15, TimeUnit.SECONDS);
    }

    boolean isOpen() {
        WebSocket ws = webSocket;
        return !closed && ws != null && !ws.isOutputClosed() && !ws.isInputClosed();
    }

    void close() {
        closed = true;
        WebSocket ws = webSocket;
        if (ws != null && !ws.isOutputClosed()) {
            ws.sendClose(WebSocket.NORMAL_CLOSURE, "").exceptionally(e -> {
                ws.abort();
                return null;
            });
        }
    }

    @Override
    public void onOpen(WebSocket webSocket) {
        this.webSocket = webSocket;
        webSocket.sendText(subscribeMessage(), true);
        log.info("[체결통보] 연결, 구독 요청. memberId={}", memberId);
        webSocket.request(1);
    }

    @Override
    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
        buffer.append(data);
        if (last) {
            String raw = buffer.toString();
            buffer.setLength(0);
            try {
                handle(webSocket, raw);
            } catch (Exception e) {
                log.error("[체결통보] 메시지 처리 실패. memberId={}", memberId, e);
            }
        }
        webSocket.request(1);
        return null;
    }

    @Override
    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
        closed = true;
        log.warn("[체결통보] 연결 끊김. memberId={}, code={}, reason={}", memberId, statusCode, reason);
        return null;
    }

    @Override
    public void onError(WebSocket webSocket, Throwable error) {
        closed = true;
        log.warn("[체결통보] 연결 오류. memberId={}", memberId, error);
    }

    private void handle(WebSocket webSocket, String raw) {
        Message message = parser.parse(raw, aesKey, aesIv);
        if (message instanceof Ping ping) {
            webSocket.sendText(ping.raw(), true);
        } else if (message instanceof Subscribed subscribed) {
            aesKey = subscribed.key();
            aesIv = subscribed.iv();
            log.info("[체결통보] 구독 완료. memberId={}", memberId);
        } else if (message instanceof Notices notices) {
            notices.notices().forEach(onNotice);
        } else if (message instanceof Ignored ignored) {
            log.debug("[체결통보] 무시. memberId={}, reason={}", memberId, ignored.reason());
        }
    }

    private String subscribeMessage() {
        try {
            return objectMapper.writeValueAsString(Map.of(
                    "header", Map.of(
                            "approval_key", approvalKey,
                            "custtype", "P",
                            "tr_type", "1",
                            "content-type", "utf-8"),
                    "body", Map.of("input", Map.of("tr_id", trId, "tr_key", htsId))));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}

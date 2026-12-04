package com.pda.execution_service.kis.notice;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pda.common_service.user.domain.Member;
import com.pda.common_service.user.repository.MemberRepository;
import com.pda.execution_service.domain.ExecutionOrderStatus;
import com.pda.execution_service.kis.notice.KisFillNoticeParser.Notice;
import com.pda.execution_service.repository.ExecutionOrderRepository;
import com.pda.execution_service.service.ExecutionCheckService;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * KIS 실시간 체결통보 연결 관리 (b2).
 * <p>
 * 체결 대기 주문이 있고 HTS ID가 등록된 회원마다 WebSocket 하나를 열어 둔다. 통보가 오면 그 주문을 바로 KIS 체결 조회해서
 * 기존 경로({@code ExecutionRecorder.recordFill})로 반영한다. 통보는 신호로만 쓰므로 부분체결·중복 통보·재연결 중
 * 놓친 통보도 안전하다. 놓친 통보는 기존 폴링이 잡는다.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "execution.notice.enabled", havingValue = "true")
public class KisFillNoticeManager {

    private static final LocalTime OPEN = LocalTime.of(8, 55);
    private static final LocalTime CLOSE = LocalTime.of(15, 45);

    private final ExecutionOrderRepository executionOrderRepository;
    private final MemberRepository memberRepository;
    private final KisApprovalKeyClient approvalKeyClient;
    private final ExecutionCheckService executionCheckService;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final URI wsUri;
    private final String trId;
    private final KisFillNoticeParser parser;
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ExecutorService checkExecutor = Executors.newFixedThreadPool(2);
    private final Map<Long, KisFillNoticeSession> sessions = new ConcurrentHashMap<>();

    public KisFillNoticeManager(ExecutionOrderRepository executionOrderRepository,
                                MemberRepository memberRepository,
                                KisApprovalKeyClient approvalKeyClient,
                                ExecutionCheckService executionCheckService,
                                ObjectMapper objectMapper,
                                Clock clock,
                                @Value("${execution.notice.ws-url:ws://ops.koreainvestment.com:31000}") String wsUrl,
                                @Value("${execution.notice.tr-id:H0STCNI9}") String trId) {
        this.executionOrderRepository = executionOrderRepository;
        this.memberRepository = memberRepository;
        this.approvalKeyClient = approvalKeyClient;
        this.executionCheckService = executionCheckService;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.wsUri = URI.create(wsUrl);
        this.trId = trId;
        this.parser = new KisFillNoticeParser(objectMapper, trId);
    }

    /** 대기 주문이 있는 회원은 연결을 열고(끊겼으면 다시), 없는 회원은 닫는다. 장 밖에서는 모두 닫는다. */
    @Scheduled(fixedDelayString = "${execution.notice.reconcile-interval:30s}")
    public void reconcile() {
        LocalTime time = LocalTime.now(clock);
        if (time.isBefore(OPEN) || time.isAfter(CLOSE)) {
            closeAll();
            return;
        }
        Set<Long> wanted = new HashSet<>(executionOrderRepository.findMemberIdsByStatus(ExecutionOrderStatus.WAITING));
        sessions.entrySet().removeIf(entry -> {
            if (wanted.contains(entry.getKey()) && entry.getValue().isOpen()) {
                return false;
            }
            entry.getValue().close();
            return true;
        });
        for (Long memberId : wanted) {
            if (!sessions.containsKey(memberId)) {
                memberRepository.findById(memberId).ifPresent(this::open);
            }
        }
    }

    int openSessionCount() {
        return (int) sessions.values().stream().filter(KisFillNoticeSession::isOpen).count();
    }

    private void open(Member member) {
        if (member.getHtsId() == null) {
            return;
        }
        try {
            String approvalKey = approvalKeyClient.approvalKey(member);
            KisFillNoticeSession session = new KisFillNoticeSession(member.getId(), member.getHtsId(), approvalKey,
                    trId, parser, objectMapper, notice -> onNotice(member.getId(), notice));
            session.connect(httpClient, wsUri);
            sessions.put(member.getId(), session);
        } catch (Exception e) {
            // 접속키가 만료됐을 수 있으니 다음엔 새로 받는다. 그동안은 폴링이 체결을 확인한다.
            approvalKeyClient.evict(member.getId());
            log.warn("[체결통보] 연결 실패 → 폴링으로 확인. memberId={}, error={}", member.getId(), e.toString());
        }
    }

    private void onNotice(Long memberId, Notice notice) {
        log.info("[체결통보] 수신. memberId={}, orderNo={}, filled={}", memberId, notice.orderNo(), notice.filled());
        checkExecutor.submit(() -> {
            try {
                executionCheckService.checkByNotice(memberId, notice.orderNo());
            } catch (Exception e) {
                log.error("[체결통보] 통보 후 체결 확인 실패. memberId={}, orderNo={}", memberId, notice.orderNo(), e);
            }
        });
    }

    private void closeAll() {
        sessions.values().forEach(KisFillNoticeSession::close);
        sessions.clear();
    }

    @PreDestroy
    void shutdown() {
        closeAll();
        checkExecutor.shutdownNow();
    }
}

package com.pda.execution_service.kis.notice;

import static org.assertj.core.api.Assertions.assertThat;

import com.pda.common_service.user.domain.Member;
import com.pda.common_service.user.repository.MemberRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** 체결통보를 켰을 때 빈이 뜨고, HTS ID가 없는 회원은 연결하지 않는다. */
@SpringBootTest(properties = {"execution.notice.enabled=true", "execution.notice.reconcile-interval=1h"})
@ActiveProfiles("test")
class KisFillNoticeManagerWiringTest {

    @Autowired KisFillNoticeManager manager;
    @Autowired MemberRepository memberRepository;

    @Test
    void 켜면_빈이_뜨고_HTS_ID_없는_회원은_연결하지_않는다() {
        Member member = Member.create("notice-wiring", "pw", "테스터", "12345678-01", "app-key", "app-secret");
        assertThat(member.getHtsId()).isNull();
        member.updateHtsId("  ");
        assertThat(member.getHtsId()).isNull();
        memberRepository.save(member);

        manager.reconcile();

        assertThat(manager.openSessionCount()).isZero();
    }
}

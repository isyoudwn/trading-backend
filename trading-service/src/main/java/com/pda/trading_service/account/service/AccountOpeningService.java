package com.pda.trading_service.account.service;

import com.pda.common_service.exception.OrderException;
import com.pda.common_service.response.ResponseMessage;
import com.pda.common_service.user.domain.Member;
import com.pda.trading_service.account.domain.Account;
import com.pda.trading_service.account.repository.AccountRepository;
import com.pda.trading_service.account.service.kis.KisBalanceService;
import com.pda.trading_service.account.service.kis.dto.KisBalanceResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * 계좌가 없으면 KIS 잔고를 한 번 읽어 개시한다. 개시한 뒤로는 KIS 잔고를 다시 보지 않는다.
 * KIS 호출은 DB 트랜잭션 밖에서 한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccountOpeningService {

    private final AccountRepository accountRepository;
    private final AccountService accountService;
    private final KisBalanceService kisBalanceService;

    public Account openIfAbsent(Member member) {
        return accountRepository.findByMemberId(member.getId()).orElseGet(() -> open(member));
    }

    private Account open(Member member) {
        KisBalanceResponse kisBalance;
        try {
            kisBalance = kisBalanceService.getBalanceSync(member);
        } catch (Exception e) {
            log.error("[계좌] 개시용 KIS 잔고 조회 실패. memberId={}", member.getId(), e);
            throw new OrderException(ResponseMessage.ACCOUNT_OPEN_FAIL);
        }
        try {
            return accountService.open(member.getId(), member.getMemberAccountNumber(), kisBalance);
        } catch (DataIntegrityViolationException e) {
            // 동시에 다른 요청이 먼저 개시했다
            return accountRepository.findByMemberId(member.getId()).orElseThrow(() -> e);
        }
    }
}

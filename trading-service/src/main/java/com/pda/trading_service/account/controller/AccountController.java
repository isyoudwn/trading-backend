package com.pda.trading_service.account.controller;

import com.pda.common_service.exception.MemberException;
import com.pda.common_service.response.ApiResponse;
import com.pda.common_service.response.ResponseMessage;
import com.pda.common_service.user.domain.Member;
import com.pda.common_service.user.repository.MemberRepository;
import com.pda.trading_service.account.controller.dto.AccountResponse.Balance;
import com.pda.trading_service.account.controller.dto.AccountResponse.DepositRequest;
import com.pda.trading_service.account.controller.dto.AccountResponse.LedgerPage;
import com.pda.trading_service.account.domain.Account;
import com.pda.trading_service.account.service.AccountOpeningService;
import com.pda.trading_service.account.service.AccountService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 자체 계좌계 API. 다른 컨트롤러처럼 인증이 아직 없어 memberId는 1로 고정되어 있다. */
@RestController
@RequestMapping("/api/v1/accounts")
@RequiredArgsConstructor
public class AccountController {

    private final MemberRepository memberRepository;
    private final AccountOpeningService accountOpeningService;
    private final AccountService accountService;

    @PostMapping("/deposits")
    public ResponseEntity<ApiResponse<Balance>> deposit(@Valid @RequestBody DepositRequest request) {
        Long memberId = 1L;
        accountOpeningService.openIfAbsent(member(memberId));
        Account account = accountService.deposit(memberId, request.amount(), request.idempotencyKey());
        return ResponseEntity.ok(ApiResponse.success(
                ResponseMessage.DEPOSIT_SUCCESS.getCode(),
                ResponseMessage.DEPOSIT_SUCCESS.getMessage(),
                Balance.of(account)));
    }

    @GetMapping("/ledger")
    public ResponseEntity<ApiResponse<LedgerPage>> getLedger(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Long memberId = 1L;
        Account account = accountOpeningService.openIfAbsent(member(memberId));
        LedgerPage ledger = LedgerPage.of(
                accountService.getLedger(account.getId(), PageRequest.of(page, Math.min(size, 100))));
        return ResponseEntity.ok(ApiResponse.success(
                ResponseMessage.GET_LEDGER_SUCCESS.getCode(),
                ResponseMessage.GET_LEDGER_SUCCESS.getMessage(),
                ledger));
    }

    private Member member(Long memberId) {
        return memberRepository.findById(memberId)
                .orElseThrow(() -> new MemberException(ResponseMessage.MEMBER_NOT_FOUND));
    }
}

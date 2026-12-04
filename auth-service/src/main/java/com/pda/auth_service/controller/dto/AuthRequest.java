package com.pda.auth_service.controller.dto;

import jakarta.validation.constraints.Size;

import jakarta.validation.constraints.NotBlank;

public class AuthRequest {
    public record Login(
            @NotBlank(message = "ID는 공백이 될 수 없습니다")
            String memberId,

            @NotBlank(message = "PW는 공백이 될 수 없습니다")
            String memberPassword
    ) {
    }

    public record SignUp(
            @NotBlank(message = "ID는 공백이 될 수 없습니다")
            String memberId,

            @NotBlank(message = "PW는 공백이 될 수 없습니다")
            String memberPassword,

            @NotBlank(message = "이름은 공백이 될 수 없습니다")
            String memberName,

            @NotBlank(message = "계좌번호는 공백이 될 수 없습니다")
            String memberAccountNumber,

            @NotBlank(message = "app-key는 공백이 될 수 없습니다")
            String memberAppKey,

            @NotBlank(message = "app-secret은 공백이 될 수 없습니다")
            String memberAppSecret,

            /** 선택. 있으면 KIS 실시간 체결통보로 체결을 바로 확인한다. */
            @Size(max = 20, message = "HTS ID는 20자 이하입니다")
            String memberHtsId
    ) {
    }
}

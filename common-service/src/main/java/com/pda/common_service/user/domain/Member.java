package com.pda.common_service.user.domain;

import com.pda.common_service.BaseEntity;
import com.pda.common_service.user.domain.dto.MemberDto;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Builder
@AllArgsConstructor
public class Member extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 255, unique = true)
    private String memberId;

    @Column(columnDefinition = "TEXT")
    private String memberPassword;

    @Column(length = 255)
    private String memberName;

    @Column(length = 255)
    private String memberAccountNumber;

    @Column(columnDefinition = "TEXT")
    private String memberAppKey;

    @Column(columnDefinition = "TEXT")
    private String memberAppSecret;

    /** KIS HTS ID. 실시간 체결통보(H0STCNI9) 구독 키. 없으면 체결은 폴링으로만 확인한다. */
    @Column(name = "hts_id", length = 20)
    private String htsId;

    public static Member create(String memberId, String memberPassword, String memberName,
                                String memberAccountNumber, String memberAppKey, String memberAppSecret) {
        return Member.builder()
                .memberId(memberId)
                .memberPassword(memberPassword)
                .memberName(memberName)
                .memberAccountNumber(memberAccountNumber)
                .memberAppKey(memberAppKey)
                .memberAppSecret(memberAppSecret)
                .build();
    }

    public void updateHtsId(String htsId) {
        this.htsId = htsId == null || htsId.isBlank() ? null : htsId.trim();
    }

    public MemberDto toDto() {
        return new MemberDto(this.id, this.memberId, this.memberName, this.memberAccountNumber, this.memberAppKey,
                this.memberAppSecret);
    }
}

package com.pda.trading_service.account.controller.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record KisPsblOrderResponse(
        @JsonProperty("output") Output output
) {
    public record Output(
            @JsonProperty("ord_psbl_cash") String orderPossibleCash
    ) {}
}

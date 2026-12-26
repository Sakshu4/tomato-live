package com.tomato.live.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.Valid;

import java.math.BigDecimal;

public record PaymentWebhook(
        @NotBlank String id,
        @NotBlank String type,
        @NotNull @Valid Data data) {

    public record Data(@JsonProperty("order_id") @NotBlank String orderId, @NotNull BigDecimal amount) {
    }
}

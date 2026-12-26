package com.tomato.live.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SupportAskRequest(
        @NotBlank @Size(max = 1000) String question,
        @JsonProperty("order_id") String orderId) {
}

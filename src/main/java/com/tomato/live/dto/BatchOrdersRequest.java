package com.tomato.live.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;

public record BatchOrdersRequest(@JsonProperty("second_order_id") @NotBlank String secondOrderId) {
}

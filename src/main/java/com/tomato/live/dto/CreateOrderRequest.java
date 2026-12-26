package com.tomato.live.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record CreateOrderRequest(
        @JsonProperty("restaurant_id") @NotBlank String restaurantId,
        @NotNull @DecimalMin("0.01") BigDecimal total,
        @JsonProperty("delivery_lat") Double deliveryLat,
        @JsonProperty("delivery_lng") Double deliveryLng,
        @Size(max = 500) String notes) {
}

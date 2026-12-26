package com.tomato.live.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record SupportAnswer(
        String answer,
        @JsonProperty("delay_reason") String delayReason,
        @JsonProperty("order_id") String orderId,
        @JsonProperty("eta_minutes") Integer etaMinutes,
        @JsonProperty("rider_lat") Double riderLat,
        @JsonProperty("rider_lng") Double riderLng) {
}

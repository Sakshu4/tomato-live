package com.tomato.live.tracking;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomato.live.domain.OrderStatus;

public record TrackingUpdate(
        @JsonProperty("order_id") String orderId,
        OrderStatus status,
        @JsonProperty("rider_id") String riderId,
        Double lat,
        Double lng,
        @JsonProperty("eta_minutes") Integer etaMinutes) {
}

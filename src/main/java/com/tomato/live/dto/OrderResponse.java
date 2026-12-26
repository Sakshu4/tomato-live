package com.tomato.live.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomato.live.domain.FoodOrder;
import com.tomato.live.domain.OrderStatus;

import java.math.BigDecimal;

public record OrderResponse(String id, OrderStatus status, BigDecimal total,
                            @JsonProperty("rider_id") String riderId) {
    public static OrderResponse from(FoodOrder order) {
        return new OrderResponse(order.getId(), order.getStatus(), order.getTotal(), order.getRiderId());
    }
}

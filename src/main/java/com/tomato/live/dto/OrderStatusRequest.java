package com.tomato.live.dto;

import com.tomato.live.domain.OrderStatus;
import jakarta.validation.constraints.NotNull;

public record OrderStatusRequest(@NotNull OrderStatus status) {
}

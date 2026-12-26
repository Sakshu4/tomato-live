package com.tomato.live.service;

import com.tomato.live.domain.FoodOrder;
import com.tomato.live.domain.OrderStatus;
import com.tomato.live.domain.Rider;
import com.tomato.live.domain.ActorRole;
import com.tomato.live.repository.FoodOrderRepository;
import com.tomato.live.repository.RiderRepository;
import com.tomato.live.security.ActorGuard;
import com.tomato.live.web.ApiException;
import com.tomato.live.web.Geo;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Component
public class OrderDataTool {
    private final FoodOrderRepository orderRepository;
    private final RiderRepository riderRepository;

    public OrderDataTool(FoodOrderRepository orderRepository, RiderRepository riderRepository) {
        this.orderRepository = orderRepository;
        this.riderRepository = riderRepository;
    }

    @Transactional(readOnly = true)
    public FoodOrder lookupOrder(Jwt jwt, String orderId) {
        String actorId = ActorGuard.requireRole(jwt, ActorRole.CUSTOMER, ActorRole.ADMIN);
        FoodOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order was not found"));
        if (!ActorGuard.hasRole(jwt, ActorRole.ADMIN) && !order.getCustomerId().equals(actorId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ORDER_FORBIDDEN", "This order belongs to another customer");
        }
        return order;
    }

    @Transactional(readOnly = true)
    public FoodOrder lookupOrderForOps(String orderId) {
        return orderRepository.findById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order was not found"));
    }

    @Transactional(readOnly = true)
    public RiderPosition lookupRiderLocation(FoodOrder order) {
        if (order.getRiderId() == null) {
            return null;
        }
        return riderRepository.findById(order.getRiderId())
                .filter(rider -> !rider.getLastSeenAt().isBefore(Instant.now().minusSeconds(60)))
                .map(rider -> new RiderPosition(rider.getId(), rider.getLat(), rider.getLng(),
                        Geo.etaMinutes(rider.getLat(), rider.getLng(),
                                order.getDeliveryLat(), order.getDeliveryLng())))
                .orElse(null);
    }

    public String classifyDelay(FoodOrder order) {
        return switch (order.getStatus()) {
            case PLACED -> order.isPaymentSucceeded() ? "AWAITING_RESTAURANT_ACCEPTANCE" : "PAYMENT_PENDING";
            case ACCEPTED -> "RESTAURANT_PREPARATION";
            case READY -> order.getRiderId() == null ? "WAITING_FOR_RIDER" : "RIDER_ASSIGNED";
            case PICKED_UP -> "IN_TRANSIT";
            case DELIVERED -> "NO_ACTIVE_DELAY";
            case CANCELLED -> "ORDER_CANCELLED";
        };
    }

    public record RiderPosition(String riderId, double lat, double lng, int etaMinutes) {
    }
}

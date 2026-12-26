package com.tomato.live.service;

import com.tomato.live.domain.FoodOrder;
import com.tomato.live.domain.ActorRole;
import com.tomato.live.dto.SupportAnswer;
import com.tomato.live.dto.SupportAskRequest;
import com.tomato.live.repository.FoodOrderRepository;
import com.tomato.live.security.ActorGuard;
import com.tomato.live.web.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Service
public class SupportService {
    private final FoodOrderRepository orderRepository;
    private final OrderDataTool orderDataTool;

    public SupportService(FoodOrderRepository orderRepository, OrderDataTool orderDataTool) {
        this.orderRepository = orderRepository;
        this.orderDataTool = orderDataTool;
    }

    @Transactional(readOnly = true)
    public SupportAnswer ask(Jwt jwt, SupportAskRequest request) {
        String customerId = ActorGuard.requireRole(jwt, ActorRole.CUSTOMER, ActorRole.ADMIN);
        String orderId = request.orderId();
        if (orderId == null || orderId.isBlank()) {
            if (ActorGuard.hasRole(jwt, ActorRole.ADMIN)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "ORDER_ID_REQUIRED",
                        "Admin support requests must include order_id");
            }
            orderId = orderRepository.findFirstByCustomerIdOrderByCreatedAtDesc(customerId)
                    .map(FoodOrder::getId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND",
                            "No orders were found for this customer"));
        }

        FoodOrder order = orderDataTool.lookupOrder(jwt, orderId);
        String delayReason = orderDataTool.classifyDelay(order);
        OrderDataTool.RiderPosition rider = orderDataTool.lookupRiderLocation(order);
        String normalized = request.question().toLowerCase(Locale.ROOT);
        boolean asksWhyLate = normalized.contains("late") || normalized.contains("delay")
                || normalized.contains("why");
        String answer = asksWhyLate ? delayAnswer(order, delayReason) : whereAnswer(order, rider);
        return new SupportAnswer(answer, delayReason, order.getId(),
                rider == null ? null : rider.etaMinutes(),
                rider == null ? null : rider.lat(),
                rider == null ? null : rider.lng());
    }

    @Transactional(readOnly = true)
    public SupportAnswer classifyForOps(String orderId) {
        FoodOrder order = orderDataTool.lookupOrderForOps(orderId);
        String reason = orderDataTool.classifyDelay(order);
        return new SupportAnswer(delayAnswer(order, reason), reason, order.getId(), null, null, null);
    }

    private String whereAnswer(FoodOrder order, OrderDataTool.RiderPosition rider) {
        if (rider == null) {
            return "Order " + order.getId() + " is " + order.getStatus()
                    + ". No rider is currently assigned, so there is no rider location or ETA yet.";
        }
        return "Order " + order.getId() + " is " + order.getStatus() + ". Assigned rider "
                + rider.riderId() + " is at (" + rider.lat() + ", " + rider.lng()
                + "); estimated travel time is " + rider.etaMinutes() + " minutes.";
    }

    private String delayAnswer(FoodOrder order, String reason) {
        return switch (reason) {
            case "PAYMENT_PENDING" -> "Order " + order.getId() + " is still awaiting payment.";
            case "AWAITING_RESTAURANT_ACCEPTANCE" -> "Payment succeeded; the order is awaiting restaurant acceptance.";
            case "RESTAURANT_PREPARATION" -> "The restaurant accepted the paid order; preparation is in progress.";
            case "WAITING_FOR_RIDER" -> "The order is ready, but dispatch has not assigned a rider yet.";
            case "RIDER_ASSIGNED" -> "The order is ready and a rider has accepted it; no other delay cause is recorded.";
            case "IN_TRANSIT" -> "The rider picked up the order. The available data does not identify a further delay cause.";
            case "NO_ACTIVE_DELAY" -> "The order is marked delivered; there is no active delay.";
            case "ORDER_CANCELLED" -> "The order is marked cancelled.";
            default -> "The available order data does not identify a delay cause.";
        };
    }
}

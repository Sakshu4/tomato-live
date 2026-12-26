package com.tomato.live.web;

import com.tomato.live.domain.FoodOrder;
import com.tomato.live.domain.ActorRole;
import com.tomato.live.security.ActorGuard;
import com.tomato.live.service.OrderDataTool;
import com.tomato.live.tracking.TrackingGateway;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/orders")
public class TrackingController {
    private final OrderDataTool orderDataTool;
    private final TrackingGateway trackingGateway;

    public TrackingController(OrderDataTool orderDataTool, TrackingGateway trackingGateway) {
        this.orderDataTool = orderDataTool;
        this.trackingGateway = trackingGateway;
    }

    @GetMapping(value = "/{id}/track", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter track(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        FoodOrder order = orderDataTool.lookupOrder(jwt, id);
        SseEmitter emitter = trackingGateway.subscribe(order.getId());
        trackingGateway.sendSnapshot(order.getId(), emitter);
        return emitter;
    }
}

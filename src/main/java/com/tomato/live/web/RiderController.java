package com.tomato.live.web;

import com.tomato.live.domain.ActorRole;
import com.tomato.live.dto.OffersResponse;
import com.tomato.live.dto.BatchOrdersRequest;
import com.tomato.live.dto.BatchOrdersResponse;
import com.tomato.live.dto.RiderLocationRequest;
import com.tomato.live.security.ActorGuard;
import com.tomato.live.service.DispatchService;
import com.tomato.live.service.RiderLocationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/riders")
public class RiderController {
    private final RiderLocationService locationService;
    private final DispatchService dispatchService;

    public RiderController(RiderLocationService locationService, DispatchService dispatchService) {
        this.locationService = locationService;
        this.dispatchService = dispatchService;
    }

    @PostMapping("/{id}/location")
    public Map<String, Boolean> updateLocation(@AuthenticationPrincipal Jwt jwt, @PathVariable String id,
                                               @Valid @RequestBody RiderLocationRequest request) {
        String actorId = ActorGuard.requireRole(jwt, ActorRole.RIDER, ActorRole.ADMIN);
        if (!ActorGuard.hasRole(jwt, ActorRole.ADMIN) && !actorId.equals(id)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "RIDER_FORBIDDEN",
                    "Riders can only update their own location");
        }
        locationService.update(id, request.lat(), request.lng());
        return Map.of("updated", true);
    }

    @GetMapping("/{id}/offers")
    public OffersResponse offers(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        String actorId = ActorGuard.requireRole(jwt, ActorRole.RIDER, ActorRole.ADMIN);
        if (!ActorGuard.hasRole(jwt, ActorRole.ADMIN) && !actorId.equals(id)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "RIDER_FORBIDDEN",
                    "Riders can only view their own offers");
        }
        return dispatchService.offersForRider(id);
    }

    @PostMapping("/{id}/offers/{offerId}/accept")
    public Map<String, Boolean> accept(@AuthenticationPrincipal Jwt jwt, @PathVariable String id,
                                       @PathVariable String offerId) {
        String actorId = ActorGuard.requireRole(jwt, ActorRole.RIDER);
        if (!actorId.equals(id)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "RIDER_FORBIDDEN",
                    "Riders can only accept their own offers");
        }
        DispatchService.AcceptanceResult result = dispatchService.accept(id, offerId);
        if (!result.accepted()) {
            throw new ApiException(HttpStatus.CONFLICT, "OFFER_EXPIRED", result.reason());
        }
        return Map.of("accepted", true);
    }

    @PostMapping("/{id}/orders/{orderId}/batch")
    public BatchOrdersResponse batch(@AuthenticationPrincipal Jwt jwt, @PathVariable String id,
                                      @PathVariable String orderId,
                                      @Valid @RequestBody BatchOrdersRequest request) {
        String actorId = ActorGuard.requireRole(jwt, ActorRole.RIDER);
        if (!actorId.equals(id)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "RIDER_FORBIDDEN",
                    "Riders can only batch their own orders");
        }
        return new BatchOrdersResponse(dispatchService.batchOrder(id, orderId, request.secondOrderId()));
    }
}

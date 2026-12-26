package com.tomato.live.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

public record OffersResponse(List<Offer> offers) {
    public record Offer(
            @JsonProperty("offer_id") String offerId,
            @JsonProperty("order_id") String orderId) {
    }
}

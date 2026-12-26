package com.tomato.live.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record EvalActorsRequest(
        @Min(0) @Max(1000) int riders,
        @Min(0) @Max(1000) int restaurants,
        @Min(0) @Max(1000) int customers,
        @NotNull @Valid Near near,
        @JsonProperty("rider_capacity") @Min(1) @Max(20) int riderCapacity) {

    public record Near(
            @Min(-90) @Max(90) double lat,
            @Min(-180) @Max(180) double lng) {
    }
}

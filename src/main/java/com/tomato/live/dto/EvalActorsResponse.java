package com.tomato.live.dto;

import java.util.List;

public record EvalActorsResponse(
        List<RiderActor> riders,
        List<Actor> restaurants,
        List<Actor> customers) {
    public record RiderActor(String id, String token, int capacity) {
    }

    public record Actor(String id, String token) {
    }
}

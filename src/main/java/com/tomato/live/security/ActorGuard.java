package com.tomato.live.security;

import com.tomato.live.domain.ActorRole;
import com.tomato.live.web.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Arrays;

public final class ActorGuard {
    private ActorGuard() {
    }

    public static String requireRole(Jwt jwt, ActorRole... allowed) {
        Object rolesClaim = jwt.getClaims().get("roles");
        boolean allowedRole = rolesClaim instanceof Iterable<?> roles
                && java.util.stream.StreamSupport.stream(roles.spliterator(), false)
                .anyMatch(role -> Arrays.stream(allowed).anyMatch(candidate -> candidate.name().equals(role)));
        if (!allowedRole) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ROLE_FORBIDDEN", "Your role cannot perform this action");
        }
        return jwt.getSubject();
    }

    public static boolean hasRole(Jwt jwt, ActorRole role) {
        Object rolesClaim = jwt.getClaims().get("roles");
        return rolesClaim instanceof Iterable<?> roles
                && java.util.stream.StreamSupport.stream(roles.spliterator(), false)
                .anyMatch(value -> role.name().equals(value));
    }
}

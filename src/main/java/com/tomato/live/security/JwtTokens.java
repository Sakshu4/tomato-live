package com.tomato.live.security;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.domain.ActorRole;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class JwtTokens {
    private final ObjectMapper objectMapper;
    private final SecretKey secretKey;
    private final String issuer;

    public JwtTokens(ObjectMapper objectMapper, SecretKey secretKey,
                     @Value("${app.jwt.issuer}") String issuer) {
        this.objectMapper = objectMapper;
        this.secretKey = secretKey;
        this.issuer = issuer;
    }

    public String issue(String actorId, ActorRole role) {
        Instant now = Instant.now();
        Map<String, Object> header = Map.of("alg", "HS256", "typ", "JWT");
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("iss", issuer);
        claims.put("sub", actorId);
        claims.put("iat", now.getEpochSecond());
        claims.put("exp", now.plusSeconds(8 * 60 * 60).getEpochSecond());
        claims.put("actor_id", actorId);
        claims.put("roles", List.of(role.name()));
        String encodedHeader = encodeJson(header);
        String encodedClaims = encodeJson(claims);
        String content = encodedHeader + "." + encodedClaims;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(secretKey);
            byte[] signature = mac.doFinal(content.getBytes(StandardCharsets.US_ASCII));
            return content + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(signature);
        } catch (java.security.GeneralSecurityException exception) {
            throw new IllegalStateException("HMAC-SHA256 is not available", exception);
        }
    }

    private String encodeJson(Object value) {
        try {
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(objectMapper.writeValueAsBytes(value));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to encode JWT claims", exception);
        }
    }
}

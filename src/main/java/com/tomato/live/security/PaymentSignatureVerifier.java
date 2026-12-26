package com.tomato.live.security;

import com.tomato.live.web.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;

@Component
public class PaymentSignatureVerifier {
    private static final long TOLERANCE_SECONDS = 300;
    private final byte[] secret;

    public PaymentSignatureVerifier(@Value("${app.payment.webhook-secret}") String secret) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    public void verify(String header, byte[] rawBody) {
        String timestamp = null;
        String signature = null;
        for (String part : header.split(",")) {
            String[] pair = part.trim().split("=", 2);
            if (pair.length != 2) {
                continue;
            }
            if (pair[0].equals("t")) {
                timestamp = pair[1];
            } else if (pair[0].equals("v1")) {
                signature = pair[1];
            }
        }
        if (timestamp == null || signature == null) {
            throw invalidSignature();
        }

        long seconds;
        byte[] provided;
        try {
            seconds = Long.parseLong(timestamp);
            provided = HexFormat.of().parseHex(signature);
        } catch (IllegalArgumentException exception) {
            throw invalidSignature();
        }
        long now = Instant.now().getEpochSecond();
        if (seconds < now - TOLERANCE_SECONDS || seconds > now + TOLERANCE_SECONDS) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "WEBHOOK_TIMESTAMP_EXPIRED",
                    "Webhook timestamp is outside the accepted window");
        }

        byte[] prefix = (timestamp + ".").getBytes(StandardCharsets.UTF_8);
        byte[] signed = new byte[prefix.length + rawBody.length];
        System.arraycopy(prefix, 0, signed, 0, prefix.length);
        System.arraycopy(rawBody, 0, signed, prefix.length, rawBody.length);
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            if (!MessageDigest.isEqual(mac.doFinal(signed), provided)) {
                throw invalidSignature();
            }
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("HMAC-SHA256 is not available", exception);
        }
    }

    private ApiException invalidSignature() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_WEBHOOK_SIGNATURE",
                "Webhook signature is invalid");
    }
}

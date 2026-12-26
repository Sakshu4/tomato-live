package com.tomato.live.security;

import com.tomato.live.web.ApiException;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PaymentSignatureVerifierTest {
    private static final String SECRET = "whsec_aiopen_r2_test";
    private final PaymentSignatureVerifier verifier = new PaymentSignatureVerifier(SECRET);

    @Test
    void acceptsSignatureForExactRawBody() {
        byte[] body = "{\"id\":\"evt-1\"}".getBytes(StandardCharsets.UTF_8);
        assertDoesNotThrow(() -> verifier.verify(sign(body), body));
    }

    @Test
    void rejectsModifiedBodyAndExpiredTimestamp() {
        byte[] original = "{\"id\":\"evt-1\"}".getBytes(StandardCharsets.UTF_8);
        byte[] modified = "{\"id\":\"evt-2\"}".getBytes(StandardCharsets.UTF_8);
        assertThrows(ApiException.class, () -> verifier.verify(sign(original), modified));
        assertThrows(ApiException.class, () -> verifier.verify(sign(original, 1), original));
    }

    private String sign(byte[] body) {
        return sign(body, Instant.now().getEpochSecond());
    }

    private String sign(byte[] body, long timestamp) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] prefix = (timestamp + ".").getBytes(StandardCharsets.UTF_8);
            byte[] signed = new byte[prefix.length + body.length];
            System.arraycopy(prefix, 0, signed, 0, prefix.length);
            System.arraycopy(body, 0, signed, prefix.length, body.length);
            return "t=" + timestamp + ",v1=" + HexFormat.of().formatHex(mac.doFinal(signed));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}

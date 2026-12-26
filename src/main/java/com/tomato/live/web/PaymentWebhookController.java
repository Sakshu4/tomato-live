package com.tomato.live.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.dto.PaymentWebhook;
import com.tomato.live.security.PaymentSignatureVerifier;
import com.tomato.live.service.PaymentService;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.Map;

@RestController
@RequestMapping("/api/payments")
public class PaymentWebhookController {
    private final PaymentSignatureVerifier signatureVerifier;
    private final ObjectMapper objectMapper;
    private final Validator validator;
    private final PaymentService paymentService;

    public PaymentWebhookController(PaymentSignatureVerifier signatureVerifier, ObjectMapper objectMapper,
                                   Validator validator, PaymentService paymentService) {
        this.signatureVerifier = signatureVerifier;
        this.objectMapper = objectMapper;
        this.validator = validator;
        this.paymentService = paymentService;
    }

    @PostMapping("/webhook")
    public Map<String, Boolean> webhook(@RequestHeader("X-Signature") String signature,
                                        @RequestBody byte[] rawBody) {
        signatureVerifier.verify(signature, rawBody);
        PaymentWebhook webhook;
        try {
            webhook = objectMapper.readValue(rawBody, PaymentWebhook.class);
        } catch (IOException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_WEBHOOK_BODY",
                    "Webhook body is not valid JSON");
        }
        if (!validator.validate(webhook).isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_WEBHOOK_BODY",
                    "Webhook body is missing required fields");
        }
        paymentService.process(webhook);
        return Map.of("received", true);
    }
}

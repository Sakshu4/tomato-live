package com.tomato.live.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "payment_events")
public class PaymentEvent {
    @Id
    private String id;
    private String orderId;
    private BigDecimal amount;
    private Instant receivedAt;

    protected PaymentEvent() {
    }

    public PaymentEvent(String id, String orderId, BigDecimal amount, Instant receivedAt) {
        this.id = id;
        this.orderId = orderId;
        this.amount = amount;
        this.receivedAt = receivedAt;
    }

    public String getOrderId() {
        return orderId;
    }

    public BigDecimal getAmount() {
        return amount;
    }
}

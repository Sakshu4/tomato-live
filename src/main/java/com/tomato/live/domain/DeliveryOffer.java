package com.tomato.live.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

@Entity
@Table(name = "delivery_offers", indexes = {
        @Index(name = "idx_offers_rider_status_expiry", columnList = "riderId,status,expiresAt"),
        @Index(name = "idx_offers_order", columnList = "orderId")
})
public class DeliveryOffer {
    @Id
    private String id;
    private String orderId;
    private String riderId;
    @Enumerated(EnumType.STRING)
    private OfferStatus status;
    private Instant createdAt;
    private Instant expiresAt;
    @Version
    private long version;

    protected DeliveryOffer() {
    }

    public DeliveryOffer(String id, String orderId, String riderId, Instant createdAt, Instant expiresAt) {
        this.id = id;
        this.orderId = orderId;
        this.riderId = riderId;
        this.status = OfferStatus.PENDING;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    public String getId() {
        return id;
    }

    public String getOrderId() {
        return orderId;
    }

    public String getRiderId() {
        return riderId;
    }

    public OfferStatus getStatus() {
        return status;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setStatus(OfferStatus status) {
        this.status = status;
    }
}

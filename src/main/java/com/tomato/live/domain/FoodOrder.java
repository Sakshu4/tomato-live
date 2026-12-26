package com.tomato.live.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "food_orders", uniqueConstraints = {
        @UniqueConstraint(name = "uk_order_customer_idempotency", columnNames = {"customerId", "idempotencyKey"})
}, indexes = {
        @Index(name = "idx_orders_customer_created", columnList = "customerId,createdAt"),
        @Index(name = "idx_orders_rider_status", columnList = "riderId,status"),
        @Index(name = "idx_orders_restaurant_ready", columnList = "restaurantId,status,riderId")
})
public class FoodOrder {
    @Id
    private String id;
    private String customerId;
    private String restaurantId;
    private String riderId;
    private String idempotencyKey;
    private BigDecimal total;
    private double deliveryLat;
    private double deliveryLng;
    @Enumerated(EnumType.STRING)
    private OrderStatus status;
    private boolean paymentSucceeded;
    private Instant createdAt;
    private Instant updatedAt;
    @Version
    private long version;

    protected FoodOrder() {
    }

    public FoodOrder(String id, String customerId, String restaurantId, String idempotencyKey,
                     BigDecimal total, double deliveryLat, double deliveryLng, Instant now) {
        this.id = id;
        this.customerId = customerId;
        this.restaurantId = restaurantId;
        this.idempotencyKey = idempotencyKey;
        this.total = total;
        this.deliveryLat = deliveryLat;
        this.deliveryLng = deliveryLng;
        this.status = OrderStatus.PLACED;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public String getId() {
        return id;
    }

    public String getCustomerId() {
        return customerId;
    }

    public String getRestaurantId() {
        return restaurantId;
    }

    public String getRiderId() {
        return riderId;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public BigDecimal getTotal() {
        return total;
    }

    public double getDeliveryLat() {
        return deliveryLat;
    }

    public double getDeliveryLng() {
        return deliveryLng;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public boolean isPaymentSucceeded() {
        return paymentSucceeded;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void acceptPayment(Instant now) {
        this.paymentSucceeded = true;
        transitionTo(OrderStatus.ACCEPTED, now);
    }

    public void assignRider(String riderId, Instant now) {
        this.riderId = riderId;
        this.updatedAt = now;
    }

    public void transitionTo(OrderStatus next, Instant now) {
        this.status = next;
        this.updatedAt = now;
    }
}

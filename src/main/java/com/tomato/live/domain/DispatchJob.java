package com.tomato.live.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

@Entity
@Table(name = "dispatch_jobs")
public class DispatchJob {
    @Id
    private String orderId;
    @Enumerated(EnumType.STRING)
    private DispatchStatus status;
    private Instant createdAt;
    private Instant availableAt;
    @Version
    private long version;

    protected DispatchJob() {
    }

    public DispatchJob(String orderId, Instant createdAt) {
        this.orderId = orderId;
        this.createdAt = createdAt;
        this.availableAt = createdAt;
        this.status = DispatchStatus.QUEUED;
    }

    public String getOrderId() {
        return orderId;
    }

    public DispatchStatus getStatus() {
        return status;
    }

    public Instant getAvailableAt() {
        return availableAt;
    }

    public void setStatus(DispatchStatus status) {
        this.status = status;
        if (status == DispatchStatus.QUEUED) {
            this.availableAt = Instant.now();
        }
    }

    public void deferUntil(Instant availableAt) {
        this.availableAt = availableAt;
    }
}

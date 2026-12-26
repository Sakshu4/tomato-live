package com.tomato.live.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

@Entity
@Table(name = "riders", indexes = {
        @Index(name = "idx_riders_location_freshness", columnList = "lastSeenAt,lat,lng")
})
public class Rider {
    @Id
    private String id;
    private int capacity;
    private double lat;
    private double lng;
    private Instant lastSeenAt;
    @Version
    private long version;

    protected Rider() {
    }

    public Rider(String id, int capacity, double lat, double lng) {
        this.id = id;
        this.capacity = capacity;
        this.lat = lat;
        this.lng = lng;
        this.lastSeenAt = Instant.now();
    }

    public String getId() {
        return id;
    }

    public int getCapacity() {
        return capacity;
    }

    public double getLat() {
        return lat;
    }

    public double getLng() {
        return lng;
    }

    public Instant getLastSeenAt() {
        return lastSeenAt;
    }

    public void updateLocation(double lat, double lng, Instant now) {
        this.lat = lat;
        this.lng = lng;
        this.lastSeenAt = now;
    }
}

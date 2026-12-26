package com.tomato.live.service;

import com.tomato.live.domain.Rider;
import com.tomato.live.repository.RiderRepository;
import com.tomato.live.tracking.RiderLocationChanged;
import com.tomato.live.web.ApiException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class RiderLocationService {
    private final RiderRepository riderRepository;
    private final ApplicationEventPublisher events;

    public RiderLocationService(RiderRepository riderRepository, ApplicationEventPublisher events) {
        this.riderRepository = riderRepository;
        this.events = events;
    }

    @Transactional
    public void update(String riderId, double lat, double lng) {
        Rider rider = riderRepository.findByIdForUpdate(riderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RIDER_NOT_FOUND", "Rider was not found"));
        Instant now = Instant.now();
        rider.updateLocation(lat, lng, now);
        events.publishEvent(new RiderLocationChanged(riderId, lat, lng));
    }
}

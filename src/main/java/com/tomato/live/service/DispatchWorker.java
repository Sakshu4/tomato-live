package com.tomato.live.service;

import com.tomato.live.domain.OfferStatus;
import com.tomato.live.repository.DeliveryOfferRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class DispatchWorker {
    private final DispatchService dispatchService;

    public DispatchWorker(DispatchService dispatchService) {
        this.dispatchService = dispatchService;
    }

    @Scheduled(fixedDelayString = "${app.dispatch.poll-delay-ms}")
    public void dispatchQueuedOrders() {
        dispatchService.queuedOrderIds().forEach(dispatchService::offerNext);
        dispatchService.expiredOfferIds().forEach(dispatchService::expire);
    }
}

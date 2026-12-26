package com.tomato.live.tracking;

import com.tomato.live.domain.FoodOrder;
import com.tomato.live.domain.OrderStatus;
import com.tomato.live.domain.Rider;
import com.tomato.live.repository.FoodOrderRepository;
import com.tomato.live.repository.RiderRepository;
import com.tomato.live.web.Geo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Component
public class TrackingGateway {
    private static final Logger logger = LoggerFactory.getLogger(TrackingGateway.class);
    private final ConcurrentHashMap<String, CopyOnWriteArrayList<SseEmitter>> subscribers =
            new ConcurrentHashMap<>();
    private final FoodOrderRepository orderRepository;
    private final RiderRepository riderRepository;

    public TrackingGateway(FoodOrderRepository orderRepository, RiderRepository riderRepository) {
        this.orderRepository = orderRepository;
        this.riderRepository = riderRepository;
    }

    public SseEmitter subscribe(String orderId) {
        SseEmitter emitter = new SseEmitter(0L);
        CopyOnWriteArrayList<SseEmitter> emitters =
                subscribers.computeIfAbsent(orderId, ignored -> new CopyOnWriteArrayList<>());
        emitters.add(emitter);
        Runnable remove = () -> remove(orderId, emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(ignored -> remove.run());
        return emitter;
    }

    public void sendSnapshot(String orderId, SseEmitter emitter) {
        orderRepository.findById(orderId).ifPresent(order -> send(orderId, emitter, update(order)));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderChanged(OrderTrackingChanged event) {
        orderRepository.findById(event.orderId())
                .ifPresent(order -> broadcast(event.orderId(), update(order)));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onRiderLocationChanged(RiderLocationChanged event) {
        if (subscribers.isEmpty()) {
            return;
        }
        List<FoodOrder> orders = orderRepository.findByRiderIdAndStatusIn(event.riderId(),
                List.of(OrderStatus.READY, OrderStatus.PICKED_UP));
        for (FoodOrder order : orders) {
            int eta = Geo.etaMinutes(event.lat(), event.lng(), order.getDeliveryLat(), order.getDeliveryLng());
            broadcast(order.getId(), new TrackingUpdate(order.getId(), order.getStatus(),
                    event.riderId(), event.lat(), event.lng(), eta));
        }
    }

    private TrackingUpdate update(FoodOrder order) {
        if (order.getRiderId() == null) {
            return new TrackingUpdate(order.getId(), order.getStatus(), null, null, null, null);
        }
        return riderRepository.findById(order.getRiderId())
                .map(rider -> new TrackingUpdate(order.getId(), order.getStatus(), rider.getId(),
                        rider.getLat(), rider.getLng(), Geo.etaMinutes(rider.getLat(), rider.getLng(),
                        order.getDeliveryLat(), order.getDeliveryLng())))
                .orElseGet(() -> new TrackingUpdate(order.getId(), order.getStatus(),
                        order.getRiderId(), null, null, null));
    }

    private void broadcast(String orderId, TrackingUpdate update) {
        CopyOnWriteArrayList<SseEmitter> emitters = subscribers.get(orderId);
        if (emitters != null) {
            emitters.forEach(emitter -> send(orderId, emitter, update));
        }
    }

    private void send(String orderId, SseEmitter emitter, TrackingUpdate update) {
        try {
            emitter.send(SseEmitter.event().name("tracking").data(update));
        } catch (IOException exception) {
            logger.debug("Removing disconnected tracking subscriber for order {}", orderId);
            remove(orderId, emitter);
            emitter.complete();
        }
    }

    private void remove(String orderId, SseEmitter emitter) {
        CopyOnWriteArrayList<SseEmitter> emitters = subscribers.get(orderId);
        if (emitters != null) {
            emitters.remove(emitter);
            if (emitters.isEmpty()) {
                subscribers.remove(orderId, emitters);
            }
        }
    }
}

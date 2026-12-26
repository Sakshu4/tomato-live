package com.tomato.live.service;

import com.tomato.live.domain.DeliveryOffer;
import com.tomato.live.domain.DispatchJob;
import com.tomato.live.domain.DispatchStatus;
import com.tomato.live.domain.FoodOrder;
import com.tomato.live.domain.OfferStatus;
import com.tomato.live.domain.Rider;
import com.tomato.live.domain.Restaurant;
import com.tomato.live.repository.DeliveryOfferRepository;
import com.tomato.live.repository.DispatchJobRepository;
import com.tomato.live.repository.FoodOrderRepository;
import com.tomato.live.repository.RiderRepository;
import com.tomato.live.repository.RestaurantRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

@SpringBootTest(properties = {
        "app.dispatch.poll-delay-ms=60000",
        "app.eval.actors-enabled=true"
})
class DispatchConcurrencyTest {
    @Autowired
    private DispatchService dispatchService;
    @Autowired
    private RiderRepository riderRepository;
    @Autowired
    private RestaurantRepository restaurantRepository;
    @Autowired
    private FoodOrderRepository orderRepository;
    @Autowired
    private DispatchJobRepository jobRepository;
    @Autowired
    private DeliveryOfferRepository offerRepository;

    @BeforeEach
    void clearDispatchData() {
        offerRepository.deleteAllInBatch();
        jobRepository.deleteAllInBatch();
        orderRepository.deleteAllInBatch();
        riderRepository.deleteAllInBatch();
        restaurantRepository.deleteAllInBatch();
    }

    @Test
    void parallelDispatchAndAcceptDoNotDuplicateOrderOrExceedCapacity() throws Exception {
        String rider1 = UUID.randomUUID().toString();
        String rider2 = UUID.randomUUID().toString();
        riderRepository.save(new Rider(rider1, 1, 37.7749, -122.4194));
        riderRepository.save(new Rider(rider2, 1, 37.7750, -122.4194));

        String order1 = createReadyOrder();
        String order2 = createReadyOrder();
        runTogether(List.of(
                () -> dispatchService.offerNext(order1),
                () -> dispatchService.offerNext(order1),
                () -> dispatchService.offerNext(order2),
                () -> dispatchService.offerNext(order2),
                () -> dispatchService.offerNext(order1),
                () -> dispatchService.offerNext(order2)));

        List<DeliveryOffer> pending = offerRepository.findAll().stream()
                .filter(offer -> offer.getStatus() == OfferStatus.PENDING)
                .toList();
        assertEquals(1, pending.stream().filter(offer -> offer.getOrderId().equals(order1)).count());
        assertEquals(1, pending.stream().filter(offer -> offer.getOrderId().equals(order2)).count());
        assertEquals(2, pending.size());
        assertEquals(1, pending.stream().filter(offer -> offer.getRiderId().equals(rider1)).count());
        assertEquals(1, pending.stream().filter(offer -> offer.getRiderId().equals(rider2)).count());

        DeliveryOffer offer = pending.getFirst();
        List<DispatchService.AcceptanceResult> results = runTogetherWithResults(List.of(
                () -> dispatchService.accept(offer.getRiderId(), offer.getId()),
                () -> dispatchService.accept(offer.getRiderId(), offer.getId())));
        assertEquals(1, results.stream().filter(DispatchService.AcceptanceResult::accepted).count());
        FoodOrder assigned = orderRepository.findById(offer.getOrderId()).orElseThrow();
        assertNotNull(assigned.getRiderId());
        assertEquals(1, orderRepository.countActiveOrders(assigned.getRiderId(),
                List.of(com.tomato.live.domain.OrderStatus.READY,
                        com.tomato.live.domain.OrderStatus.PICKED_UP)));
    }

    @Test
    void timedOutOfferCannotBeAcceptedAndOrderMovesToNextRider() {
        String timedOutRider = UUID.randomUUID().toString();
        String nextRider = UUID.randomUUID().toString();
        riderRepository.save(new Rider(timedOutRider, 2, 37.7749, -122.4194));
        riderRepository.save(new Rider(nextRider, 2, 37.7750, -122.4194));
        String orderId = createReadyOrder();
        Instant now = Instant.now();
        String oldOfferId = UUID.randomUUID().toString();
        offerRepository.save(new DeliveryOffer(oldOfferId, orderId, timedOutRider,
                now.minusSeconds(31), now.minusSeconds(1)));
        DispatchJob job = jobRepository.findById(orderId).orElseThrow();
        job.setStatus(DispatchStatus.OFFERED);
        jobRepository.save(job);

        dispatchService.expire(oldOfferId);
        assertFalse(dispatchService.accept(timedOutRider, oldOfferId).accepted());
        dispatchService.offerNext(orderId);

        DeliveryOffer replacement = offerRepository.findByOrderIdAndStatus(orderId, OfferStatus.PENDING)
                .orElseThrow();
        assertEquals(nextRider, replacement.getRiderId());
        assertNull(orderRepository.findById(orderId).orElseThrow().getRiderId());
    }

    @Test
    void batchesTwoNearbyReadyOrdersWithoutExceedingCapacity() {
        String riderId = UUID.randomUUID().toString();
        String restaurantId = UUID.randomUUID().toString();
        riderRepository.save(new Rider(riderId, 2, 37.7749, -122.4194));
        restaurantRepository.save(new Restaurant(restaurantId, 37.7749, -122.4194));
        String firstId = createReadyOrder(restaurantId, 37.7749, -122.4194);
        String secondId = createReadyOrder(restaurantId, 37.7800, -122.4194);
        FoodOrder first = orderRepository.findById(firstId).orElseThrow();
        first.assignRider(riderId, Instant.now());
        orderRepository.save(first);

        List<String> batch = dispatchService.batchOrder(riderId, firstId, secondId);

        assertEquals(List.of(firstId, secondId), batch);
        assertEquals(riderId, orderRepository.findById(secondId).orElseThrow().getRiderId());
        assertEquals(2, orderRepository.countActiveOrders(riderId,
                List.of(com.tomato.live.domain.OrderStatus.READY,
                        com.tomato.live.domain.OrderStatus.PICKED_UP)));
        assertEquals(DispatchStatus.COMPLETED, jobRepository.findById(secondId).orElseThrow().getStatus());
    }

    @Test
    void highNearbyOrderDemandExpandsDispatchRadius() {
        String riderId = UUID.randomUUID().toString();
        String restaurantId = UUID.randomUUID().toString();
        restaurantRepository.save(new Restaurant(restaurantId, 37.7749, -122.4194));
        riderRepository.save(new Rider(riderId, 1, 37.8245, -122.4194));
        List<String> orderIds = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            orderIds.add(createReadyOrder(restaurantId, 37.7749, -122.4194));
        }

        dispatchService.offerNext(orderIds.getFirst());

        DeliveryOffer offer = offerRepository.findByOrderIdAndStatus(orderIds.getFirst(), OfferStatus.PENDING)
                .orElseThrow();
        assertEquals(riderId, offer.getRiderId());
    }

    @Test
    void ordersWithoutNearbyRidersDoNotStarveLaterDispatchJobs() {
        String farRestaurantId = UUID.randomUUID().toString();
        restaurantRepository.save(new Restaurant(farRestaurantId, 38.0, -122.4194));
        List<String> farOrderIds = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            farOrderIds.add(createReadyOrder(farRestaurantId, 38.0, -122.4194));
        }
        String nearbyRestaurantId = UUID.randomUUID().toString();
        restaurantRepository.save(new Restaurant(nearbyRestaurantId, 37.7749, -122.4194));
        String nearbyOrderId = createReadyOrder(nearbyRestaurantId, 37.7749, -122.4194);
        String riderId = UUID.randomUUID().toString();
        riderRepository.save(new Rider(riderId, 1, 37.7749, -122.4194));

        dispatchService.queuedOrderIds().forEach(dispatchService::offerNext);

        assertEquals(List.of(nearbyOrderId), dispatchService.queuedOrderIds());
        dispatchService.queuedOrderIds().forEach(dispatchService::offerNext);
        assertEquals(riderId, offerRepository.findByOrderIdAndStatus(nearbyOrderId, OfferStatus.PENDING)
                .orElseThrow().getRiderId());
        assertEquals(50, farOrderIds.size());
    }

    private String createReadyOrder() {
        String id = UUID.randomUUID().toString();
        Instant now = Instant.now();
        String restaurantId = "restaurant-" + id;
        restaurantRepository.save(new Restaurant(restaurantId, 37.7749, -122.4194));
        return createReadyOrder(id, restaurantId, 37.7749, -122.4194, now);
    }

    private String createReadyOrder(String restaurantId, double deliveryLat, double deliveryLng) {
        String id = UUID.randomUUID().toString();
        Instant now = Instant.now();
        return createReadyOrder(id, restaurantId, deliveryLat, deliveryLng, now);
    }

    private String createReadyOrder(String id, String restaurantId,
                                    double deliveryLat, double deliveryLng, Instant now) {
        FoodOrder order = new FoodOrder(id, "customer-" + id, restaurantId, "key-" + id,
                new BigDecimal("10.00"), deliveryLat, deliveryLng, now);
        order.acceptPayment(now);
        order.transitionTo(com.tomato.live.domain.OrderStatus.READY, now);
        orderRepository.save(order);
        jobRepository.save(new DispatchJob(id, now));
        return id;
    }

    private void runTogether(List<Runnable> actions) throws Exception {
        runTogetherWithResults(actions.stream().<java.util.concurrent.Callable<Void>>map(action -> () -> {
            action.run();
            return null;
        }).toList());
    }

    private <T> List<T> runTogetherWithResults(List<java.util.concurrent.Callable<T>> actions) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(actions.size());
        CountDownLatch ready = new CountDownLatch(actions.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (var action : actions) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Concurrency test did not start");
                    }
                    return action.call();
                }));
            }
            if (!ready.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Concurrency test workers did not become ready");
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(10, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }
}

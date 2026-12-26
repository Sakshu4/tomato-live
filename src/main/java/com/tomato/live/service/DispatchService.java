package com.tomato.live.service;

import com.tomato.live.domain.DeliveryOffer;
import com.tomato.live.domain.DispatchJob;
import com.tomato.live.domain.DispatchStatus;
import com.tomato.live.domain.FoodOrder;
import com.tomato.live.domain.OfferStatus;
import com.tomato.live.domain.OrderStatus;
import com.tomato.live.domain.Rider;
import com.tomato.live.domain.Restaurant;
import com.tomato.live.dto.OffersResponse;
import com.tomato.live.repository.DeliveryOfferRepository;
import com.tomato.live.repository.DispatchJobRepository;
import com.tomato.live.repository.FoodOrderRepository;
import com.tomato.live.repository.RiderRepository;
import com.tomato.live.repository.RestaurantRepository;
import com.tomato.live.tracking.OrderTrackingChanged;
import com.tomato.live.web.ApiException;
import com.tomato.live.web.Geo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Service
public class DispatchService {
    private static final List<OrderStatus> ACTIVE_ORDER_STATUSES =
            List.of(OrderStatus.READY, OrderStatus.PICKED_UP);

    private final DeliveryOfferRepository offerRepository;
    private final DispatchJobRepository jobRepository;
    private final FoodOrderRepository orderRepository;
    private final RiderRepository riderRepository;
    private final RestaurantRepository restaurantRepository;
    private final ApplicationEventPublisher events;
    private final double radiusKm;
    private final long offerTimeoutSeconds;

    public DispatchService(DeliveryOfferRepository offerRepository, DispatchJobRepository jobRepository,
                           FoodOrderRepository orderRepository, RiderRepository riderRepository,
                           RestaurantRepository restaurantRepository,
                           ApplicationEventPublisher events,
                           @Value("${app.dispatch.radius-km}") double radiusKm,
                           @Value("${app.dispatch.offer-timeout-seconds}") long offerTimeoutSeconds) {
        this.offerRepository = offerRepository;
        this.jobRepository = jobRepository;
        this.orderRepository = orderRepository;
        this.riderRepository = riderRepository;
        this.restaurantRepository = restaurantRepository;
        this.events = events;
        this.radiusKm = radiusKm;
        this.offerTimeoutSeconds = offerTimeoutSeconds;
    }

    @Transactional
    public void enqueue(String orderId) {
        if (!jobRepository.existsById(orderId)) {
            jobRepository.save(new DispatchJob(orderId, Instant.now()));
        }
    }

    public List<String> queuedOrderIds() {
        return jobRepository.findTop50ByStatusAndAvailableAtLessThanEqualOrderByAvailableAtAsc(
                        DispatchStatus.QUEUED, Instant.now())
                .stream().map(DispatchJob::getOrderId).toList();
    }

    @Transactional
    public void offerNext(String orderId) {
        DispatchJob job = jobRepository.findByOrderIdForUpdate(orderId).orElse(null);
        if (job == null || job.getStatus() != DispatchStatus.QUEUED) {
            return;
        }
        FoodOrder order = orderRepository.findByIdForUpdate(orderId).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.READY || order.getRiderId() != null) {
            job.setStatus(DispatchStatus.COMPLETED);
            return;
        }
        Restaurant restaurant = restaurantRepository.findById(order.getRestaurantId()).orElse(null);
        if (restaurant == null) {
            job.setStatus(DispatchStatus.COMPLETED);
            return;
        }

        Instant now = Instant.now();
        double demandRadius = radiusKm;
        long nearbyDemand = orderRepository.countByRestaurantIdAndStatusAndRiderIdIsNull(
                restaurant.getId(), OrderStatus.READY);
        if (nearbyDemand > 3) {
            demandRadius = radiusKm * Math.min(2.0, 1.0 + (nearbyDemand - 3) * 0.1);
        }
        double assignmentRadius = demandRadius;
        double latDelta = assignmentRadius / 111.0;
        double lngDelta = Math.min(180, assignmentRadius / (111.0 * Math.max(0.01,
                Math.cos(Math.toRadians(restaurant.getLat())))));
        List<Rider> nearby = riderRepository.findOnlineInBounds(now.minusSeconds(60),
                Math.max(-90, restaurant.getLat() - latDelta),
                Math.min(90, restaurant.getLat() + latDelta),
                Math.max(-180, restaurant.getLng() - lngDelta),
                Math.min(180, restaurant.getLng() + lngDelta));
        nearby.sort(Comparator.comparingDouble(rider -> Geo.distanceKm(restaurant.getLat(),
                restaurant.getLng(), rider.getLat(), rider.getLng())));

        for (Rider candidate : nearby) {
            if (Geo.distanceKm(restaurant.getLat(), restaurant.getLng(),
                    candidate.getLat(), candidate.getLng()) > assignmentRadius
                    || offerRepository.existsByOrderIdAndRiderId(orderId, candidate.getId())) {
                continue;
            }
            Rider rider = riderRepository.findByIdForUpdate(candidate.getId()).orElse(null);
            if (rider == null || rider.getLastSeenAt().isBefore(now.minusSeconds(60))) {
                continue;
            }
            long assigned = orderRepository.countActiveOrders(rider.getId(), ACTIVE_ORDER_STATUSES);
            long reserved = offerRepository.countByRiderIdAndStatusAndExpiresAtAfter(
                    rider.getId(), OfferStatus.PENDING, now);
            if (assigned + reserved >= rider.getCapacity()) {
                continue;
            }
            DeliveryOffer offer = new DeliveryOffer(UUID.randomUUID().toString(), orderId, rider.getId(),
                    now, now.plusSeconds(offerTimeoutSeconds));
            offerRepository.save(offer);
            job.setStatus(DispatchStatus.OFFERED);
            return;
        }
        job.deferUntil(now.plusSeconds(5));
    }

    @Transactional
    public AcceptanceResult accept(String riderId, String offerId) {
        DeliveryOffer offer = offerRepository.findByIdForUpdate(offerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "OFFER_NOT_FOUND", "Offer was not found"));
        if (!offer.getRiderId().equals(riderId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OFFER_FORBIDDEN", "This offer belongs to another rider");
        }
        if (offer.getStatus() != OfferStatus.PENDING) {
            return new AcceptanceResult(false, "Offer is no longer pending");
        }
        Instant now = Instant.now();
        DispatchJob job = jobRepository.findByOrderIdForUpdate(offer.getOrderId())
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "DISPATCH_NOT_FOUND",
                        "Offer is no longer available"));
        if (offer.getExpiresAt().compareTo(now) <= 0 || job.getStatus() != DispatchStatus.OFFERED) {
            offer.setStatus(OfferStatus.EXPIRED);
            if (job.getStatus() == DispatchStatus.OFFERED) {
                job.setStatus(DispatchStatus.QUEUED);
            }
            return new AcceptanceResult(false, "Offer has expired");
        }

        Rider rider = riderRepository.findByIdForUpdate(riderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RIDER_NOT_FOUND", "Rider was not found"));
        FoodOrder order = orderRepository.findByIdForUpdate(offer.getOrderId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order was not found"));
        if (order.getStatus() != OrderStatus.READY || order.getRiderId() != null) {
            offer.setStatus(OfferStatus.EXPIRED);
            job.setStatus(DispatchStatus.COMPLETED);
            return new AcceptanceResult(false, "Order is no longer available");
        }
        long assigned = orderRepository.countActiveOrders(riderId, ACTIVE_ORDER_STATUSES);
        long reserved = offerRepository.countByRiderIdAndStatusAndExpiresAtAfter(riderId, OfferStatus.PENDING, now);
        if (assigned + reserved > rider.getCapacity()) {
            offer.setStatus(OfferStatus.EXPIRED);
            job.setStatus(DispatchStatus.QUEUED);
            return new AcceptanceResult(false, "Rider capacity is no longer available");
        }
        offer.setStatus(OfferStatus.ACCEPTED);
        order.assignRider(riderId, now);
        job.setStatus(DispatchStatus.COMPLETED);
        events.publishEvent(new OrderTrackingChanged(order.getId()));
        return new AcceptanceResult(true, null);
    }

    @Transactional
    public void expire(String offerId) {
        DeliveryOffer offer = offerRepository.findByIdForUpdate(offerId).orElse(null);
        if (offer == null || offer.getStatus() != OfferStatus.PENDING
                || offer.getExpiresAt().isAfter(Instant.now())) {
            return;
        }
        offer.setStatus(OfferStatus.EXPIRED);
        jobRepository.findByOrderIdForUpdate(offer.getOrderId())
                .filter(job -> job.getStatus() == DispatchStatus.OFFERED)
                .ifPresent(job -> job.setStatus(DispatchStatus.QUEUED));
    }

    public List<String> expiredOfferIds() {
        return offerRepository.findTop100ByStatusAndExpiresAtLessThanEqualOrderByExpiresAt(
                        OfferStatus.PENDING, Instant.now())
                .stream().map(DeliveryOffer::getId).toList();
    }

    @Transactional(readOnly = true)
    public OffersResponse offersForRider(String riderId) {
        Instant now = Instant.now();
        List<OffersResponse.Offer> offers = offerRepository
                .findActiveOffersForRider(riderId, OfferStatus.PENDING, now, DispatchStatus.OFFERED)
                .stream().map(offer -> new OffersResponse.Offer(offer.getId(), offer.getOrderId()))
                .toList();
        return new OffersResponse(offers);
    }

    @Transactional
    public List<String> batchOrder(String riderId, String firstOrderId, String secondOrderId) {
        if (firstOrderId.equals(secondOrderId)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "DUPLICATE_BATCH_ORDER",
                    "The same order cannot appear twice in a batch");
        }
        DispatchJob secondJob = jobRepository.findByOrderIdForUpdate(secondOrderId)
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "DISPATCH_NOT_FOUND",
                        "The second order has no active dispatch job"));
        if (secondJob.getStatus() != DispatchStatus.QUEUED) {
            throw new ApiException(HttpStatus.CONFLICT, "BATCH_ORDER_OFFERED",
                    "The second order must not have an active rider offer");
        }
        FoodOrder second = orderRepository.findByIdForUpdate(secondOrderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order was not found"));
        if (second.getStatus() != OrderStatus.READY || second.getRiderId() != null) {
            throw new ApiException(HttpStatus.CONFLICT, "BATCH_ORDER_UNAVAILABLE",
                    "The second order must be READY and unassigned");
        }
        Rider rider = riderRepository.findByIdForUpdate(riderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RIDER_NOT_FOUND", "Rider was not found"));
        FoodOrder first = orderRepository.findByIdForUpdate(firstOrderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order was not found"));
        if (!riderId.equals(first.getRiderId()) || first.getStatus() != OrderStatus.READY) {
            throw new ApiException(HttpStatus.CONFLICT, "BATCH_ROUTE_NOT_ACTIVE",
                    "The first order must be an active READY order assigned to this rider");
        }
        if (!first.getRestaurantId().equals(second.getRestaurantId())
                || Geo.distanceKm(first.getDeliveryLat(), first.getDeliveryLng(),
                second.getDeliveryLat(), second.getDeliveryLng()) > 2.0) {
            throw new ApiException(HttpStatus.CONFLICT, "BATCH_ROUTE_MISMATCH",
                    "Batched orders must share a restaurant and have delivery locations within 2 km");
        }
        long activeOrders = orderRepository.countActiveOrders(riderId, ACTIVE_ORDER_STATUSES);
        if (activeOrders >= rider.getCapacity()) {
            throw new ApiException(HttpStatus.CONFLICT, "RIDER_CAPACITY_EXCEEDED",
                    "Rider does not have capacity for another order");
        }
        second.assignRider(riderId, Instant.now());
        secondJob.setStatus(DispatchStatus.COMPLETED);
        events.publishEvent(new OrderTrackingChanged(secondOrderId));
        return List.of(firstOrderId, secondOrderId);
    }

    public record AcceptanceResult(boolean accepted, String reason) {
    }
}

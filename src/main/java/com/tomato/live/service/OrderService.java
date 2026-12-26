package com.tomato.live.service;

import com.tomato.live.domain.ActorRole;
import com.tomato.live.domain.Customer;
import com.tomato.live.domain.DispatchJob;
import com.tomato.live.domain.DispatchStatus;
import com.tomato.live.domain.FoodOrder;
import com.tomato.live.domain.OrderStatus;
import com.tomato.live.domain.Restaurant;
import com.tomato.live.dto.CreateOrderRequest;
import com.tomato.live.dto.OrderResponse;
import com.tomato.live.repository.CustomerRepository;
import com.tomato.live.repository.DispatchJobRepository;
import com.tomato.live.repository.FoodOrderRepository;
import com.tomato.live.repository.RestaurantRepository;
import com.tomato.live.repository.DeliveryOfferRepository;
import com.tomato.live.domain.OfferStatus;
import com.tomato.live.security.ActorGuard;
import com.tomato.live.tracking.OrderTrackingChanged;
import com.tomato.live.web.ApiException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class OrderService {
    private final CustomerRepository customerRepository;
    private final RestaurantRepository restaurantRepository;
    private final FoodOrderRepository orderRepository;
    private final DispatchJobRepository dispatchJobRepository;
    private final DeliveryOfferRepository offerRepository;
    private final DispatchService dispatchService;
    private final ApplicationEventPublisher events;

    public OrderService(CustomerRepository customerRepository, RestaurantRepository restaurantRepository,
                        FoodOrderRepository orderRepository, DispatchJobRepository dispatchJobRepository,
                        DeliveryOfferRepository offerRepository, DispatchService dispatchService,
                        ApplicationEventPublisher events) {
        this.customerRepository = customerRepository;
        this.restaurantRepository = restaurantRepository;
        this.orderRepository = orderRepository;
        this.dispatchJobRepository = dispatchJobRepository;
        this.offerRepository = offerRepository;
        this.dispatchService = dispatchService;
        this.events = events;
    }

    @Transactional
    public OrderResponse create(Jwt jwt, String idempotencyKey, CreateOrderRequest request) {
        String customerId = ActorGuard.requireRole(jwt, ActorRole.CUSTOMER);
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 128) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY",
                    "Idempotency-Key must contain 1 to 128 characters");
        }
        Customer customer = customerRepository.findByIdForUpdate(customerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CUSTOMER_NOT_FOUND",
                        "Customer was not found"));
        return orderRepository.findByCustomerIdAndIdempotencyKey(customerId, idempotencyKey)
                .map(OrderResponse::from)
                .orElseGet(() -> createOrder(customer, idempotencyKey, request));
    }

    private OrderResponse createOrder(Customer customer, String idempotencyKey, CreateOrderRequest request) {
        Restaurant restaurant = restaurantRepository.findById(request.restaurantId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RESTAURANT_NOT_FOUND",
                        "Restaurant was not found"));
        if ((request.deliveryLat() == null) != (request.deliveryLng() == null)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DELIVERY_LOCATION",
                    "Both delivery_lat and delivery_lng must be provided together");
        }
        double lat = request.deliveryLat() == null ? customer.getLat() : request.deliveryLat();
        double lng = request.deliveryLng() == null ? customer.getLng() : request.deliveryLng();
        if (lat < -90 || lat > 90 || lng < -180 || lng > 180) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DELIVERY_LOCATION",
                    "Delivery coordinates are outside valid bounds");
        }
        FoodOrder order = new FoodOrder(UUID.randomUUID().toString(), customer.getId(), restaurant.getId(),
                idempotencyKey, request.total(), lat, lng, Instant.now());
        return OrderResponse.from(orderRepository.save(order));
    }

    @Transactional
    public OrderResponse changeStatus(Jwt jwt, String orderId, OrderStatus next) {
        FoodOrder order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order was not found"));
        if (order.getStatus() == next) {
            authorizeRead(jwt, order);
            return OrderResponse.from(order);
        }
        authorizeTransition(jwt, order, next);
        validateTransition(order, next);
        order.transitionTo(next, Instant.now());
        if (next == OrderStatus.CANCELLED) {
            offerRepository.findByOrderIdAndStatus(orderId, OfferStatus.PENDING)
                    .ifPresent(offer -> offer.setStatus(OfferStatus.DECLINED));
            dispatchJobRepository.findById(orderId).ifPresent(job -> job.setStatus(DispatchStatus.COMPLETED));
        }
        if (next == OrderStatus.READY) {
            dispatchService.enqueue(orderId);
        }
        events.publishEvent(new OrderTrackingChanged(orderId));
        return OrderResponse.from(order);
    }

    @Transactional(readOnly = true)
    public OrderResponse get(Jwt jwt, String orderId) {
        FoodOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order was not found"));
        authorizeRead(jwt, order);
        return OrderResponse.from(order);
    }

    @Transactional(readOnly = true)
    public FoodOrder findForCustomer(Jwt jwt, String orderId) {
        String customerId = ActorGuard.requireRole(jwt, ActorRole.CUSTOMER, ActorRole.ADMIN);
        FoodOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order was not found"));
        if (!ActorGuard.hasRole(jwt, ActorRole.ADMIN) && !order.getCustomerId().equals(customerId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ORDER_FORBIDDEN", "This order belongs to another customer");
        }
        return order;
    }

    private void authorizeTransition(Jwt jwt, FoodOrder order, OrderStatus next) {
        if (ActorGuard.hasRole(jwt, ActorRole.ADMIN)) {
            return;
        }
        String actorId;
        if (next == OrderStatus.READY) {
            actorId = ActorGuard.requireRole(jwt, ActorRole.RESTAURANT);
            if (!order.getRestaurantId().equals(actorId)) {
                throw new ApiException(HttpStatus.FORBIDDEN, "ORDER_FORBIDDEN",
                        "Only the order's restaurant can mark it ready");
            }
            return;
        }
        if (next == OrderStatus.PICKED_UP || next == OrderStatus.DELIVERED) {
            actorId = ActorGuard.requireRole(jwt, ActorRole.RIDER);
            if (order.getRiderId() == null || !order.getRiderId().equals(actorId)) {
                throw new ApiException(HttpStatus.FORBIDDEN, "ORDER_FORBIDDEN",
                        "Only the assigned rider can update this order");
            }
            return;
        }
        if (next == OrderStatus.CANCELLED) {
            actorId = ActorGuard.requireRole(jwt, ActorRole.CUSTOMER);
            if (!order.getCustomerId().equals(actorId)) {
                throw new ApiException(HttpStatus.FORBIDDEN, "ORDER_FORBIDDEN",
                        "Only the order's customer can cancel it");
            }
            return;
        }
        throw new ApiException(HttpStatus.BAD_REQUEST, "ILLEGAL_TRANSITION",
                "Order status can only be advanced by its responsible role");
    }

    private void authorizeRead(Jwt jwt, FoodOrder order) {
        if (ActorGuard.hasRole(jwt, ActorRole.ADMIN)) {
            return;
        }
        String actorId = jwt.getSubject();
        boolean canRead = ActorGuard.hasRole(jwt, ActorRole.CUSTOMER)
                && order.getCustomerId().equals(actorId)
                || ActorGuard.hasRole(jwt, ActorRole.RESTAURANT)
                && order.getRestaurantId().equals(actorId)
                || ActorGuard.hasRole(jwt, ActorRole.RIDER)
                && actorId.equals(order.getRiderId());
        if (!canRead) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ORDER_FORBIDDEN", "You cannot access this order");
        }
    }

    private void validateTransition(FoodOrder order, OrderStatus next) {
        boolean legal = switch (order.getStatus()) {
            case PLACED -> next == OrderStatus.CANCELLED;
            case ACCEPTED -> next == OrderStatus.READY || next == OrderStatus.CANCELLED;
            case READY -> next == OrderStatus.PICKED_UP;
            case PICKED_UP -> next == OrderStatus.DELIVERED;
            case DELIVERED, CANCELLED -> false;
        };
        if (!legal) {
            throw new ApiException(HttpStatus.CONFLICT, "ILLEGAL_TRANSITION",
                    "Cannot change order from " + order.getStatus() + " to " + next);
        }
        if (next == OrderStatus.PICKED_UP && order.getRiderId() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "RIDER_NOT_ASSIGNED",
                    "An order cannot be picked up before a rider accepts it");
        }
    }
}

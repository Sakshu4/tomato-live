package com.tomato.live.service;

import com.tomato.live.domain.Customer;
import com.tomato.live.domain.OrderStatus;
import com.tomato.live.domain.Restaurant;
import com.tomato.live.dto.CreateOrderRequest;
import com.tomato.live.dto.OrderResponse;
import com.tomato.live.dto.PaymentWebhook;
import com.tomato.live.repository.CustomerRepository;
import com.tomato.live.repository.DispatchJobRepository;
import com.tomato.live.repository.FoodOrderRepository;
import com.tomato.live.repository.PaymentEventRepository;
import com.tomato.live.repository.RestaurantRepository;
import com.tomato.live.web.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.jwt.Jwt;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest(properties = {
        "app.dispatch.poll-delay-ms=60000",
        "app.eval.actors-enabled=true"
})
class OrderFlowTest {
    @Autowired
    private CustomerRepository customerRepository;
    @Autowired
    private RestaurantRepository restaurantRepository;
    @Autowired
    private FoodOrderRepository orderRepository;
    @Autowired
    private PaymentEventRepository paymentEventRepository;
    @Autowired
    private DispatchJobRepository dispatchJobRepository;
    @Autowired
    private OrderService orderService;
    @Autowired
    private PaymentService paymentService;

    @Test
    void idempotentCreationPaymentAndLegalTransitionsAreEnforced() {
        String customerId = UUID.randomUUID().toString();
        String restaurantId = UUID.randomUUID().toString();
        customerRepository.save(new Customer(customerId, 37.77, -122.42));
        restaurantRepository.save(new Restaurant(restaurantId, 37.77, -122.42));

        CreateOrderRequest request = new CreateOrderRequest(restaurantId, new BigDecimal("19.50"),
                null, null, null);
        OrderResponse created = orderService.create(jwt(customerId, "CUSTOMER"), "retry-1", request);
        OrderResponse retry = orderService.create(jwt(customerId, "CUSTOMER"), "retry-1", request);
        assertEquals(created.id(), retry.id());
        assertEquals(OrderStatus.PLACED, created.status());
        assertEquals(1, orderRepository.findByCustomerIdAndIdempotencyKey(customerId, "retry-1").stream().count());

        PaymentWebhook webhook = new PaymentWebhook("evt-" + UUID.randomUUID(), "payment.succeeded",
                new PaymentWebhook.Data(created.id(), new BigDecimal("19.50")));
        paymentService.process(webhook);
        paymentService.process(webhook);
        assertEquals(OrderStatus.ACCEPTED, orderRepository.findById(created.id()).orElseThrow().getStatus());
        assertEquals(1, paymentEventRepository.count());

        OrderResponse ready = orderService.changeStatus(jwt(restaurantId, "RESTAURANT"),
                created.id(), OrderStatus.READY);
        assertEquals(OrderStatus.READY, ready.status());
        assertNotNull(dispatchJobRepository.findById(created.id()).orElse(null));
        assertThrows(ApiException.class, () -> orderService.changeStatus(
                jwt("admin", "ADMIN"), created.id(), OrderStatus.DELIVERED));
    }

    private Jwt jwt(String subject, String role) {
        return Jwt.withTokenValue("test-token")
                .header("alg", "HS256")
                .subject(subject)
                .claim("roles", List.of(role))
                .build();
    }
}

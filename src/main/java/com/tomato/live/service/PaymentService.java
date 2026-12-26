package com.tomato.live.service;

import com.tomato.live.domain.FoodOrder;
import com.tomato.live.domain.OrderStatus;
import com.tomato.live.domain.PaymentEvent;
import com.tomato.live.dto.PaymentWebhook;
import com.tomato.live.repository.FoodOrderRepository;
import com.tomato.live.repository.PaymentEventRepository;
import com.tomato.live.tracking.OrderTrackingChanged;
import com.tomato.live.web.ApiException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class PaymentService {
    private final FoodOrderRepository orderRepository;
    private final PaymentEventRepository eventRepository;
    private final ApplicationEventPublisher events;

    public PaymentService(FoodOrderRepository orderRepository, PaymentEventRepository eventRepository,
                          ApplicationEventPublisher events) {
        this.orderRepository = orderRepository;
        this.eventRepository = eventRepository;
        this.events = events;
    }

    @Transactional
    public void process(PaymentWebhook webhook) {
        if (!"payment.succeeded".equals(webhook.type())) {
            return;
        }
        FoodOrder order = orderRepository.findByIdForUpdate(webhook.data().orderId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order was not found"));
        PaymentEvent existing = eventRepository.findById(webhook.id()).orElse(null);
        if (existing != null) {
            if (!existing.getOrderId().equals(order.getId())
                    || existing.getAmount().compareTo(webhook.data().amount()) != 0) {
                throw new ApiException(HttpStatus.CONFLICT, "PAYMENT_EVENT_REUSED",
                        "Payment event id was already used with different data");
            }
            return;
        }
        if (order.getTotal().compareTo(webhook.data().amount()) != 0) {
            throw new ApiException(HttpStatus.CONFLICT, "PAYMENT_AMOUNT_MISMATCH",
                    "Payment amount does not match the order total");
        }
        if (order.getStatus() == OrderStatus.PLACED) {
            order.acceptPayment(Instant.now());
            events.publishEvent(new OrderTrackingChanged(order.getId()));
        } else if (order.getStatus() != OrderStatus.ACCEPTED) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_NOT_PAYABLE",
                    "Payment cannot be applied to an order in status " + order.getStatus());
        }
        eventRepository.save(new PaymentEvent(webhook.id(), order.getId(), webhook.data().amount(), Instant.now()));
    }
}

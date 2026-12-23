
package tomato_live.order.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tomato_live.order.entity.CustomerOrder;
import tomato_live.order.entity.OrderStatus;
import tomato_live.order.repository.OrderRepository;
import tomato_live.dispatch.service.DispatchService;
import tomato_live.tracking.service.TrackingService;

import java.util.List;
import java.util.UUID;

@Service
public class OrderService {

    private final OrderRepository orderRepository;
    private final DispatchService dispatchService;
    private final TrackingService trackingService;

    public OrderService(
            OrderRepository orderRepository,
            DispatchService dispatchService,
            TrackingService trackingService) {
        this.orderRepository = orderRepository;
        this.dispatchService = dispatchService;
        this.trackingService = trackingService;
    }

    @Transactional
    public CustomerOrder createOrder(
            CustomerOrder order,
            String idempotencyKey,
            String customerId) {

        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException(
                    "Idempotency-Key header is required");
        }

        if (customerId == null || customerId.isBlank()) {
            throw new IllegalArgumentException("Customer identity is required");
        }

        var existingOrder =
                orderRepository.findByIdempotencyKey(idempotencyKey);

        if (existingOrder.isPresent()) {
            CustomerOrder existing = existingOrder.get();

            if (!customerId.equals(existing.getCustomerId())) {
                throw new IllegalArgumentException("Order not found");
            }

            return existing;
        }

        // Never trust customerId supplied in the request body.
        order.setCustomerId(customerId);
        order.setIdempotencyKey(idempotencyKey);
        order.setStatus(OrderStatus.PLACED);

        return orderRepository.save(order);
    }

    @Transactional(readOnly = true)
    public CustomerOrder getOrderById(
            UUID id, String customerId) {

        return orderRepository.findByIdAndCustomerId(id, customerId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Order not found"));
    }

    @Transactional(readOnly = true)
    public List<CustomerOrder> getCustomerOrders(String customerId) {
        return orderRepository.findByCustomerId(customerId);
    }

    // Internal lookup for trusted backend services.
    @Transactional(readOnly = true)
    public CustomerOrder getOrderById(UUID id) {
        return orderRepository.findById(id)
                .orElseThrow(() ->
                        new RuntimeException("Order not found"));
    }

    @Transactional(readOnly = true)
    public List<CustomerOrder> getAllOrders() {
        return orderRepository.findAll();
    }

    @Transactional
    public CustomerOrder updateStatus(
            UUID id, OrderStatus newStatus) {

        CustomerOrder order = orderRepository.findByIdForUpdate(id)
                .orElseThrow(() ->
                        new RuntimeException("Order not found"));

        OrderStatus current = order.getStatus();

        boolean valid =
                (current == OrderStatus.PLACED
                        && newStatus == OrderStatus.ACCEPTED)
                        || (current == OrderStatus.ACCEPTED
                        && newStatus == OrderStatus.READY)
                        || (current == OrderStatus.READY
                        && newStatus == OrderStatus.PICKED_UP)
                        || (current == OrderStatus.PICKED_UP
                        && newStatus == OrderStatus.DELIVERED)
                        || (current != OrderStatus.DELIVERED
                        && current != OrderStatus.CANCELLED
                        && newStatus == OrderStatus.CANCELLED);

        if (!valid) {
            throw new IllegalArgumentException(
                    "Invalid order status transition");
        }

        order.setStatus(newStatus);

        if (newStatus == OrderStatus.READY) {
            if (order.getRestaurantLat() == null
                    || order.getRestaurantLng() == null) {
                throw new IllegalStateException(
                        "Restaurant location is missing");
            }

            dispatchService.dispatchToNearestRider(
                    order.getId(),
                    order.getRestaurantLat(),
                    order.getRestaurantLng()
            );
        }

        CustomerOrder savedOrder = orderRepository.save(order);

        trackingService.publishOrderUpdate(id);

        return savedOrder;
    }
}

package tomato_live.order.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tomato_live.order.entity.CustomerOrder;
import tomato_live.order.entity.OrderStatus;
import tomato_live.order.repository.OrderRepository;

import java.util.List;
import java.util.UUID;

@Service
public class OrderService {

    private final OrderRepository orderRepository;

    public OrderService(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    @Transactional
    public CustomerOrder createOrder(
            CustomerOrder order, String idempotencyKey) {

        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException(
                    "Idempotency-Key header is required");
        }

        var existingOrder =
                orderRepository.findByIdempotencyKey(idempotencyKey);

        if (existingOrder.isPresent()) {
            return existingOrder.get();
        }

        order.setIdempotencyKey(idempotencyKey);
        order.setStatus(OrderStatus.PLACED);

        return orderRepository.save(order);
    }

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

        return orderRepository.save(order);
    }
}
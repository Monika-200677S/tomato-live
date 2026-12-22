
package tomato_live.order.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tomato_live.order.entity.CustomerOrder;
import tomato_live.order.entity.OrderStatus;
import tomato_live.order.repository.OrderRepository;
import tomato_live.dispatch.service.DispatchService;
import tomato_live.rider.entity.Rider;

import java.util.List;
import java.util.UUID;

@Service
public class OrderService {

    private final OrderRepository orderRepository;
    private final DispatchService dispatchService;

    public OrderService(
            OrderRepository orderRepository,
            DispatchService dispatchService) {
        this.orderRepository = orderRepository;
        this.dispatchService = dispatchService;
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

        CustomerOrder order = getOrderById(id);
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

        if (newStatus == OrderStatus.READY) {

            if (order.getRestaurantLat() == null
                    || order.getRestaurantLng() == null) {
                throw new IllegalStateException(
                        "Restaurant location is missing");
            }

            Rider rider = dispatchService.findNearestRider(
                    order.getRestaurantLat(),
                    order.getRestaurantLng());

            if (rider == null) {
                throw new IllegalStateException(
                        "No available rider found");
            }

            // Rider UUID ko String mein convert kiya
            order.setRiderId(rider.getId().toString());

            rider.setActiveOrders(rider.getActiveOrders() + 1);

            if (rider.getActiveOrders() >= rider.getCapacity()) {
                rider.setAvailable(false);
            }
        }

        order.setStatus(newStatus);

        return orderRepository.save(order);
    }
}

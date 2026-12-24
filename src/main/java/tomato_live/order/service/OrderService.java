
package tomato_live.order.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tomato_live.order.entity.CustomerOrder;
import tomato_live.order.entity.OrderStatus;
import tomato_live.order.repository.OrderRepository;
import tomato_live.dispatch.service.DispatchService;
import tomato_live.tracking.service.TrackingService;
import tomato_live.rider.entity.Rider;
import tomato_live.rider.repository.RiderRepository;

import java.util.List;
import java.util.UUID;

@Service
public class OrderService {

    private final OrderRepository orderRepository;
    private final DispatchService dispatchService;
    private final TrackingService trackingService;
    private final RiderRepository riderRepository;

    public OrderService(
            OrderRepository orderRepository,
            DispatchService dispatchService,
            TrackingService trackingService,
            RiderRepository riderRepository) {

        this.orderRepository = orderRepository;
        this.dispatchService = dispatchService;
        this.trackingService = trackingService;
        this.riderRepository = riderRepository;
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
            throw new IllegalArgumentException(
                    "Customer identity is required");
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

        order.setCustomerId(customerId);
        order.setIdempotencyKey(idempotencyKey);
        order.setStatus(OrderStatus.PLACED);

        return orderRepository.save(order);
    }

    @Transactional(readOnly = true)
    public CustomerOrder getOrderById(UUID id, String customerId) {
        return orderRepository.findByIdAndCustomerId(id, customerId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Order not found"));
    }

    @Transactional(readOnly = true)
    public List<CustomerOrder> getCustomerOrders(String customerId) {
        return orderRepository.findByCustomerId(customerId);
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
    public CustomerOrder updateStatus(UUID id, OrderStatus newStatus) {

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

        // Release rider capacity when delivery completes or
        // an already-assigned order is cancelled.
        if (newStatus == OrderStatus.DELIVERED
                || newStatus == OrderStatus.CANCELLED) {

            releaseRiderCapacity(order);
        }

        CustomerOrder savedOrder = orderRepository.save(order);

        trackingService.publishOrderUpdate(id);

        return savedOrder;
    }

    private void releaseRiderCapacity(CustomerOrder order) {

        if (order.getRiderId() == null
                || order.getRiderId().isBlank()) {
            return;
        }

        UUID riderId = UUID.fromString(order.getRiderId());

        Rider rider = riderRepository.findByIdForUpdate(riderId)
                .orElse(null);

        if (rider == null) {
            return;
        }

        if (rider.getActiveOrders() > 0) {
            rider.setActiveOrders(rider.getActiveOrders() - 1);
        }

        if (rider.getActiveOrders() < rider.getCapacity()) {
            rider.setAvailable(true);
        }

        riderRepository.save(rider);
    }
}

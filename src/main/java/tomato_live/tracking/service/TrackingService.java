
package tomato_live.tracking.service;

import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tomato_live.order.entity.CustomerOrder;
import tomato_live.order.repository.OrderRepository;
import tomato_live.rider.entity.Rider;
import tomato_live.rider.repository.RiderRepository;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Service
public class TrackingService {

    private final OrderRepository orderRepository;
    private final RiderRepository riderRepository;

    private final ConcurrentHashMap<UUID,
            CopyOnWriteArrayList<SseEmitter>> connections =
            new ConcurrentHashMap<>();

    public TrackingService(
            OrderRepository orderRepository,
            RiderRepository riderRepository) {
        this.orderRepository = orderRepository;
        this.riderRepository = riderRepository;
    }

    public SseEmitter subscribe(UUID orderId) {
        orderRepository.findById(orderId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Order not found"));

        SseEmitter emitter = new SseEmitter(0L);

        connections.computeIfAbsent(
                orderId,
                id -> new CopyOnWriteArrayList<>()
        ).add(emitter);

        emitter.onCompletion(() -> remove(orderId, emitter));
        emitter.onTimeout(() -> remove(orderId, emitter));
        emitter.onError(error -> remove(orderId, emitter));

        sendUpdate(orderId, emitter);

        return emitter;
    }

    public void publishOrderUpdate(UUID orderId) {
        CopyOnWriteArrayList<SseEmitter> emitters =
                connections.get(orderId);

        if (emitters == null) {
            return;
        }

        for (SseEmitter emitter : emitters) {
            sendUpdate(orderId, emitter);
        }
    }

    public void publishRiderLocationUpdate(UUID riderId) {

        List<CustomerOrder> orders = orderRepository.findAll()
                .stream()
                .filter(order ->
                        riderId.toString().equals(order.getRiderId()))
                .toList();

        for (CustomerOrder order : orders) {
            publishOrderUpdate(order.getId());
        }
    }

    private void sendUpdate(UUID orderId, SseEmitter emitter) {
        try {
            CustomerOrder order = orderRepository.findById(orderId)
                    .orElseThrow();

            Rider rider = null;

            if (order.getRiderId() != null) {
                try {
                    rider = riderRepository.findById(
                            UUID.fromString(order.getRiderId())
                    ).orElse(null);
                } catch (IllegalArgumentException ignored) {
                    // Invalid rider ID.
                }
            }

            TrackingUpdate update = new TrackingUpdate(
                    order.getId(),
                    order.getStatus().name(),
                    rider == null ? null : rider.getLatitude(),
                    rider == null ? null : rider.getLongitude()
            );

            emitter.send(
                    SseEmitter.event()
                            .name("order-update")
                            .data(update)
            );

        } catch (IOException | RuntimeException exception) {
            emitter.completeWithError(exception);
            remove(orderId, emitter);
        }
    }

    private void remove(UUID orderId, SseEmitter emitter) {
        CopyOnWriteArrayList<SseEmitter> emitters =
                connections.get(orderId);

        if (emitters != null) {
            emitters.remove(emitter);

            if (emitters.isEmpty()) {
                connections.remove(orderId, emitters);
            }
        }
    }

    public record TrackingUpdate(
            UUID orderId,
            String status,
            Double riderLatitude,
            Double riderLongitude
    ) {}
}

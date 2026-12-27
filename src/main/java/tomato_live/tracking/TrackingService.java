package tomato_live.tracking;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tomato_live.common.Geo;
import tomato_live.order.CustomerOrder;
import tomato_live.order.OrderChanged;
import tomato_live.order.OrderRepository;
import tomato_live.order.OrderStatus;
import tomato_live.rider.ActiveOrderIndex;
import tomato_live.rider.LocationStore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * SSE gateway. Changes are announced on a Redis channel, so whichever instance holds
 * the customer's connection delivers them.
 */
@Service
public class TrackingService implements MessageListener {

    public static final String CHANNEL = "order-updates";
    private static final Logger log = LoggerFactory.getLogger(TrackingService.class);

    private final OrderRepository orders;
    private final LocationStore locations;
    private final ActiveOrderIndex activeOrders;
    private final StringRedisTemplate redis;
    private final Map<UUID, List<SseEmitter>> connections = new ConcurrentHashMap<>();

    public TrackingService(OrderRepository orders, LocationStore locations,
                           ActiveOrderIndex activeOrders, StringRedisTemplate redis) {
        this.orders = orders;
        this.locations = locations;
        this.activeOrders = activeOrders;
        this.redis = redis;
    }

    public record TrackingUpdate(UUID orderId, OrderStatus status, UUID riderId,
                                 Double riderLatitude, Double riderLongitude,
                                 Integer etaMinutes, Instant etaAt, String etaBasis, Instant sentAt) {}

    public TrackingUpdate snapshot(CustomerOrder order) {
        Geo.Point rider = null;
        if (order.getRiderId() != null) {
            try {
                rider = locations.position(order.getRiderId()).orElse(null);
            } catch (DataAccessException e) {
                log.warn("Rider position unavailable: {}", e.getMessage());
            }
        }
        Instant now = Instant.now();
        Integer eta = EtaCalculator.minutes(order, rider, now);
        return new TrackingUpdate(order.getId(), order.getStatus(), order.getRiderId(),
                rider == null ? null : rider.lat(), rider == null ? null : rider.lng(),
                eta, eta == null ? null : now.plusSeconds(eta * 60L),
                eta == null ? null : EtaCalculator.basis(order, rider), now);
    }

    public SseEmitter subscribe(CustomerOrder order) {
        UUID id = order.getId();
        SseEmitter emitter = new SseEmitter(30 * 60 * 1000L);
        connections.computeIfAbsent(id, k -> new CopyOnWriteArrayList<>()).add(emitter);
        emitter.onCompletion(() -> remove(id, emitter));
        emitter.onTimeout(emitter::complete);
        emitter.onError(e -> remove(id, emitter));
        // Repairs the ping fan-out index if Redis lost it.
        if (order.getRiderId() != null && order.getStatus() != OrderStatus.DELIVERED
                && order.getStatus() != OrderStatus.CANCELLED) {
            activeOrders.add(order.getRiderId(), id);
        }
        // Re-read after registering so a change made in between is not lost.
        send(id, emitter, snapshot(orders.findById(id).orElse(order)));
        return emitter;
    }

    public void publish(UUID orderId) {
        redis.convertAndSend(CHANNEL, orderId.toString());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderChanged(OrderChanged change) {
        // The change is already committed; a Redis outage must not fail the request.
        try {
            if (change.riderId() != null) {
                if (change.finished()) {
                    activeOrders.remove(change.riderId(), change.orderId());
                } else {
                    activeOrders.add(change.riderId(), change.orderId());
                }
            }
            publish(change.orderId());
        } catch (DataAccessException e) {
            log.warn("Live update for order {} not published: {}", change.orderId(), e.getMessage());
        }
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        UUID orderId = UUID.fromString(new String(message.getBody(), StandardCharsets.UTF_8));
        List<SseEmitter> emitters = connections.get(orderId);
        if (emitters == null || emitters.isEmpty()) {
            return;
        }
        orders.findById(orderId).ifPresent(order -> {
            TrackingUpdate update = snapshot(order);
            emitters.forEach(e -> send(orderId, e, update));
        });
    }

    /** Keeps proxies from closing idle streams and drops dead ones. */
    @Scheduled(fixedDelay = 15_000)
    public void heartbeat() {
        connections.forEach((orderId, emitters) -> emitters.forEach(emitter -> {
            try {
                synchronized (emitter) {
                    emitter.send(SseEmitter.event().comment("ping"));
                }
            } catch (IOException | IllegalStateException e) {
                remove(orderId, emitter);
            }
        }));
    }

    private void send(UUID orderId, SseEmitter emitter, TrackingUpdate update) {
        try {
            synchronized (emitter) {
                emitter.send(SseEmitter.event().name("order-update").data(update));
            }
        } catch (IOException | IllegalStateException e) {
            remove(orderId, emitter);
        }
    }

    private void remove(UUID orderId, SseEmitter emitter) {
        connections.computeIfPresent(orderId, (k, list) -> {
            list.remove(emitter);
            return list.isEmpty() ? null : list;
        });
    }
}

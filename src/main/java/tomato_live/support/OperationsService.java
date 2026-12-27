package tomato_live.support;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tomato_live.order.CustomerOrder;
import tomato_live.order.OrderRepository;
import tomato_live.order.OrderStatus;
import tomato_live.rider.LocationStore;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

@Service
public class OperationsService {

    private final OrderRepository orders;
    private final LocationStore locations;
    private final ZoneId zone;

    public OperationsService(OrderRepository orders, LocationStore locations,
                             @Value("${app.ops.zone}") String zone) {
        this.orders = orders;
        this.locations = locations;
        this.zone = ZoneId.of(zone);
    }

    public DelayClassifier.Delay classify(CustomerOrder o) {
        UUID rider = o.getRiderId();
        Boolean online = null;
        Instant moved = null;
        if (rider != null) {
            try {
                online = locations.isOnline(rider);
                moved = locations.lastMoved(rider).orElse(null);
            } catch (org.springframework.dao.DataAccessException e) {
                online = null; // unknown, not offline
            }
        }
        return DelayClassifier.classify(new DelayClassifier.Facts(o.getId(), o.getStatus().name(), o.isPaid(),
                o.getCreatedAt(), o.getAcceptedAt(), o.getReadyAt(), o.getAssignedAt(), o.getPickedUpAt(),
                rider != null, online, moved), Instant.now());
    }

    /** Averages are null when there is nothing to average. open_orders_checked is capped at 200. */
    public record Summary(int open_orders_checked, long total_delayed_orders,
                          Map<String, Long> delay_distribution, Double average_delivery_minutes_today,
                          Double average_rider_assignment_seconds_today, long orders_with_stale_rider_location,
                          List<DelayClassifier.Delay> delayed) {}

    public Summary summary() {
        List<CustomerOrder> open = orders.findTop200ByStatusInOrderByCreatedAtAsc(List.of(
                OrderStatus.PLACED, OrderStatus.ACCEPTED, OrderStatus.READY, OrderStatus.PICKED_UP));
        List<DelayClassifier.Delay> delayed = open.stream().map(this::classify)
                .filter(DelayClassifier.Delay::delay_detected).toList();
        Map<String, Long> distribution = new TreeMap<>();
        delayed.forEach(d -> distribution.merge(d.delay_reason().name(), 1L, Long::sum));
        long stale = open.stream()
                .filter(o -> o.getRiderId() != null && !locations.isOnline(o.getRiderId()))
                .count();

        Instant today = LocalDate.now(zone).atStartOfDay(zone).toInstant();
        var delivery = orders.findByDeliveredAtAfter(today).stream()
                .mapToLong(o -> Duration.between(o.getCreatedAt(), o.getDeliveredAt()).toSeconds())
                .average();
        var assignment = orders.findByAssignedAtAfter(today).stream()
                .filter(o -> o.getReadyAt() != null)
                .mapToLong(o -> Duration.between(o.getReadyAt(), o.getAssignedAt()).toSeconds())
                .average();
        return new Summary(open.size(), delayed.size(), distribution,
                delivery.isPresent() ? delivery.getAsDouble() / 60 : null,
                assignment.isPresent() ? assignment.getAsDouble() : null,
                stale, delayed);
    }
}

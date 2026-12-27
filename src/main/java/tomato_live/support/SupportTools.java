package tomato_live.support;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import tomato_live.auth.AuthUser;
import tomato_live.common.ApiException;
import tomato_live.order.CustomerOrder;
import tomato_live.order.OrderService;
import tomato_live.order.OrderStatus;
import tomato_live.rider.LocationStore;
import tomato_live.tracking.TrackingService;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The allowlist. The assistant can learn nothing except through these, each authorized per call. */
@Component
public class SupportTools {

    public static final String ORDER_DETAILS = "get_order_details";
    public static final String RIDER_LOCATION = "get_rider_location";
    public static final String ETA = "calculate_order_eta";
    public static final String HISTORY = "get_order_event_history";
    public static final String DELAY = "classify_delivery_delay";
    public static final String OPS_SUMMARY = "get_operations_delay_summary";

    private final OrderService orders;
    private final TrackingService tracking;
    private final LocationStore locations;
    private final OperationsService operations;

    public SupportTools(OrderService orders, TrackingService tracking, LocationStore locations,
                        OperationsService operations) {
        this.orders = orders;
        this.tracking = tracking;
        this.locations = locations;
        this.operations = operations;
    }

    public List<LlmProvider.ToolSpec> specs(AuthUser me, boolean hasOrder) {
        List<LlmProvider.ToolSpec> specs = new ArrayList<>();
        if (hasOrder) {
            specs.add(spec(ORDER_DETAILS, "Status, payment, rider assignment and history of the order", "order_id"));
            specs.add(spec(RIDER_LOCATION, "Current position and freshness of the assigned rider", "rider_id"));
            specs.add(spec(ETA, "Estimated arrival computed from current coordinates", "order_id"));
            specs.add(spec(HISTORY, "Timestamps of each stage of the order", "order_id"));
            specs.add(spec(DELAY, "Whether the order is delayed, why, and the evidence", "order_id"));
        }
        if (me.isAdmin()) {
            specs.add(new LlmProvider.ToolSpec(OPS_SUMMARY, "Delay statistics across all orders",
                    Map.of("type", "object", "properties", Map.of())));
        }
        return specs;
    }

    private static LlmProvider.ToolSpec spec(String name, String description, String argument) {
        return new LlmProvider.ToolSpec(name, description, Map.of("type", "object",
                "properties", Map.of(argument, Map.of("type", "string")),
                "required", List.of(argument)));
    }

    /** orderId is the order this conversation is about; arguments may not point elsewhere. */
    public Map<String, Object> call(String tool, Map<?, ?> arguments, UUID orderId, AuthUser me) {
        if (tool.equals(OPS_SUMMARY)) {
            if (!me.isAdmin()) {
                throw ApiException.forbidden("Operations data is for admins only");
            }
            var s = operations.summary();
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("total_delayed_orders", s.total_delayed_orders());
            result.put("delay_distribution", s.delay_distribution());
            result.put("average_delivery_minutes_today", s.average_delivery_minutes_today());
            result.put("average_rider_assignment_seconds_today", s.average_rider_assignment_seconds_today());
            result.put("orders_with_stale_rider_location", s.orders_with_stale_rider_location());
            return result;
        }
        if (orderId == null) {
            throw ApiException.badRequest("No order selected");
        }
        CustomerOrder order = orders.getVisible(orderId, me);
        Object wanted = arguments.get("order_id");
        if (wanted != null && !wanted.toString().equals(orderId.toString())) {
            throw ApiException.notFound("Order");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("order_id", orderId.toString());
        switch (tool) {
            case ORDER_DETAILS -> {
                result.put("status", order.getStatus().name());
                result.put("restaurant_id", order.getRestaurantId().toString());
                result.put("created_at", order.getCreatedAt().toString());
                result.put("paid", order.isPaid());
                result.put("rider_assigned", order.getRiderId() != null);
                result.put("rider_id", order.getRiderId() == null ? null : order.getRiderId().toString());
                result.put("history", history(order));
            }
            case RIDER_LOCATION -> {
                Object rider = arguments.get("rider_id");
                if (order.getRiderId() == null) {
                    result.put("available", false);
                    result.put("reason", "no rider assigned yet");
                } else if (rider != null && !rider.toString().equals(order.getRiderId().toString())) {
                    throw ApiException.notFound("Rider");
                } else if (closed(order)) {
                    result.put("available", false);
                    result.put("reason", "order is closed, rider position is no longer shared");
                } else {
                    riderLocation(order.getRiderId(), result);
                }
            }
            case ETA -> {
                var now = tracking.snapshot(order);
                boolean reliable = now.etaMinutes() != null && "coordinates".equals(now.etaBasis());
                result.put("status", order.getStatus().name());
                result.put("eta_minutes", reliable ? now.etaMinutes() : null);
                if (!reliable) {
                    result.put("reason", closed(order) ? "order is closed"
                            : "current rider or drop coordinates are unavailable");
                }
            }
            case HISTORY -> {
                result.put("status", order.getStatus().name());
                result.put("history", history(order));
            }
            case DELAY -> {
                var delay = operations.classify(order);
                result.put("delay_detected", delay.delay_detected());
                result.put("delay_reason", delay.delay_reason() == null ? null : delay.delay_reason().name());
                result.put("evidence", delay.evidence());
                result.put("confidence", delay.confidence());
                result.put("recommended_action", delay.recommended_action());
            }
            default -> throw ApiException.badRequest("Unknown tool");
        }
        return result;
    }

    private void riderLocation(UUID rider, Map<String, Object> result) {
        try {
            boolean online = locations.isOnline(rider);
            result.put("online", online);
            result.put("stale", !online);
            result.put("last_update", locations.lastSeen(rider).map(Instant::toString).orElse(null));
            result.put("last_moved", locations.lastMoved(rider).map(Instant::toString).orElse(null));
            var position = locations.position(rider);
            result.put("available", position.isPresent());
            position.ifPresent(p -> {
                result.put("lat", p.lat());
                result.put("lng", p.lng());
            });
        } catch (DataAccessException e) {
            result.put("available", false);
            result.put("reason", "location service is unavailable");
        }
    }

    private static boolean closed(CustomerOrder o) {
        return o.getStatus() == OrderStatus.DELIVERED || o.getStatus() == OrderStatus.CANCELLED;
    }

    private static List<Map<String, String>> history(CustomerOrder o) {
        List<Map<String, String>> events = new ArrayList<>();
        add(events, "PLACED", o.getCreatedAt());
        add(events, "PAYMENT_SUCCEEDED", o.getPaidAt());
        add(events, "ACCEPTED", o.getAcceptedAt());
        add(events, "READY", o.getReadyAt());
        add(events, "RIDER_ASSIGNED", o.getAssignedAt());
        add(events, "PICKED_UP", o.getPickedUpAt());
        add(events, "DELIVERED", o.getDeliveredAt());
        add(events, "CANCELLED", o.getCancelledAt());
        return events;
    }

    private static void add(List<Map<String, String>> events, String name, Instant at) {
        if (at != null) {
            events.add(Map.of("event", name, "at", at.toString()));
        }
    }
}

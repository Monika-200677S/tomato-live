package tomato_live.order;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tomato_live.auth.AuthUser;
import tomato_live.common.ApiException;
import tomato_live.common.Bodies;
import tomato_live.common.Geo;
import tomato_live.dispatch.DispatchJob;
import tomato_live.dispatch.DispatchJobRepository;
import tomato_live.dispatch.OfferStatus;
import tomato_live.dispatch.RiderOfferRepository;
import tomato_live.rider.Rider;
import tomato_live.rider.RiderRepository;
import tomato_live.user.AppUser;
import tomato_live.user.Role;
import tomato_live.user.UserRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

@Service
public class OrderService {

    private final OrderRepository orders;
    private final UserRepository users;
    private final RiderRepository riders;
    private final RiderOfferRepository offers;
    private final DispatchJobRepository jobs;
    private final ApplicationEventPublisher events;

    public OrderService(OrderRepository orders, UserRepository users, RiderRepository riders,
                        RiderOfferRepository offers, DispatchJobRepository jobs,
                        ApplicationEventPublisher events) {
        this.orders = orders;
        this.users = users;
        this.riders = riders;
        this.offers = offers;
        this.jobs = jobs;
        this.events = events;
    }

    /**
     * Deliberately not @Transactional: when two requests race with the same key, the loser's
     * insert hits the unique constraint and then reads the winner's committed row.
     */
    public CustomerOrder create(Map<String, Object> body, String key, UUID customerId) {
        if (key == null || key.isBlank() || key.length() > 200) {
            throw ApiException.badRequest("Idempotency-Key header is required (max 200 characters)");
        }
        String hash = hash(body);
        var existing = orders.findByCustomerIdAndIdempotencyKey(customerId, key);
        if (existing.isPresent()) {
            return sameRequest(existing.get(), hash);
        }
        CustomerOrder order = build(body, key, hash, customerId);
        try {
            return orders.saveAndFlush(order);
        } catch (DataIntegrityViolationException e) {
            return orders.findByCustomerIdAndIdempotencyKey(customerId, key)
                    .map(winner -> sameRequest(winner, hash))
                    .orElseThrow(() -> e);
        }
    }

    private CustomerOrder sameRequest(CustomerOrder existing, String hash) {
        if (!existing.getRequestHash().equals(hash)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "IDEMPOTENCY_KEY_REUSED",
                    "This Idempotency-Key was already used with a different body");
        }
        return existing;
    }

    private CustomerOrder build(Map<String, Object> body, String key, String hash, UUID customerId) {
        UUID restaurantId = Bodies.uuid(Bodies.text(body, "restaurant_id", "restaurantId"), "restaurant_id");
        AppUser restaurant = users.findById(restaurantId)
                .filter(u -> u.getRole() == Role.RESTAURANT)
                .orElseThrow(() -> ApiException.notFound("Restaurant"));

        Geo.Point pickup = nested(body, "restaurant_location", "restaurantLocation", "pickup");
        if (pickup == null) {
            pickup = flat(body, "restaurantLat", "restaurantLng", "restaurant_lat", "restaurant_lng");
        }
        if (restaurant.getLat() != null) {
            pickup = new Geo.Point(restaurant.getLat(), restaurant.getLng());
        }
        if (pickup == null) {
            throw ApiException.badRequest("Restaurant has no location");
        }

        Geo.Point drop = nested(body, "drop", "dropoff", "delivery_location", "deliveryLocation",
                "customer_location", "customerLocation", "location");
        if (drop == null) {
            drop = flat(body, "customerLat", "customerLng", "customer_lat", "customer_lng");
        }

        return new CustomerOrder(customerId, restaurantId, key, hash, total(body), pickup, drop,
                Bodies.text(body, "address", "delivery_address", "deliveryAddress"));
    }

    private static Geo.Point nested(Map<String, Object> body, String... names) {
        return Bodies.first(body, names) instanceof Map<?, ?> map ? Bodies.point(map) : null;
    }

    private static Geo.Point flat(Map<String, Object> body, String lat, String lng,
                                  String lat2, String lng2) {
        BigDecimal a = Bodies.number(Bodies.first(body, lat, lat2), lat);
        BigDecimal b = Bodies.number(Bodies.first(body, lng, lng2), lng);
        return a == null || b == null ? null : new Geo.Point(a.doubleValue(), b.doubleValue());
    }

    /** An explicit total wins; otherwise it is the sum of price x quantity over items. */
    static BigDecimal total(Map<String, Object> body) {
        BigDecimal total = Bodies.number(
                Bodies.first(body, "total", "amount", "total_amount", "totalAmount"), "total");
        if (total == null && Bodies.first(body, "items") instanceof List<?> items) {
            total = BigDecimal.ZERO;
            for (Object raw : items) {
                if (!(raw instanceof Map<?, ?> item)) {
                    throw ApiException.badRequest("Each item must be an object");
                }
                BigDecimal price = Bodies.number(Bodies.first(item, "price", "unit_price"), "price");
                BigDecimal qty = Bodies.number(Bodies.first(item, "qty", "quantity"), "quantity");
                if (price == null || price.signum() < 0 || (qty != null && qty.signum() <= 0)) {
                    throw ApiException.badRequest("Items need a price and a positive quantity");
                }
                total = total.add(price.multiply(qty == null ? BigDecimal.ONE : qty));
            }
        }
        if (total == null || total.signum() <= 0) {
            throw ApiException.badRequest("A positive total (or priced items) is required");
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    private static String hash(Map<String, Object> body) {
        try {
            byte[] bytes = new TreeMap<>(body).toString().getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Returns the order only to people connected to it; everyone else gets 404. */
    public CustomerOrder getVisible(UUID id, AuthUser me) {
        return orders.findById(id)
                .filter(o -> canSee(o, me))
                .orElseThrow(() -> ApiException.notFound("Order"));
    }

    private boolean canSee(CustomerOrder o, AuthUser me) {
        return switch (me.role()) {
            case ADMIN -> true;
            case CUSTOMER -> o.getCustomerId().equals(me.id());
            case RESTAURANT -> o.getRestaurantId().equals(me.id());
            case RIDER -> o.getRiderId() != null && riders.findByUserId(me.id())
                    .map(r -> r.getId().equals(o.getRiderId())).orElse(false);
        };
    }

    public List<CustomerOrder> list(AuthUser me) {
        if (me.isAdmin()) {
            return orders.findTop100ByOrderByCreatedAtDesc();
        }
        return orders.findTop100ByCustomerIdOrderByCreatedAtDesc(me.id());
    }

    @Transactional
    public CustomerOrder changeStatus(UUID id, OrderStatus next, AuthUser me) {
        // Lock order: always the order row first, then the rider row.
        CustomerOrder order = orders.findByIdForUpdate(id)
                .filter(o -> canSee(o, me))
                .orElseThrow(() -> ApiException.notFound("Order"));
        OrderStatus current = order.getStatus();

        // The payment webhook may already have accepted the order; confirming it again is harmless.
        if (current == OrderStatus.ACCEPTED && next == OrderStatus.ACCEPTED
                && (me.role() == Role.RESTAURANT || me.isAdmin())) {
            return order;
        }
        if (!OrderStateMachine.isLegal(current, next)) {
            throw ApiException.conflict("ILLEGAL_TRANSITION",
                    "Cannot move an order from " + current + " to " + next);
        }
        if (!OrderStateMachine.roleMay(me.role(), current, next)) {
            throw ApiException.forbidden("Your role cannot set " + next + " now");
        }
        if (next == OrderStatus.ACCEPTED && !order.isPaid()) {
            throw ApiException.conflict("PAYMENT_REQUIRED", "Order is not paid yet");
        }
        if (next == OrderStatus.PICKED_UP && order.getRiderId() == null) {
            throw ApiException.conflict("NO_RIDER", "No rider is assigned yet");
        }

        order.moveTo(next);

        if (next == OrderStatus.READY) {
            // Queued in the same transaction, so a READY order can never miss dispatch.
            jobs.save(new DispatchJob(order.getId()));
        }
        if (next == OrderStatus.DELIVERED || next == OrderStatus.CANCELLED) {
            jobs.remove(order.getId());
            offers.closeAll(order.getId(), OfferStatus.PENDING, OfferStatus.EXPIRED);
            if (order.getRiderId() != null) {
                riders.findByIdForUpdate(order.getRiderId()).ifPresent(Rider::releaseOrder);
            }
        }
        events.publishEvent(OrderChanged.of(order));
        return order;
    }
}

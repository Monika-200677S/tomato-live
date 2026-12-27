package tomato_live.rider;

import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import tomato_live.auth.AuthUser;
import tomato_live.common.ApiException;
import tomato_live.common.Bodies;
import tomato_live.common.Geo;
import tomato_live.order.OrderService;
import tomato_live.order.OrderStatus;
import tomato_live.order.OrderView;
import tomato_live.tracking.TrackingService;
import tomato_live.user.Role;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders")
public class RiderController {

    private final RiderAccess access;
    private final LocationStore locations;
    private final ActiveOrderIndex activeOrders;
    private final TrackingService tracking;
    private final RiderRepository riders;
    private final OrderService orders;

    public RiderController(RiderAccess access, LocationStore locations,
                           ActiveOrderIndex activeOrders, TrackingService tracking,
                           RiderRepository riders, OrderService orders) {
        this.access = access;
        this.locations = locations;
        this.activeOrders = activeOrders;
        this.tracking = tracking;
        this.riders = riders;
        this.orders = orders;
    }

    @Operation(summary = "Create my rider profile (no-op if it exists)")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createProfile(@AuthenticationPrincipal AuthUser me) {
        if (me.role() != Role.RIDER) {
            throw ApiException.forbidden("Only rider accounts have a rider profile");
        }
        Rider rider = riders.findByUserId(me.id())
                .orElseGet(() -> riders.save(new Rider(me.id(), 2)));
        return Map.of("id", rider.getId(), "capacity", rider.getCapacity());
    }

    @Operation(summary = "Assigned rider sets PICKED_UP or DELIVERED")
    @PostMapping("/{riderId}/orders/{orderId}/status")
    public OrderView orderStatus(@PathVariable UUID riderId, @PathVariable UUID orderId,
                                 @RequestBody Map<String, Object> body,
                                 @AuthenticationPrincipal AuthUser me) {
        access.check(riderId, me);
        if (!riderId.equals(orders.getVisible(orderId, me).getRiderId())) {
            throw ApiException.forbidden("This order is not assigned to this rider");
        }
        String status = String.valueOf(Bodies.text(body, "status"));
        if (!status.equals("PICKED_UP") && !status.equals("DELIVERED")) {
            throw ApiException.badRequest("Riders can only set PICKED_UP or DELIVERED");
        }
        return OrderView.of(orders.changeStatus(orderId, OrderStatus.valueOf(status), me));
    }

    @Operation(summary = "Location ping (every 5s). Body: {\"lat\":19.07,\"lng\":72.87}")
    @PostMapping("/{id}/location")
    public Map<String, Object> location(@PathVariable UUID id,
                                        @RequestBody Map<String, Object> body,
                                        @AuthenticationPrincipal AuthUser me) {
        access.check(id, me);
        Geo.Point at = Bodies.point(body);
        if (at == null) {
            throw ApiException.badRequest("lat and lng are required");
        }
        locations.update(id, at);
        activeOrders.ordersOf(id).forEach(orderId -> tracking.publish(UUID.fromString(orderId)));
        return Map.of("id", id, "lat", at.lat(), "lng", at.lng(), "online", true);
    }
}

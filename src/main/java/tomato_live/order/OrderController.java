package tomato_live.order;

import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tomato_live.auth.AuthUser;
import tomato_live.common.ApiException;
import tomato_live.common.Bodies;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService service;

    public OrderController(OrderService service) {
        this.service = service;
    }

    @Operation(summary = "Create an order (customer)", description =
            "Body: {\"restaurant_id\":\"<uuid>\",\"total\":450,\"drop\":{\"lat\":19.08,\"lng\":72.88}}. "
                    + "`items` with price and qty may replace `total`.")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OrderView create(@RequestHeader("Idempotency-Key") String key,
                            @RequestBody Map<String, Object> body,
                            @AuthenticationPrincipal AuthUser me) {
        return OrderView.of(service.create(body, key, me.id()));
    }

    @Operation(summary = "Get one order")
    @GetMapping("/{id}")
    public OrderView get(@PathVariable UUID id, @AuthenticationPrincipal AuthUser me) {
        return OrderView.of(service.getVisible(id, me));
    }

    @Operation(summary = "List my orders (customer) or all recent orders (admin)")
    @GetMapping
    public List<OrderView> list(@AuthenticationPrincipal AuthUser me) {
        return service.list(me).stream().map(OrderView::of).toList();
    }

    @Operation(summary = "Change status", description =
            "Body: {\"status\":\"ACCEPTED|READY|PICKED_UP|DELIVERED|CANCELLED\"}. "
                    + "Restaurant: ACCEPTED, READY, CANCELLED. Assigned rider: PICKED_UP, DELIVERED. "
                    + "Customer: CANCELLED before READY.")
    @PostMapping("/{id}/status")
    public OrderView status(@PathVariable UUID id, @RequestBody Map<String, Object> body,
                            @AuthenticationPrincipal AuthUser me) {
        String value = Bodies.text(body, "status");
        OrderStatus next;
        try {
            next = OrderStatus.valueOf(value == null ? "" : value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Unknown or missing status");
        }
        return OrderView.of(service.changeStatus(id, next, me));
    }
}

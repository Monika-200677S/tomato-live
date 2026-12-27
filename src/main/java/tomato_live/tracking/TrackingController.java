package tomato_live.tracking;

import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tomato_live.auth.AuthUser;
import tomato_live.order.OrderService;

import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
public class TrackingController {

    private final TrackingService tracking;
    private final OrderService orders;

    public TrackingController(TrackingService tracking, OrderService orders) {
        this.tracking = tracking;
        this.orders = orders;
    }

    @Operation(summary = "Live status, rider position and ETA (SSE, event: order-update)")
    @GetMapping(value = "/{id}/track", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter track(@PathVariable UUID id, @AuthenticationPrincipal AuthUser me) {
        return tracking.subscribe(orders.getVisible(id, me));
    }
}

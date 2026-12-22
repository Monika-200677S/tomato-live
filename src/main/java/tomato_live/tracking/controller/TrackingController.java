
package tomato_live.tracking.controller;

import org.springframework.web.bind.annotation.*;
import tomato_live.order.entity.CustomerOrder;
import tomato_live.order.service.OrderService;
import tomato_live.rider.entity.Rider;
import tomato_live.rider.repository.RiderRepository;

import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
public class TrackingController {

    private final OrderService orderService;
    private final RiderRepository riderRepository;

    public TrackingController(
            OrderService orderService,
            RiderRepository riderRepository) {
        this.orderService = orderService;
        this.riderRepository = riderRepository;
    }

    @GetMapping("/{id}/track")
    public TrackingResponse trackOrder(@PathVariable UUID id) {

        CustomerOrder order = orderService.getOrderById(id);

        Rider rider = null;

        if (order.getRiderId() != null) {
            rider = riderRepository.findById(
                    UUID.fromString(order.getRiderId())
            ).orElse(null);
        }

        return new TrackingResponse(
                order.getId(),
                order.getStatus().name(),
                order.getRiderId(),
                rider != null ? rider.getLatitude() : null,
                rider != null ? rider.getLongitude() : null,
                rider != null ? rider.getLastLocationUpdate() : null
        );
    }

    public record TrackingResponse(
            UUID orderId,
            String status,
            String riderId,
            Double riderLatitude,
            Double riderLongitude,
            java.time.Instant lastLocationUpdate
    ) {}
}

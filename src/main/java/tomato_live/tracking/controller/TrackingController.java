package tomato_live.tracking.controller;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tomato_live.tracking.service.TrackingService;

import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
public class TrackingController {

    private final TrackingService trackingService;

    public TrackingController(TrackingService trackingService) {
        this.trackingService = trackingService;
    }

    @GetMapping(
            value = "/{id}/track",
            produces = MediaType.TEXT_EVENT_STREAM_VALUE
    )
    public SseEmitter trackOrder(@PathVariable UUID id) {
        return trackingService.subscribe(id);
    }
}
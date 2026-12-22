
package tomato_live.rider.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import tomato_live.rider.entity.Rider;
import tomato_live.rider.repository.RiderRepository;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders")
public class RiderController {

    private final RiderRepository riderRepository;

    public RiderController(RiderRepository riderRepository) {
        this.riderRepository = riderRepository;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Rider createRider(@RequestBody Rider rider) {
        rider.setLastLocationUpdate(Instant.now());
        return riderRepository.save(rider);
    }

    @PostMapping("/{id}/location")
    public Rider updateLocation(
            @PathVariable UUID id,
            @RequestBody LocationRequest request) {

        Rider rider = riderRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Rider not found"));

        rider.setLatitude(request.latitude());
        rider.setLongitude(request.longitude());
        rider.setLastLocationUpdate(Instant.now());

        return riderRepository.save(rider);
    }

    public record LocationRequest(double latitude, double longitude) {}
}

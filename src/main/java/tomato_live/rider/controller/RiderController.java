
package tomato_live.rider.controller;

import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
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
    @Transactional
    public Rider updateLocation(
            @PathVariable UUID id,
            @RequestBody LocationRequest request) {

        if (request.latitude() < -90 || request.latitude() > 90) {
            throw new IllegalArgumentException("Invalid latitude");
        }

        if (request.longitude() < -180 || request.longitude() > 180) {
            throw new IllegalArgumentException("Invalid longitude");
        }

        Rider rider = riderRepository.findByIdForUpdate(id)
                .orElseThrow(() ->
                        new RuntimeException("Rider not found"));

        rider.setLatitude(request.latitude());
        rider.setLongitude(request.longitude());
        rider.setLastLocationUpdate(Instant.now());

        return riderRepository.save(rider);
    }

    public record LocationRequest(
            double latitude,
            double longitude
    ) {}
}

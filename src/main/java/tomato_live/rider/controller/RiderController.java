
package tomato_live.rider.controller;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import tomato_live.rider.entity.Rider;
import tomato_live.rider.repository.RiderRepository;
import tomato_live.tracking.service.TrackingService;
import tomato_live.user.entity.AppUser;
import tomato_live.user.entity.Role;
import tomato_live.user.repository.UserRepository;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders")
public class RiderController {

    private final RiderRepository riderRepository;
    private final TrackingService trackingService;
    private final UserRepository userRepository;

    public RiderController(
            RiderRepository riderRepository,
            TrackingService trackingService,
            UserRepository userRepository) {
        this.riderRepository = riderRepository;
        this.trackingService = trackingService;
        this.userRepository = userRepository;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Rider createRider(
            @RequestBody Rider rider,
            Authentication authentication) {

        AppUser user = getCurrentUser(authentication);

        if (user.getRole() != Role.RIDER && user.getRole() != Role.ADMIN) {
            throw new IllegalArgumentException(
                    "Only riders or admins can create rider profiles");
        }

        if (user.getRole() == Role.RIDER) {
            if (riderRepository.findByUserId(user.getId()).isPresent()) {
                throw new IllegalArgumentException(
                        "Rider profile already exists");
            }
            rider.setUserId(user.getId());
        }

        rider.setLastLocationUpdate(Instant.now());
        return riderRepository.save(rider);
    }

    @PostMapping("/{id}/location")
    @Transactional
    public Rider updateLocation(
            @PathVariable UUID id,
            @RequestBody LocationRequest request,
            Authentication authentication) {

        AppUser user = getCurrentUser(authentication);

        if (request.latitude() < -90 || request.latitude() > 90) {
            throw new IllegalArgumentException("Invalid latitude");
        }

        if (request.longitude() < -180 || request.longitude() > 180) {
            throw new IllegalArgumentException("Invalid longitude");
        }

        Rider rider = riderRepository.findByIdForUpdate(id)
                .orElseThrow(() ->
                        new IllegalArgumentException("Rider not found"));

        if (user.getRole() != Role.ADMIN
                && !rider.getUserId().equals(user.getId())) {
            throw new IllegalArgumentException(
                    "You can only update your own rider location");
        }

        rider.setLatitude(request.latitude());
        rider.setLongitude(request.longitude());
        rider.setLastLocationUpdate(Instant.now());

        Rider savedRider = riderRepository.save(rider);
        trackingService.publishRiderLocationUpdate(id);

        return savedRider;
    }

    private AppUser getCurrentUser(Authentication authentication) {
        if (authentication == null) {
            throw new IllegalArgumentException("Authentication is required");
        }

        return userRepository.findByEmail(authentication.getName())
                .orElseThrow(() ->
                        new IllegalArgumentException("User not found"));
    }

    public record LocationRequest(
            double latitude,
            double longitude
    ) {}
}

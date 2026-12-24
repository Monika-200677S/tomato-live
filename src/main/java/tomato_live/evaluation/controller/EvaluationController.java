
package tomato_live.evaluation.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import org.springframework.transaction.annotation.Transactional;

import tomato_live.auth.JwtService;
import tomato_live.rider.entity.Rider;
import tomato_live.rider.repository.RiderRepository;
import tomato_live.user.entity.AppUser;
import tomato_live.user.entity.Role;
import tomato_live.user.repository.UserRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@RestController
@RequestMapping("/api/eval")
public class EvaluationController {

    private final UserRepository userRepository;
    private final RiderRepository riderRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    @Value("${app.evaluation.enabled:false}")
    private boolean evaluationEnabled;

    public EvaluationController(
            UserRepository userRepository,
            RiderRepository riderRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService) {
        this.userRepository = userRepository;
        this.riderRepository = riderRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @PostMapping("/actors")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public ActorsResponse createActors(@RequestBody ActorsRequest request) {

        if (!evaluationEnabled) {
            throw new IllegalArgumentException(
                    "Evaluation endpoint is disabled");
        }

        if (request.riders() < 0 || request.restaurants() < 0
                || request.customers() < 0
                || request.riders() + request.restaurants()
                + request.customers() > 500) {
            throw new IllegalArgumentException("Invalid actor counts");
        }

        double latitude = request.near() == null
                ? 19.0760 : request.near().lat();

        double longitude = request.near() == null
                ? 72.8777 : request.near().lng();

        int capacity = request.rider_capacity() == null
                ? 2 : request.rider_capacity();

        if (latitude < -90 || latitude > 90
                || longitude < -180 || longitude > 180
                || capacity < 1 || capacity > 20) {
            throw new IllegalArgumentException("Invalid actor configuration");
        }

        List<RiderActor> riders = new ArrayList<>();
        List<Actor> restaurants = new ArrayList<>();
        List<Actor> customers = new ArrayList<>();

        for (int i = 0; i < request.riders(); i++) {
            AppUser user = createUser(Role.RIDER);

            Rider rider = new Rider();
            rider.setUserId(user.getId());
            rider.setCapacity(capacity);
            rider.setAvailable(true);
            rider.setLatitude(latitude + randomOffset());
            rider.setLongitude(longitude + randomOffset());
            rider.setLastLocationUpdate(java.time.Instant.now());

            rider = riderRepository.save(rider);

            String token = jwtService.generateToken(
                    user.getId(), user.getEmail(), user.getRole().name());

            riders.add(new RiderActor(
                    rider.getId().toString(),
                    token,
                    capacity
            ));
        }

        for (int i = 0; i < request.restaurants(); i++) {
            AppUser user = createUser(Role.RESTAURANT);
            restaurants.add(new Actor(
                    user.getId().toString(),
                    jwtService.generateToken(
                            user.getId(), user.getEmail(), user.getRole().name())
            ));
        }

        for (int i = 0; i < request.customers(); i++) {
            AppUser user = createUser(Role.CUSTOMER);
            customers.add(new Actor(
                    user.getId().toString(),
                    jwtService.generateToken(
                            user.getId(), user.getEmail(), user.getRole().name())
            ));
        }

        return new ActorsResponse(riders, restaurants, customers);
    }

    private AppUser createUser(Role role) {
        AppUser user = new AppUser();
        user.setEmail("eval-" + UUID.randomUUID() + "@tomatolive.test");
        user.setPassword(passwordEncoder.encode(UUID.randomUUID().toString()));
        user.setRole(role);
        return userRepository.save(user);
    }

    private double randomOffset() {
        return ThreadLocalRandom.current().nextDouble(-0.01, 0.01);
    }

    public record ActorsRequest(
            int riders,
            int restaurants,
            int customers,
            Near near,
            Integer rider_capacity
    ) {}

    public record Near(double lat, double lng) {}

    public record RiderActor(String id, String token, int capacity) {}

    public record Actor(String id, String token) {}

    public record ActorsResponse(
            List<RiderActor> riders,
            List<Actor> restaurants,
            List<Actor> customers
    ) {}
}

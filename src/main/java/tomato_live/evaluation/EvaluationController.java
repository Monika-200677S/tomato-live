package tomato_live.evaluation;

import io.swagger.v3.oas.annotations.Operation;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import tomato_live.auth.JwtService;
import tomato_live.common.ApiException;
import tomato_live.common.Geo;
import tomato_live.rider.LocationStore;
import tomato_live.rider.Rider;
import tomato_live.rider.RiderRepository;
import tomato_live.user.AppUser;
import tomato_live.user.Role;
import tomato_live.user.UserRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Test hook for the automated evaluation; disabled unless EVALUATION_ENABLED=true. */
@RestController
@RequestMapping("/api/eval")
public class EvaluationController {

    private final UserRepository users;
    private final RiderRepository riders;
    private final LocationStore locations;
    private final JwtService jwt;
    private final boolean enabled;
    /** One hash shared by all generated actors; they sign in by token, and BCrypt is slow. */
    private final String unusablePassword;

    public EvaluationController(UserRepository users, RiderRepository riders, LocationStore locations,
                                PasswordEncoder encoder, JwtService jwt,
                                @Value("${app.evaluation.enabled:false}") boolean enabled) {
        this.users = users;
        this.riders = riders;
        this.locations = locations;
        this.jwt = jwt;
        this.enabled = enabled;
        this.unusablePassword = encoder.encode(UUID.randomUUID().toString());
    }

    public record Near(double lat, double lng) {}

    public record ActorsRequest(Integer riders, Integer restaurants, Integer customers,
                                Near near, Integer rider_capacity) {}

    public record RiderActor(UUID id, String token, int capacity) {}

    public record Actor(UUID id, String token) {}

    public record ActorsResponse(List<RiderActor> riders, List<Actor> restaurants, List<Actor> customers) {}

    @Operation(summary = "Create test actors (only when EVALUATION_ENABLED=true)")
    @PostMapping("/actors")
    @Transactional
    public ActorsResponse create(@RequestBody ActorsRequest request) {
        if (!enabled) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Route not found");
        }
        int riderCount = count(request.riders());
        int restaurantCount = count(request.restaurants());
        int customerCount = count(request.customers());
        int capacity = request.rider_capacity() == null ? 2 : request.rider_capacity();
        if (capacity < 1 || capacity > 20) {
            throw ApiException.badRequest("rider_capacity must be between 1 and 20");
        }
        Geo.Point near = request.near() == null
                ? new Geo.Point(19.0760, 72.8777)
                : new Geo.Point(request.near().lat(), request.near().lng());

        List<RiderActor> riderActors = new ArrayList<>();
        for (int i = 0; i < riderCount; i++) {
            AppUser user = users.save(newUser(Role.RIDER));
            Rider rider = riders.save(new Rider(user.getId(), capacity));
            locations.update(rider.getId(), jitter(near));
            riderActors.add(new RiderActor(rider.getId(), jwt.generateToken(user), capacity));
        }
        List<Actor> restaurants = new ArrayList<>();
        for (int i = 0; i < restaurantCount; i++) {
            AppUser user = newUser(Role.RESTAURANT);
            Geo.Point at = jitter(near);
            user.setLocation(at.lat(), at.lng());
            users.save(user);
            restaurants.add(new Actor(user.getId(), jwt.generateToken(user)));
        }
        List<Actor> customers = new ArrayList<>();
        for (int i = 0; i < customerCount; i++) {
            AppUser user = users.save(newUser(Role.CUSTOMER));
            customers.add(new Actor(user.getId(), jwt.generateToken(user)));
        }
        return new ActorsResponse(riderActors, restaurants, customers);
    }

    private static int count(Integer value) {
        int n = value == null ? 0 : value;
        if (n < 0 || n > 1000) {
            throw ApiException.badRequest("Actor counts must be between 0 and 1000");
        }
        return n;
    }

    private AppUser newUser(Role role) {
        return new AppUser("eval-" + UUID.randomUUID() + "@tomatolive.test", unusablePassword, role);
    }

    private static Geo.Point jitter(Geo.Point p) {
        var random = ThreadLocalRandom.current();
        return new Geo.Point(p.lat() + random.nextDouble(-0.01, 0.01),
                p.lng() + random.nextDouble(-0.01, 0.01));
    }
}

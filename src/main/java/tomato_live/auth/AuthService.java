package tomato_live.auth;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tomato_live.common.ApiException;
import tomato_live.common.Geo;
import tomato_live.rider.Rider;
import tomato_live.rider.RiderRepository;
import tomato_live.user.AppUser;
import tomato_live.user.Role;
import tomato_live.user.UserRepository;

import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {

    private final UserRepository users;
    private final RiderRepository riders;
    private final PasswordEncoder encoder;
    private final JwtService jwt;

    public AuthService(UserRepository users, RiderRepository riders,
                       PasswordEncoder encoder, JwtService jwt) {
        this.users = users;
        this.riders = riders;
        this.encoder = encoder;
        this.jwt = jwt;
    }

    public record AuthResult(String token, String tokenType, UUID userId, String role, UUID riderId) {}

    @Transactional
    public AuthResult register(String email, String password, Role role, Geo.Point location) {
        Role wanted = role == null ? Role.CUSTOMER : role;
        if (wanted == Role.ADMIN) {
            throw ApiException.forbidden("Admin accounts cannot be self-registered");
        }
        if (wanted == Role.RESTAURANT && location == null) {
            throw ApiException.badRequest("Restaurants must send lat and lng");
        }
        String normalized = email.toLowerCase(Locale.ROOT);
        if (users.existsByEmail(normalized)) {
            throw ApiException.conflict("EMAIL_TAKEN", "Email already registered");
        }
        AppUser user = new AppUser(normalized, encoder.encode(password), wanted);
        if (wanted == Role.RESTAURANT) {
            user.setLocation(location.lat(), location.lng());
        }
        users.save(user);
        UUID riderId = wanted == Role.RIDER ? riders.save(new Rider(user.getId(), 2)).getId() : null;
        return result(user, riderId);
    }

    @Transactional(readOnly = true)
    public AuthResult login(String email, String password) {
        AppUser user = users.findByEmail(email.toLowerCase(Locale.ROOT))
                .filter(u -> encoder.matches(password, u.getPassword()))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED,
                        "INVALID_CREDENTIALS", "Invalid email or password"));
        UUID riderId = riders.findByUserId(user.getId()).map(Rider::getId).orElse(null);
        return result(user, riderId);
    }

    private AuthResult result(AppUser user, UUID riderId) {
        return new AuthResult(jwt.generateToken(user), "Bearer", user.getId(),
                user.getRole().name(), riderId);
    }
}

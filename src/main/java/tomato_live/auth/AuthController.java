package tomato_live.auth;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import tomato_live.common.ApiException;
import tomato_live.common.Geo;
import tomato_live.user.Role;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    public record RegisterRequest(@NotBlank @Email String email,
                                  @NotBlank @Size(min = 8, max = 72) String password,
                                  Role role, Double lat, Double lng) {}

    public record LoginRequest(@NotBlank @Email String email, @NotBlank String password) {}

    @Operation(summary = "Register a customer, restaurant (needs lat/lng) or rider")
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthService.AuthResult register(@Valid @RequestBody RegisterRequest request) {
        if ((request.lat() == null) != (request.lng() == null)) {
            throw ApiException.badRequest("Both lat and lng are required");
        }
        Geo.Point location = request.lat() == null ? null : new Geo.Point(request.lat(), request.lng());
        return auth.register(request.email(), request.password(), request.role(), location);
    }

    @Operation(summary = "Log in and get a JWT")
    @PostMapping("/login")
    public AuthService.AuthResult login(@Valid @RequestBody LoginRequest request) {
        return auth.login(request.email(), request.password());
    }
}

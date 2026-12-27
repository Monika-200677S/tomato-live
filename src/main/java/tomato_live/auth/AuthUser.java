package tomato_live.auth;

import tomato_live.user.Role;

import java.util.UUID;

/** The authenticated caller, taken straight from the verified JWT. */
public record AuthUser(UUID id, Role role) {

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }
}

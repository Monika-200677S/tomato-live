package tomato_live.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import tomato_live.rider.Rider;
import tomato_live.rider.RiderRepository;
import tomato_live.user.AppUser;
import tomato_live.user.Role;
import tomato_live.user.UserRepository;

/** Creates one test login per role when DEMO_PASSWORD is set. */
@Component
public class DemoSeeder implements ApplicationRunner {

    private final UserRepository users;
    private final RiderRepository riders;
    private final PasswordEncoder encoder;
    private final String password;

    public DemoSeeder(UserRepository users, RiderRepository riders, PasswordEncoder encoder,
                      @Value("${app.demo.password:}") String password) {
        this.users = users;
        this.riders = riders;
        this.encoder = encoder;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (password.isBlank()) {
            return;
        }
        for (Role role : Role.values()) {
            String email = role.name().toLowerCase() + "@demo.tomatolive.test";
            if (users.existsByEmail(email)) {
                continue;
            }
            AppUser user = new AppUser(email, encoder.encode(password), role);
            if (role == Role.RESTAURANT) {
                user.setLocation(19.0760, 72.8777);
            }
            users.save(user);
            if (role == Role.RIDER) {
                riders.save(new Rider(user.getId(), 2));
            }
        }
    }
}

package tomato_live.config;

import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class HomeController {

    private final JdbcTemplate jdbc;
    private final RedisConnectionFactory redis;

    public HomeController(JdbcTemplate jdbc, RedisConnectionFactory redis) {
        this.jdbc = jdbc;
        this.redis = redis;
    }

    /** Cheap liveness check; touches no data store. */
    @GetMapping({"/", "/health"})
    public Map<String, String> health() {
        return Map.of("service", "tomato-live", "status", "ok", "docs", "/docs");
    }

    /** Fails (503 or 500) unless both PostgreSQL and Redis answer. */
    @GetMapping("/health/ready")
    public Map<String, String> ready() {
        jdbc.queryForObject("SELECT 1", Integer.class);
        try (var connection = redis.getConnection()) {
            connection.ping();
        }
        return Map.of("postgres", "ok", "redis", "ok");
    }

    @GetMapping("/api/dispatch/health")
    public String dispatch() {
        return "Dispatch service is running";
    }
}

package tomato_live.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tomato_live.common.ApiError;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Duration;
import java.util.Objects;

/** Fixed one minute windows in Redis, so the limit holds across instances. */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final int auth;
    private final int orders;
    private final int location;
    private final int support;

    public RateLimitFilter(StringRedisTemplate redis, ObjectMapper mapper,
                           @Value("${app.rate.auth-per-minute}") int auth,
                           @Value("${app.rate.orders-per-minute}") int orders,
                           @Value("${app.rate.location-per-minute}") int location,
                           @Value("${app.rate.support-per-minute}") int support) {
        this.redis = redis;
        this.mapper = mapper;
        this.auth = auth;
        this.orders = orders;
        this.location = location;
        this.support = support;
    }

    private int limitFor(HttpServletRequest request) {
        if (!request.getMethod().equals("POST")) {
            return 0;
        }
        String path = request.getRequestURI();
        if (path.startsWith("/api/auth/")) {
            return auth;
        }
        if (path.equals("/api/orders")) {
            return orders;
        }
        if (path.startsWith("/api/riders/") && path.endsWith("/location")) {
            return location;
        }
        return path.equals("/api/support/ask") ? support : 0;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        int limit = limitFor(request);
        if (limit > 0 && exceeded(request, limit)) {
            response.setStatus(429);
            response.setContentType("application/json");
            response.setHeader("Retry-After", "60");
            response.getWriter().write(mapper.writeValueAsString(ApiError.of(
                    429, "RATE_LIMITED", "Too many requests", request.getRequestURI())));
            return;
        }
        chain.doFilter(request, response);
    }

    private boolean exceeded(HttpServletRequest request, int limit) {
        // Signed-in callers are limited per token, anonymous ones per address.
        String header = request.getHeader("Authorization");
        String caller = header != null && !request.getRequestURI().startsWith("/api/auth/")
                ? "t" + Objects.hash(header) : "ip" + request.getRemoteAddr();
        String key = "rate:" + request.getRequestURI() + ":" + caller
                + ":" + System.currentTimeMillis() / 60_000;
        try {
            Long count = redis.opsForValue().increment(key);
            if (count != null && count == 1) {
                redis.expire(key, Duration.ofMinutes(2));
            }
            return count != null && count > limit;
        } catch (DataAccessException e) {
            return false; // a Redis outage must not take the API down
        }
    }
}

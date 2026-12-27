package tomato_live.rider;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;

/** rider -> orders being carried, so a location ping can be fanned out without a DB query. */
@Component
public class ActiveOrderIndex {

    private final StringRedisTemplate redis;

    public ActiveOrderIndex(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public void add(UUID riderId, UUID orderId) {
        redis.opsForSet().add(key(riderId), orderId.toString());
    }

    public void remove(UUID riderId, UUID orderId) {
        redis.opsForSet().remove(key(riderId), orderId.toString());
    }

    public Set<String> ordersOf(UUID riderId) {
        Set<String> orders = redis.opsForSet().members(key(riderId));
        return orders == null ? Set.of() : orders;
    }

    private String key(UUID riderId) {
        return "rider:" + riderId + ":orders";
    }
}

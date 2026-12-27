package tomato_live.rider;

import org.springframework.stereotype.Component;
import tomato_live.auth.AuthUser;
import tomato_live.common.ApiException;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class RiderAccess {

    private final RiderRepository riders;
    /** A rider's owner never changes, so pings do not need a database read. */
    private final Map<UUID, UUID> owners = new ConcurrentHashMap<>();

    public RiderAccess(RiderRepository riders) {
        this.riders = riders;
    }

    public void check(UUID riderId, AuthUser me) {
        UUID owner = owners.get(riderId);
        if (owner == null) {
            // Query outside the map: a database call inside computeIfAbsent pins the carrier thread.
            owner = riders.findById(riderId).map(Rider::getUserId)
                    .orElseThrow(() -> ApiException.notFound("Rider"));
            owners.put(riderId, owner);
        }
        if (!me.isAdmin() && !owner.equals(me.id())) {
            throw ApiException.forbidden("This is not your rider profile");
        }
    }
}

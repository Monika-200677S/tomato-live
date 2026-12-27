package tomato_live.rider;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tomato_live.common.Geo;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Live rider positions: GEOADD into one geo set plus a "last seen" sorted set.
 * A ping costs two O(log N) Redis writes and no database write.
 */
@Component
public class LocationStore {

    private static final String GEO = "riders:geo";
    private static final String SEEN = "riders:seen";
    private static final String MOVED = "riders:moved";
    private static final double MOVED_KM = 0.025;

    private final StringRedisTemplate redis;
    private final long offlineAfterMillis;

    public LocationStore(StringRedisTemplate redis,
                         @Value("${app.rider.offline-after-seconds}") long offlineAfterSeconds) {
        this.redis = redis;
        this.offlineAfterMillis = offlineAfterSeconds * 1000;
    }

    public void update(UUID riderId, Geo.Point at) {
        List<Point> before = redis.opsForGeo().position(GEO, riderId.toString());
        if (before == null || before.isEmpty() || before.get(0) == null
                || Geo.km(new Geo.Point(before.get(0).getY(), before.get(0).getX()), at) > MOVED_KM) {
            redis.opsForHash().put(MOVED, riderId.toString(), String.valueOf(System.currentTimeMillis()));
        }
        redis.opsForGeo().add(GEO, new Point(at.lng(), at.lat()), riderId.toString());
        redis.opsForZSet().add(SEEN, riderId.toString(), System.currentTimeMillis());
    }

    public boolean isOnline(UUID riderId) {
        Double seen = redis.opsForZSet().score(SEEN, riderId.toString());
        return seen != null && seen >= System.currentTimeMillis() - offlineAfterMillis;
    }

    public Optional<Geo.Point> position(UUID riderId) {
        if (!isOnline(riderId)) {
            return Optional.empty();
        }
        List<Point> points = redis.opsForGeo().position(GEO, riderId.toString());
        if (points == null || points.isEmpty() || points.get(0) == null) {
            return Optional.empty();
        }
        return Optional.of(new Geo.Point(points.get(0).getY(), points.get(0).getX()));
    }

    /** Time of the last ping, also for riders who are now offline. */
    public Optional<Instant> lastSeen(UUID riderId) {
        Double seen = redis.opsForZSet().score(SEEN, riderId.toString());
        return Optional.ofNullable(seen).map(s -> Instant.ofEpochMilli(s.longValue()));
    }

    /** Time the rider last moved more than 25 metres. */
    public Optional<Instant> lastMoved(UUID riderId) {
        Object at = redis.opsForHash().get(MOVED, riderId.toString());
        return Optional.ofNullable(at).map(s -> Instant.ofEpochMilli(Long.parseLong(s.toString())));
    }

    public long onlineCount() {
        Long n = redis.opsForZSet()
                .count(SEEN, System.currentTimeMillis() - offlineAfterMillis, Double.MAX_VALUE);
        return n == null ? 0 : n;
    }

    public record Nearby(UUID riderId, double km) {}

    /** Online riders inside the radius, nearest first. */
    public List<Nearby> nearest(Geo.Point from, double radiusKm, int limit) {
        var results = redis.opsForGeo().search(
                GEO,
                GeoReference.fromCoordinate(from.lng(), from.lat()),
                new Distance(radiusKm, Metrics.KILOMETERS),
                RedisGeoCommands.GeoSearchCommandArgs.newGeoSearchArgs()
                        .includeDistance().sortAscending().limit(limit));
        if (results == null) {
            return List.of();
        }
        // One read for everyone online, instead of one round trip per candidate.
        Set<String> online = redis.opsForZSet()
                .rangeByScore(SEEN, System.currentTimeMillis() - offlineAfterMillis, Double.MAX_VALUE);
        if (online == null) {
            return List.of();
        }
        return results.getContent().stream()
                .filter(r -> online.contains(r.getContent().getName()))
                .map(r -> new Nearby(UUID.fromString(r.getContent().getName()),
                        r.getDistance().getValue()))
                .toList();
    }

    @Scheduled(fixedDelay = 10_000)
    public void removeSilentRiders() {
        Set<String> silent = redis.opsForZSet()
                .rangeByScore(SEEN, 0, System.currentTimeMillis() - offlineAfterMillis - 1);
        if (silent == null || silent.isEmpty()) {
            return;
        }
        // Positions are dropped; the last-seen time stays for support and operations.
        redis.opsForGeo().remove(GEO, silent.toArray(new String[0]));
    }
}

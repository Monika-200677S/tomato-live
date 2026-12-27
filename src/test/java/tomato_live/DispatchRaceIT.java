
package tomato_live;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tomato_live.dispatch.DispatchWorker;
import tomato_live.rider.LocationStore;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

class DispatchRaceIT extends IntegrationSupport {

    @MockitoSpyBean
    DispatchWorker worker;

    @MockitoSpyBean
    LocationStore locations;

    @Test
    void twoRidersRacingForOneOrder() throws Exception {
        var actors = actors(2);
        String order = readyOrder(actors);

        var a = actor(actors, "riders", 0);
        var b = actor(actors, "riders", 1);

        Map<?, ?> first = null;
        Object stale = null;

        for (int i = 0; i < 100; i++) {
            List<?> offersA = offers(a);
            List<?> offersB = offers(b);

            if (!offersA.isEmpty()) {
                first = a;
                stale = ((Map<?, ?>) offersA.get(0)).get("offer_id");
                break;
            }

            if (!offersB.isEmpty()) {
                first = b;
                stale = ((Map<?, ?>) offersB.get(0)).get("offer_id");
                break;
            }

            Thread.sleep(100);
        }

        assertNotNull(first, "No initial rider offer was created");

        Map<?, ?> firstRider = first;
        Map<?, ?> secondRider = firstRider == a ? b : a;
        Object staleOffer = stale;

        Object live = awaitOffer(secondRider);

        var replies = together(List.of(
                () -> accept(firstRider, staleOffer),
                () -> accept(secondRider, live)
        ));

        assertEquals(409, replies.get(0).status());
        assertEquals(200, replies.get(1).status());

        assertEquals(
                secondRider.get("id"),
                get("/api/orders/" + order,
                        token(actor(actors, "customers", 0)))
                        .body().get("riderId")
        );
    }

    @Test
    void manyWorkersOneOrderOneOffer() throws Exception {
        var actors = actors(5);
        UUID order = UUID.fromString(readyOrder(actors));

        var pool = Executors.newFixedThreadPool(10);

        try {
            List<Callable<Object>> workers = Collections.nCopies(
                    10,
                    Executors.callable(() -> worker.dispatch(order))
            );

            for (var future : pool.invokeAll(workers)) {
                future.get();
            }
        } finally {
            pool.shutdownNow();
        }

        assertEquals(
                1,
                count(
                        "SELECT count(*) FROM rider_offers WHERE order_id = ? AND status = 'PENDING'",
                        order
                )
        );
    }

    @Test
    void simultaneousOffersNeverExceedCapacity() throws Exception {
        var actors = actors(1);
        var rider = actor(actors, "riders", 0);

        for (int i = 0; i < 6; i++) {
            readyOrder(actors);
        }

        awaitOffer(rider);
        Thread.sleep(1000);

        List<Callable<Reply>> accepts = new ArrayList<>();

        for (Object offer : offers(rider)) {
            Object id = ((Map<?, ?>) offer).get("offer_id");

            accepts.add(() -> accept(rider, id));
            accepts.add(() -> accept(rider, id));
        }

        assertTrue(accepts.size() <= 4, "offered more than capacity");

        together(accepts).forEach(r -> assertTrue(r.status() < 500));

        assertTrue(
                count(
                        "SELECT active_orders FROM riders WHERE id = ?",
                        UUID.fromString((String) rider.get("id"))
                ) <= 2
        );
    }

    @Test
    void acceptAfterTimeoutIsRefused() throws Exception {
        var actors = actors(1);

        readyOrder(actors);

        var rider = actor(actors, "riders", 0);
        Object offerId = awaitOffer(rider);

        Map<?, ?> offer = offers(rider).stream()
                .map(item -> (Map<?, ?>) item)
                .filter(item -> offerId.equals(item.get("offer_id")))
                .findFirst()
                .orElseThrow(() ->
                        new AssertionError("Offer not found"));

        Instant expiresAt = Instant.parse(
                offer.get("expires_at").toString()
        );

        long waitMillis = Math.max(
                0,
                Duration.between(Instant.now(), expiresAt).toMillis()
        ) + 500;

        Thread.sleep(waitMillis);

        assertEquals(
                409,
                accept(rider, offerId).status(),
                "An expired offer must not be accepted"
        );
    }

    @Test
    void duplicateReadyEventsQueueOnce() throws Exception {
        var actors = actors(2);

        String order = createOrder(
                actors,
                UUID.randomUUID().toString()
        );

        pay(order, UUID.randomUUID().toString(), "whsec_test");

        var restaurant = actor(actors, "restaurants", 0);

        var replies = together(
                Collections.nCopies(
                        6,
                        () -> status(restaurant, order, "READY")
                )
        );

        assertEquals(
                1,
                replies.stream().filter(r -> r.status() == 200).count()
        );

        assertEquals(
                5,
                replies.stream().filter(r -> r.status() == 409).count()
        );

        assertEquals(
                1,
                count(
                        "SELECT count(*) FROM dispatch_jobs WHERE order_id = ?",
                        UUID.fromString(order)
                )
        );
    }

    @Test
    void duplicateCreationAndPaymentApplyOnce() throws Exception {
        var actors = actors(0);

        String key = UUID.randomUUID().toString();

        Callable<Reply> create = () -> call(
                "POST",
                "/api/orders",
                token(actor(actors, "customers", 0)),
                Map.of(
                        "restaurant_id",
                        actor(actors, "restaurants", 0).get("id"),
                        "total", 100
                ),
                Map.of("Idempotency-Key", key)
        );

        Set<Object> ids = new HashSet<>();

        together(Collections.nCopies(8, create))
                .forEach(r -> ids.add(r.body().get("id")));

        assertEquals(1, ids.size());

        String order = (String) ids.iterator().next();

        var restaurant = actor(actors, "restaurants", 0);

        assertEquals(409, status(restaurant, order, "READY").status());
        assertEquals(409, status(restaurant, order, "ACCEPTED").status());

        assertEquals(
                401,
                pay(order, "evt-" + order, "wrong").status()
        );

        var replies = together(
                Collections.nCopies(
                        8,
                        () -> pay(order, "evt-" + order, "whsec_test")
                )
        );

        assertEquals(
                1,
                replies.stream()
                        .filter(r -> "processed".equals(r.body().get("status")))
                        .count()
        );

        assertEquals(
                7,
                replies.stream()
                        .filter(r -> "duplicate".equals(r.body().get("status")))
                        .count()
        );
    }

    @Test
    void redisFailureDuringDispatchKeepsTheJobAndRecovers() throws Exception {
        doNothing().when(worker).drainQueue();

        var actors = actors(1);

        doThrow(new RedisConnectionFailureException("down"))
                .when(locations)
                .nearest(any(), anyDouble(), anyInt());

        UUID order = UUID.fromString(readyOrder(actors));

        assertThrows(
                RedisConnectionFailureException.class,
                () -> worker.dispatch(order)
        );

        assertEquals(
                0,
                count(
                        "SELECT count(*) FROM rider_offers WHERE order_id = ?",
                        order
                )
        );

        assertEquals(
                1,
                count(
                        "SELECT count(*) FROM dispatch_jobs WHERE order_id = ?",
                        order
                )
        );

        reset(locations);

        worker.dispatch(order);

        awaitOffer(actor(actors, "riders", 0));
    }

    @Test
    void nearestOnlineRiderWinsAndSilentRidersAreSkipped() throws Exception {
        var actors = actors(2);

        var silent = actor(actors, "riders", 0);
        var online = actor(actors, "riders", 1);

        redis.opsForZSet().add(
                "riders:seen",
                (String) silent.get("id"),
                System.currentTimeMillis() - 61_000
        );

        readyOrder(actors);

        awaitOffer(online);

        assertTrue(offers(silent).isEmpty());
    }
}

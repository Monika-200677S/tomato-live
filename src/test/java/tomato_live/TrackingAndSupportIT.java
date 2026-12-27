package tomato_live;

import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class TrackingAndSupportIT extends IntegrationSupport {

    @Test
    void streamDeliversMovementOnlyToTheOwner() throws Exception {
        var actors = actors(1);
        var rider = actor(actors, "riders", 0);
        var customer = actor(actors, "customers", 0);
        String order = readyOrder(actors);
        assertEquals(200, accept(rider, awaitOffer(rider)).status());
        assertEquals(404, get("/api/orders/" + order + "/track", token(actor(actors, "customers", 1))).status());

        var stream = http.send(request("/api/orders/" + order + "/track", token(customer)).build(),
                HttpResponse.BodyHandlers.ofLines());
        assertEquals(200, stream.statusCode());
        var moved = CompletableFuture.supplyAsync(() -> stream.body()
                .filter(line -> line.matches("data:.*\"riderLatitude\":11\\.(5000|4999).*"))
                .findFirst());
        Thread.sleep(500);
        post("/api/riders/" + rider.get("id") + "/location", token(rider), Map.of("lat", 11.5, "lng", 77.5));
        assertTrue(moved.get(10, TimeUnit.SECONDS).isPresent());
        stream.body().close();
    }

    @Test
    void assistantCallsToolsThenFallsBackWhenTheModelIsDown() throws Exception {
        var actors = actors(0);
        var customer = actor(actors, "customers", 0);
        String order = createOrder(actors, java.util.UUID.randomUUID().toString());
        Map<String, Object> question = Map.of("order_id", order, "question", "Why is my order late?");

        LLM_DOWN.set(false);
        Reply model = post("/api/support/ask", token(customer), question);
        assertEquals("LLM", model.body().get("source"));
        assertTrue(((List<?>) model.body().get("tool_calls")).stream()
                .anyMatch(c -> "get_order_event_history".equals(((Map<?, ?>) c).get("name"))));

        LLM_DOWN.set(true);
        Reply fallback = post("/api/support/ask", token(customer), question);
        assertEquals("FALLBACK", fallback.body().get("source"));
        assertEquals("llm_unavailable", fallback.body().get("fallback_reason"));
        assertEquals("PLACED", fallback.body().get("status"));

        assertEquals(404, post("/api/support/ask", token(actor(actors, "customers", 1)), question).status());

        String admin = (String) post("/api/auth/login", null, Map.of(
                "email", "admin@demo.tomatolive.test", "password", "TestDemo@12345")).body().get("token");
        assertEquals(200, get("/api/ops/delays", admin).status());
        assertEquals(403, get("/api/ops/delays", token(customer)).status());
        LLM_DOWN.set(false);
    }
}

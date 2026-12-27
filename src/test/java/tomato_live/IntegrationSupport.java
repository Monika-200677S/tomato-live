package tomato_live;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tomato_live.payment.SignatureVerifier;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Real application, real PostgreSQL and Redis (docker compose up -d).
 * Only the external LLM vendor is replaced, by a local HTTP server.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.jwt.secret=test-secret-test-secret-test-secret-123",
        "app.webhook.secret=whsec_test",
        "app.evaluation.enabled=true",
        "app.demo.password=TestDemo@12345",
        "app.dispatch.offer-ttl-seconds=4",
        "app.rate.support-per-minute=1000"
})
@DirtiesContext
abstract class IntegrationSupport {

    static final AtomicBoolean LLM_DOWN = new AtomicBoolean();
    static final HttpServer LLM = startLlm();

    static HttpServer startLlm() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                String request = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                String message = request.contains("\"role\":\"tool\"")
                        ? "{\"role\":\"assistant\",\"content\":\"I checked your order details.\"}"
                        : "{\"role\":\"assistant\",\"tool_calls\":[{\"id\":\"c1\",\"type\":\"function\","
                        + "\"function\":{\"name\":\"get_order_event_history\",\"arguments\":\"{}\"}}]}";
                byte[] reply = ("{\"choices\":[{\"message\":" + message + "}]}").getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(LLM_DOWN.get() ? 500 : 200, reply.length);
                exchange.getResponseBody().write(reply);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void llm(DynamicPropertyRegistry registry) {
        registry.add("app.llm.url", () -> "http://127.0.0.1:" + LLM.getAddress().getPort() + "/");
        registry.add("app.llm.key", () -> "test");
        registry.add("app.llm.model", () -> "test");
    }

    @Value("${local.server.port}")
    int port;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    StringRedisTemplate redis;

    final HttpClient http = HttpClient.newHttpClient();
    final ObjectMapper json = new ObjectMapper();

    record Reply(int status, Map<?, ?> body) {}

    /** Database invariants that must hold after every test. */
    @AfterEach
    void invariants() {
        assertEquals(0, count("SELECT count(*) FROM (SELECT order_id FROM rider_offers "
                + "WHERE status IN ('PENDING','ACCEPTED') GROUP BY order_id HAVING count(*) > 1) x"));
        assertEquals(0, count("SELECT count(*) FROM riders WHERE active_orders > capacity"));
        assertEquals(0, count("SELECT count(*) FROM riders r WHERE r.active_orders <> (SELECT count(*) "
                + "FROM customer_orders o WHERE o.rider_id = r.id AND o.status IN ('READY','PICKED_UP'))"));
    }

    int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    HttpRequest.Builder request(String path, String token) {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json");
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return builder;
    }

    Reply call(String method, String path, String token, Object body, Map<String, String> headers)
            throws Exception {
        var request = request(path, token);
        headers.forEach(request::header);
        String text = body == null ? "" : body instanceof String s ? s : json.writeValueAsString(body);
        request.method(method, HttpRequest.BodyPublishers.ofString(text));
        var response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        Map<?, ?> parsed = response.body().startsWith("{")
                ? json.readValue(response.body(), Map.class) : Map.of();
        return new Reply(response.statusCode(), parsed);
    }

    Reply post(String path, String token, Object body) throws Exception {
        return call("POST", path, token, body, Map.of());
    }

    Reply get(String path, String token) throws Exception {
        return call("GET", path, token, null, Map.of());
    }

    static List<Reply> together(List<Callable<Reply>> calls) throws Exception {
        var pool = Executors.newFixedThreadPool(calls.size());
        try {
            List<Reply> replies = new ArrayList<>();
            for (var future : pool.invokeAll(calls)) {
                replies.add(future.get());
            }
            return replies;
        } finally {
            pool.shutdown();
        }
    }

    /** A fresh city far from other tests, with one restaurant and two customers. */
    Map<?, ?> actors(int riders) throws Exception {
        Reply reply = post("/api/eval/actors", null, Map.of(
                "riders", riders, "restaurants", 1, "customers", 2,
                "near", Map.of("lat", 8 + Math.random() * 20, "lng", 70 + Math.random() * 15),
                "rider_capacity", 2));
        assertEquals(200, reply.status());
        return reply.body();
    }

    static Map<?, ?> actor(Map<?, ?> actors, String kind, int index) {
        return (Map<?, ?>) ((List<?>) actors.get(kind)).get(index);
    }

    static String token(Map<?, ?> actor) {
        return (String) actor.get("token");
    }

    String createOrder(Map<?, ?> actors, String key) throws Exception {
        Reply created = call("POST", "/api/orders", token(actor(actors, "customers", 0)),
                Map.of("restaurant_id", actor(actors, "restaurants", 0).get("id"), "total", 100),
                Map.of("Idempotency-Key", key));
        assertEquals(201, created.status());
        return (String) created.body().get("id");
    }

    Reply pay(String orderId, String eventId, String secret) throws Exception {
        String body = json.writeValueAsString(Map.of("id", eventId, "type", "payment.succeeded",
                "data", Map.of("order_id", orderId, "amount", 100)));
        String time = String.valueOf(Instant.now().getEpochSecond());
        String signature = "t=" + time + ",v1="
                + SignatureVerifier.sign(secret, time, body.getBytes(StandardCharsets.UTF_8));
        return call("POST", "/api/payments/webhook", null, body, Map.of("X-Signature", signature));
    }

    Reply status(Map<?, ?> actor, String orderId, String status) throws Exception {
        return post("/api/orders/" + orderId + "/status", token(actor), Map.of("status", status));
    }

    String readyOrder(Map<?, ?> actors) throws Exception {
        String id = createOrder(actors, UUID.randomUUID().toString());
        assertEquals(200, pay(id, UUID.randomUUID().toString(), "whsec_test").status());
        assertEquals(200, status(actor(actors, "restaurants", 0), id, "READY").status());
        return id;
    }

    List<?> offers(Map<?, ?> rider) throws Exception {
        return (List<?>) get("/api/riders/" + rider.get("id") + "/offers", token(rider)).body().get("offers");
    }

    /** Polls until the rider has at least one live offer. */
    Object awaitOffer(Map<?, ?> rider) throws Exception {
        for (int i = 0; i < 100; i++) {
            List<?> offers = offers(rider);
            if (!offers.isEmpty()) {
                return ((Map<?, ?>) offers.get(0)).get("offer_id");
            }
            Thread.sleep(100);
        }
        throw new AssertionError("no offer within 10 seconds");
    }

    Reply accept(Map<?, ?> rider, Object offerId) throws Exception {
        return post("/api/riders/" + rider.get("id") + "/offers/" + offerId + "/accept", token(rider), null);
    }
}

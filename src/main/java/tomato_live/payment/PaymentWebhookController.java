package tomato_live.payment;

import io.swagger.v3.oas.annotations.Operation;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import tomato_live.common.ApiException;
import tomato_live.common.Bodies;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/payments")
public class PaymentWebhookController {

    private final PaymentService payments;
    private final ObjectMapper mapper;
    private final String secret;

    public PaymentWebhookController(PaymentService payments, ObjectMapper mapper,
                                    @Value("${app.webhook.secret:}") String secret) {
        this.payments = payments;
        this.mapper = mapper;
        this.secret = secret;
    }

    @Operation(summary = "Signed payment webhook", description =
            "Header X-Signature: t=<unix>,v1=<hex HMAC-SHA256(secret, t.rawBody)>")
    @PostMapping("/webhook")
    public Map<String, String> webhook(
            @RequestHeader(value = "X-Signature", required = false) String signature,
            @RequestBody byte[] rawBody) {

        // Verify the exact bytes received before parsing anything.
        if (!SignatureVerifier.isValid(secret, signature, rawBody, Instant.now().getEpochSecond())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE",
                    "Webhook signature is missing, invalid or expired");
        }
        Map<?, ?> event;
        try {
            event = mapper.readValue(rawBody, Map.class);
        } catch (Exception e) {
            throw ApiException.badRequest("Body is not valid JSON");
        }
        String eventId = Bodies.text(event, "id");
        String type = Bodies.text(event, "type");
        if (eventId == null || type == null) {
            throw ApiException.badRequest("id and type are required");
        }
        if (!type.equals("payment.succeeded")) {
            return Map.of("status", "ignored");
        }
        if (!(Bodies.first(event, "data") instanceof Map<?, ?> data)) {
            throw ApiException.badRequest("data is required");
        }
        var amount = Bodies.number(Bodies.first(data, "amount"), "amount");
        if (amount == null) {
            throw ApiException.badRequest("data.amount is required");
        }
        boolean applied = payments.succeeded(eventId,
                Bodies.uuid(Bodies.text(data, "order_id"), "data.order_id"), amount);
        return Map.of("status", applied ? "processed" : "duplicate");
    }
}

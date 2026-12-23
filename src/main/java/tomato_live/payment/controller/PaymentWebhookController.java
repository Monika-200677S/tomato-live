
package tomato_live.payment.controller;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tomato_live.payment.service.PaymentWebhookService;

import java.math.BigDecimal;
import java.util.UUID;

@RestController
@RequestMapping("/api/payments")
public class PaymentWebhookController {

    private final PaymentWebhookService webhookService;
    private final ObjectMapper objectMapper;

    public PaymentWebhookController(
            PaymentWebhookService webhookService,
            ObjectMapper objectMapper) {
        this.webhookService = webhookService;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/webhook")
    public ResponseEntity<?> receiveWebhook(
            @RequestHeader(value = "X-Signature", required = false)
            String signature,
            @RequestBody String rawBody) {

        try {
            JsonNode root = objectMapper.readTree(rawBody);
            JsonNode data = root.path("data");

            String eventId = root.path("id").asText("");
            String eventType = root.path("type").asText("");
            String orderIdText = data.path("order_id").asText("");
            JsonNode amountNode = data.path("amount");

            if (eventId.isBlank()
                    || eventType.isBlank()
                    || orderIdText.isBlank()
                    || amountNode.isMissingNode()
                    || amountNode.isNull()) {
                return ResponseEntity.badRequest()
                        .body("Missing required webhook fields");
            }

            UUID orderId = UUID.fromString(orderIdText);
            BigDecimal amount = new BigDecimal(amountNode.asText());

            boolean processed = webhookService.processWebhook(
                    signature,
                    rawBody,
                    orderId,
                    eventId,
                    eventType,
                    amount
            );

            return ResponseEntity.ok(
                    processed
                            ? "Webhook processed"
                            : "Duplicate webhook ignored"
            );

        } catch (IllegalArgumentException exception) {
            return ResponseEntity.badRequest()
                    .body(exception.getMessage());

        } catch (Exception exception) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body("Webhook processing failed");
        }
    }
}

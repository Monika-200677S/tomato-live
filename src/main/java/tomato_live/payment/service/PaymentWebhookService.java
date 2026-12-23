package tomato_live.payment.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tomato_live.order.entity.CustomerOrder;
import tomato_live.order.entity.OrderStatus;
import tomato_live.order.repository.OrderRepository;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class PaymentWebhookService {

    private final OrderRepository orderRepository;
    private final String webhookSecret;

    public PaymentWebhookService(
            OrderRepository orderRepository,
            @Value("${PAYMENT_WEBHOOK_SECRET:whsec_aiopen_r2_test}")
            String webhookSecret) {
        this.orderRepository = orderRepository;
        this.webhookSecret = webhookSecret;
    }

    @Transactional
    public void processWebhook(
            String signatureHeader,
            String rawBody,
            UUID orderId,
            String eventId,
            String eventType,
            java.math.BigDecimal amount) {

        if (!"payment.succeeded".equals(eventType)) {
            throw new IllegalArgumentException("Unsupported payment event");
        }

        verifySignature(signatureHeader, rawBody);

        CustomerOrder order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Order not found"));

        if (order.getStatus() != OrderStatus.PLACED) {
            throw new IllegalStateException(
                    "Order is not awaiting payment");
        }

        if (order.getTotalAmount() == null
                || order.getTotalAmount().compareTo(amount) != 0) {
            throw new IllegalArgumentException("Payment amount mismatch");
        }

        order.setStatus(OrderStatus.ACCEPTED);
        orderRepository.save(order);
    }

    private void verifySignature(
            String signatureHeader,
            String rawBody) {

        if (signatureHeader == null || rawBody == null) {
            throw new IllegalArgumentException(
                    "Missing webhook signature or body");
        }

        String timestamp = null;
        String receivedSignature = null;

        for (String part : signatureHeader.split(",")) {
            String[] pair = part.trim().split("=", 2);

            if (pair.length != 2) {
                continue;
            }

            if ("t".equals(pair[0])) {
                timestamp = pair[1];
            } else if ("v1".equals(pair[0])) {
                receivedSignature = pair[1];
            }
        }

        if (timestamp == null || receivedSignature == null) {
            throw new IllegalArgumentException("Invalid signature header");
        }

        long timestampSeconds;

        try {
            timestampSeconds = Long.parseLong(timestamp);
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Invalid signature timestamp");
        }

        long difference = Math.abs(
                Instant.now().getEpochSecond() - timestampSeconds);

        if (difference > 300) {
            throw new IllegalArgumentException("Webhook timestamp expired");
        }

        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec key = new SecretKeySpec(
                    webhookSecret.getBytes(StandardCharsets.UTF_8),
                    "HmacSHA256");

            mac.init(key);

            String signedPayload = timestamp + "." + rawBody;

            String expectedSignature = HexFormat.of().formatHex(
                    mac.doFinal(signedPayload.getBytes(StandardCharsets.UTF_8)));

            if (!MessageDigest.isEqual(
                    expectedSignature.getBytes(StandardCharsets.UTF_8),
                    receivedSignature.getBytes(StandardCharsets.UTF_8))) {
                throw new IllegalArgumentException("Invalid webhook signature");
            }

        } catch (IllegalArgumentException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Could not verify payment signature", exception);
        }
    }
}
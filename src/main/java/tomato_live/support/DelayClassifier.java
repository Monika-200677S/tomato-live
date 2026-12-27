package tomato_live.support;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Rule based delay analysis over facts only. No framework types, so it is unit testable.
 * Confidence reflects how direct the evidence is; it is a heuristic, not a probability.
 */
public final class DelayClassifier {

    public enum Category {
        RESTAURANT_PREPARATION_DELAY, RIDER_ASSIGNMENT_DELAY, RIDER_TRAVEL_DELAY,
        RIDER_INACTIVITY, LOCATION_DATA_STALE, PAYMENT_DELAY, UNKNOWN
    }

    public static final int PAYMENT_MINUTES = 3;
    public static final int PREPARATION_MINUTES = 20;
    public static final int ASSIGNMENT_MINUTES = 2;
    public static final int PICKUP_MINUTES = 10;
    public static final int TRAVEL_MINUTES = 30;
    public static final int STILL_MINUTES = 3;
    public static final int OVERALL_MINUTES = 60;

    /** riderOnline and lastMoved are null when unknown. */
    public record Facts(UUID orderId, String status, boolean paid, Instant createdAt, Instant acceptedAt,
                        Instant readyAt, Instant assignedAt, Instant pickedUpAt, boolean riderAssigned,
                        Boolean riderOnline, Instant lastMoved) {}

    public record Delay(UUID order_id, boolean delay_detected, Category delay_reason,
                        List<String> evidence, double confidence, String recommended_action) {}

    private DelayClassifier() {}

    public static Delay classify(Facts f, Instant now) {
        List<String> evidence = new ArrayList<>();
        evidence.add("status=" + f.status());
        if (f.status().equals("DELIVERED") || f.status().equals("CANCELLED")) {
            return none(f, evidence, "No action: the order is closed");
        }
        if (f.status().equals("PLACED")) {
            long waiting = minutes(f.createdAt(), now);
            evidence.add((f.paid() ? "paid" : "unpaid") + " for " + waiting + " minutes after creation");
            return !f.paid() && waiting >= PAYMENT_MINUTES
                    ? late(f, Category.PAYMENT_DELAY, evidence, 0.9, "Check the payment with the provider")
                    : overall(f, evidence, now);
        }
        if (f.status().equals("ACCEPTED")) {
            long cooking = minutes(f.acceptedAt(), now);
            evidence.add("accepted " + cooking + " minutes ago and not READY");
            return cooking >= PREPARATION_MINUTES
                    ? late(f, Category.RESTAURANT_PREPARATION_DELAY, evidence, 0.8, "Contact the restaurant")
                    : overall(f, evidence, now);
        }
        if (!f.riderAssigned()) {
            long waiting = minutes(f.readyAt(), now);
            evidence.add("READY for " + waiting + " minutes with no rider assigned");
            return waiting >= ASSIGNMENT_MINUTES
                    ? late(f, Category.RIDER_ASSIGNMENT_DELAY, evidence, 0.95,
                    "Add riders near the restaurant or widen the dispatch radius")
                    : overall(f, evidence, now);
        }
        boolean pickedUp = f.status().equals("PICKED_UP");
        long stage = minutes(pickedUp ? f.pickedUpAt() : f.assignedAt(), now);
        evidence.add((pickedUp ? "picked up " : "rider assigned ") + stage + " minutes ago");

        if (Boolean.FALSE.equals(f.riderOnline())) {
            evidence.add("no location ping from the rider for over 60 seconds");
            return late(f, Category.LOCATION_DATA_STALE, evidence, 0.6, "Call the rider");
        }
        // Waiting at the restaurant is normal, so stillness alone counts only after pickup time.
        long still = f.lastMoved() == null ? 0 : minutes(f.lastMoved(), now);
        if (still >= STILL_MINUTES && stage >= STILL_MINUTES && (pickedUp || stage >= PICKUP_MINUTES)) {
            evidence.add("rider has not moved for " + still + " minutes");
            return late(f, Category.RIDER_INACTIVITY, evidence, 0.75, "Call the rider, consider support help");
        }
        if (stage >= (pickedUp ? TRAVEL_MINUTES : PICKUP_MINUTES)) {
            return late(f, Category.RIDER_TRAVEL_DELAY, evidence, 0.7, "Watch the rider and update the customer");
        }
        return overall(f, evidence, now);
    }

    private static Delay overall(Facts f, List<String> evidence, Instant now) {
        long age = minutes(f.createdAt(), now);
        if (age >= OVERALL_MINUTES) {
            evidence.add("open for " + age + " minutes with no single stage over its limit");
            return late(f, Category.UNKNOWN, evidence, 0.3, "Review the order manually");
        }
        return none(f, evidence, "No action: within normal time");
    }

    private static Delay none(Facts f, List<String> evidence, String action) {
        return new Delay(f.orderId(), false, null, evidence, 0.9, action);
    }

    private static Delay late(Facts f, Category category, List<String> evidence, double confidence,
                              String action) {
        return new Delay(f.orderId(), true, category, evidence, confidence, action);
    }

    private static long minutes(Instant since, Instant now) {
        return since == null ? 0 : Duration.between(since, now).toMinutes();
    }
}

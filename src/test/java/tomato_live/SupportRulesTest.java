package tomato_live;

import org.junit.jupiter.api.Test;
import tomato_live.support.DelayClassifier;
import tomato_live.support.DelayClassifier.Category;
import tomato_live.support.DelayClassifier.Facts;
import tomato_live.support.Grounding;
import tomato_live.support.Intent;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SupportRulesTest {

    static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");

    static Instant ago(int minutes) {
        return NOW.minusSeconds(minutes * 60L);
    }

    static Category classify(String status, boolean paid, int created, Integer stage, boolean rider,
                             Boolean online, Integer moved) {
        Instant at = stage == null ? null : ago(stage);
        return DelayClassifier.classify(new Facts(UUID.randomUUID(), status, paid, ago(created), at, at, at, at,
                rider, online, moved == null ? null : ago(moved)), NOW).delay_reason();
    }

    @Test
    void everyCategoryIsReachableFromEvidence() {
        assertEquals(Category.PAYMENT_DELAY, classify("PLACED", false, 5, null, false, null, null));
        assertEquals(Category.RESTAURANT_PREPARATION_DELAY, classify("ACCEPTED", true, 30, 25, false, null, null));
        assertEquals(Category.RIDER_ASSIGNMENT_DELAY, classify("READY", true, 20, 5, false, null, null));
        assertEquals(Category.RIDER_TRAVEL_DELAY, classify("PICKED_UP", true, 50, 35, true, true, 0));
        assertEquals(Category.RIDER_INACTIVITY, classify("PICKED_UP", true, 20, 10, true, true, 8));
        assertEquals(Category.LOCATION_DATA_STALE, classify("PICKED_UP", true, 20, 10, true, false, null));
        assertEquals(Category.UNKNOWN, classify("ACCEPTED", true, 90, 5, false, null, null));
        assertNull(classify("READY", true, 10, 1, false, null, null));
        assertNull(classify("DELIVERED", true, 200, 100, true, false, null));
    }

    @Test
    void inventedFactsAreRejected() {
        String facts = "{\"status\":\"READY\",\"eta_minutes\":12}";
        assertTrue(Grounding.isGrounded("Your order is READY, about 12 minutes away.", "READY", facts));
        assertFalse(Grounding.isGrounded("Your order is READY, about 5 minutes away.", "READY", facts));
        assertFalse(Grounding.isGrounded("Your order is PICKED_UP.", "READY", facts));
        assertFalse(Grounding.isGrounded("Your order has been delivered.", "READY", facts));
    }

    @Test
    void fallbackRoutesTheSixQuestions() {
        assertEquals(Intent.LOCATION, Intent.of("Where is my order?"));
        assertEquals(Intent.DELAY, Intent.of("Why is my order late?"));
        assertEquals(Intent.ARRIVAL, Intent.of("When will my order arrive?"));
        assertEquals(Intent.RIDER_STILL, Intent.of("Why has my rider not moved?"));
        assertEquals(Intent.ASSIGNMENT, Intent.of("Has my order been assigned to a rider?"));
        assertEquals(Intent.OPERATIONS, Intent.of("What is causing delivery delays today?"));
    }
}

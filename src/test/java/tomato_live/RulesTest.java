package tomato_live;

import org.junit.jupiter.api.Test;
import tomato_live.order.OrderStateMachine;
import tomato_live.order.OrderStatus;
import tomato_live.payment.SignatureVerifier;
import tomato_live.user.Role;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/** Pure rules; need no database. */
class RulesTest {

    @Test
    void onlyTheDocumentedTransitionsAreLegal() {
        int legal = 0;
        for (OrderStatus from : OrderStatus.values()) {
            for (OrderStatus to : OrderStatus.values()) {
                if (OrderStateMachine.isLegal(from, to)) {
                    legal++;
                }
            }
        }
        assertEquals(7, legal);
        assertFalse(OrderStateMachine.isLegal(OrderStatus.PLACED, OrderStatus.READY));
        assertFalse(OrderStateMachine.isLegal(OrderStatus.DELIVERED, OrderStatus.CANCELLED));
        assertFalse(OrderStateMachine.roleMay(Role.CUSTOMER, OrderStatus.READY, OrderStatus.CANCELLED));
    }

    @Test
    void forgedStaleAndTamperedSignaturesAreRejected() {
        byte[] body = "{\"id\":\"1\"}".getBytes(StandardCharsets.UTF_8);
        String header = "t=1000,v1=" + SignatureVerifier.sign("secret", "1000", body);
        assertTrue(SignatureVerifier.isValid("secret", header, body, 1010));
        assertFalse(SignatureVerifier.isValid("other", header, body, 1010));
        assertFalse(SignatureVerifier.isValid("secret", header, body, 2000));
        assertFalse(SignatureVerifier.isValid("secret", header, "{}".getBytes(StandardCharsets.UTF_8), 1010));
        assertFalse(SignatureVerifier.isValid("secret", null, body, 1010));
    }
}

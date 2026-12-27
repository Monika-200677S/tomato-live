package tomato_live.order;

import tomato_live.user.Role;

import java.util.Map;
import java.util.Set;

import static tomato_live.order.OrderStatus.*;

/** The only place that knows which status changes are legal and who may make them. */
public final class OrderStateMachine {

    private static final Map<OrderStatus, Set<OrderStatus>> ALLOWED = Map.of(
            PLACED, Set.of(ACCEPTED, CANCELLED),
            ACCEPTED, Set.of(READY, CANCELLED),
            READY, Set.of(PICKED_UP, CANCELLED),
            PICKED_UP, Set.of(DELIVERED),
            DELIVERED, Set.of(),
            CANCELLED, Set.of());

    private OrderStateMachine() {}

    public static boolean isLegal(OrderStatus from, OrderStatus to) {
        return ALLOWED.get(from).contains(to);
    }

    /** Customers may cancel only before the food is ready. */
    public static boolean roleMay(Role role, OrderStatus from, OrderStatus to) {
        return switch (role) {
            case ADMIN -> true;
            case RESTAURANT -> to == ACCEPTED || to == READY || to == CANCELLED;
            case RIDER -> to == PICKED_UP || to == DELIVERED;
            case CUSTOMER -> to == CANCELLED && (from == PLACED || from == ACCEPTED);
        };
    }
}

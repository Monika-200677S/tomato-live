package tomato_live.order;

import java.util.UUID;

/** Published inside a transaction, handled only after it commits. */
public record OrderChanged(UUID orderId, UUID riderId, boolean finished) {

    public static OrderChanged of(CustomerOrder order) {
        boolean finished = order.getStatus() == OrderStatus.DELIVERED
                || order.getStatus() == OrderStatus.CANCELLED;
        return new OrderChanged(order.getId(), order.getRiderId(), finished);
    }
}

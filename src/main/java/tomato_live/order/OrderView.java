package tomato_live.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record OrderView(UUID id, OrderStatus status, BigDecimal total, boolean paid,
                        UUID customerId, UUID restaurantId, UUID riderId,
                        String deliveryAddress, Instant createdAt) {

    public static OrderView of(CustomerOrder o) {
        return new OrderView(o.getId(), o.getStatus(), o.getTotal(), o.isPaid(), o.getCustomerId(),
                o.getRestaurantId(), o.getRiderId(), o.getDeliveryAddress(), o.getCreatedAt());
    }
}

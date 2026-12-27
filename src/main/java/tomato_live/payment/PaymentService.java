package tomato_live.payment;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tomato_live.common.ApiException;
import tomato_live.order.CustomerOrder;
import tomato_live.order.OrderChanged;
import tomato_live.order.OrderRepository;
import tomato_live.order.OrderStatus;

import java.math.BigDecimal;
import java.util.UUID;

@Service
public class PaymentService {

    private final OrderRepository orders;
    private final PaymentEventRepository processed;
    private final ApplicationEventPublisher events;

    public PaymentService(OrderRepository orders, PaymentEventRepository processed,
                          ApplicationEventPublisher events) {
        this.orders = orders;
        this.processed = processed;
        this.events = events;
    }

    /** Returns false when this event or this order's payment was already handled. */
    @Transactional
    public boolean succeeded(String eventId, UUID orderId, BigDecimal amount) {
        CustomerOrder order = orders.findByIdForUpdate(orderId)
                .orElseThrow(() -> ApiException.notFound("Order"));

        // Checked after the lock, so two copies of one event cannot both pass.
        if (processed.existsById(eventId) || order.isPaid()) {
            return false;
        }
        if (order.getStatus() != OrderStatus.PLACED) {
            throw ApiException.conflict("ORDER_NOT_PAYABLE", "Order is " + order.getStatus());
        }
        if (order.getTotal().compareTo(amount) != 0) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "AMOUNT_MISMATCH",
                    "Payment amount does not match the order total");
        }
        processed.save(new PaymentEvent(eventId));
        order.markPaid();
        order.moveTo(OrderStatus.ACCEPTED);
        events.publishEvent(OrderChanged.of(order));
        return true;
    }
}
